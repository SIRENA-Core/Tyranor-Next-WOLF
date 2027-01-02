#include <jni.h>
#include <android/log.h>
#include <sys/stat.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>

#define TSF_STATIC
#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"

#define TML_STATIC
#define TML_IMPLEMENTATION
#include "third_party/tml.h"

namespace {

constexpr const char* kLogTag = "WolfMidiSynth";
constexpr uint64_t kMaxSf2Bytes = 256ULL * 1024ULL * 1024ULL;
constexpr uint64_t kMaxMidiBytes = 32ULL * 1024ULL * 1024ULL;
constexpr int kMinSampleRate = 8000;
constexpr int kMaxSampleRate = 192000;
constexpr int kMaxVoices = 256;
constexpr int kMidiChannels = 16;
constexpr int kPercussionChannel = 9;
constexpr int kLoopStartController = 111; // RPG Maker / WOLF RPG / GuruguruSMF CC#111
constexpr double kMaxTailDecayMsec = 5000.0;

bool is_valid_file(const char* path, uint64_t max_bytes) {
    if (!path || path[0] == '\0') return false;
    struct stat st {};
    if (stat(path, &st) != 0) return false;
    if (!S_ISREG(st.st_mode)) return false;
    if (st.st_size <= 0 || static_cast<uint64_t>(st.st_size) > max_bytes) return false;
    return true;
}

std::string to_utf8_string(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

struct MidiSession {
    tsf* synth = nullptr;
    tml_message* midi_head = nullptr;
    tml_message* midi_cursor = nullptr;
    tml_message* loop_start_msg = nullptr;
    double msec = 0.0;
    double loop_start_msec = 0.0;
    double last_event_msec = 0.0;
    double end_reached_msec = -1.0;
    int sample_rate = 44100;
    bool loop = true;
    bool finished = false;
    std::mutex mutex;

    ~MidiSession() {
        if (midi_head) {
            tml_free(midi_head);
            midi_head = nullptr;
        }
        if (synth) {
            tsf_close(synth);
            synth = nullptr;
        }
    }

    void init_channels() {
        if (!synth) return;
        for (int ch = 0; ch < kMidiChannels; ++ch) {
            if (ch == kPercussionChannel) {
                tsf_channel_set_bank_preset(synth, ch, 128, 0);
            } else {
                tsf_channel_set_presetnumber(synth, ch, 0, 0);
            }
        }
    }

    void scan_loop_markers() {
        loop_start_msec = 0.0;
        loop_start_msg = midi_head;
        last_event_msec = 0.0;

        tml_message* first_cc111 = nullptr;
        for (tml_message* m = midi_head; m != nullptr; m = m->next) {
            if (static_cast<double>(m->time) > last_event_msec) {
                last_event_msec = static_cast<double>(m->time);
            }
            if (!first_cc111 && m->type == TML_CONTROL_CHANGE &&
                static_cast<unsigned char>(m->control) == kLoopStartController) {
                first_cc111 = m;
            }
        }

        if (first_cc111) {
            const unsigned int target_time = first_cc111->time;
            // Start looping at the first event sharing the CC#111 timestamp so
            // downbeat notes at the exact loop point are preserved.
            tml_message* start = midi_head;
            while (start && start->time < target_time) {
                start = start->next;
            }
            if (start && static_cast<double>(target_time) < last_event_msec) {
                loop_start_msec = static_cast<double>(target_time);
                loop_start_msg = start;
            }
        }
    }

    void dispatch_message(const tml_message* msg) {
        if (!synth || !msg) return;
        const int ch = static_cast<int>(msg->channel) & 0x0F;
        switch (msg->type) {
            case TML_PROGRAM_CHANGE: {
                const int program = static_cast<unsigned char>(msg->program) & 0x7F;
                tsf_channel_set_presetnumber(synth, ch, program, ch == kPercussionChannel ? 1 : 0);
                break;
            }
            case TML_NOTE_ON: {
                const int key = static_cast<unsigned char>(msg->key) & 0x7F;
                const int velocity = static_cast<unsigned char>(msg->velocity) & 0x7F;
                if (velocity == 0) {
                    tsf_channel_note_off(synth, ch, key);
                } else {
                    tsf_channel_note_on(synth, ch, key, static_cast<float>(velocity) / 127.0f);
                }
                break;
            }
            case TML_NOTE_OFF: {
                const int key = static_cast<unsigned char>(msg->key) & 0x7F;
                tsf_channel_note_off(synth, ch, key);
                break;
            }
            case TML_PITCH_BEND: {
                tsf_channel_set_pitchwheel(synth, ch, static_cast<int>(msg->pitch_bend));
                break;
            }
            case TML_CONTROL_CHANGE: {
                const int controller = static_cast<unsigned char>(msg->control) & 0x7F;
                if (controller == kLoopStartController) {
                    // Loop start marker; already indexed by scan_loop_markers().
                    break;
                }
                const int value = static_cast<unsigned char>(msg->control_value) & 0x7F;
                tsf_channel_midi_control(synth, ch, controller, value);
                break;
            }
            default:
                break;
        }
    }

    int render(int16_t* out_stereo, int frames) {
        std::lock_guard<std::mutex> lock(mutex);
        if (!synth || !midi_head || finished || frames <= 0) {
            return 0;
        }

        int rendered = 0;
        int remaining = frames;
        const double ms_per_frame = 1000.0 / static_cast<double>(sample_rate);

        while (remaining > 0) {
            const int block = std::min(remaining, TSF_RENDER_EFFECTSAMPLEBLOCK);
            msec += static_cast<double>(block) * ms_per_frame;

            while (midi_cursor != nullptr && msec >= static_cast<double>(midi_cursor->time)) {
                dispatch_message(midi_cursor);
                midi_cursor = midi_cursor->next;
            }

            tsf_render_short(synth, out_stereo + static_cast<size_t>(rendered) * 2, block, 0);
            rendered += block;
            remaining -= block;

            if (midi_cursor == nullptr) {
                if (loop) {
                    // End held notes cleanly with release while preserving channel programs/CCs.
                    tsf_note_off_all(synth);
                    msec = loop_start_msec;
                    midi_cursor = loop_start_msg ? loop_start_msg : midi_head;
                } else {
                    if (end_reached_msec < 0.0) {
                        end_reached_msec = msec;
                    }
                    const bool timed_out = (msec - end_reached_msec) >= kMaxTailDecayMsec;
                    if (timed_out) {
                        tsf_note_off_all(synth);
                    }
                    if (tsf_active_voice_count(synth) == 0 || timed_out) {
                        finished = true;
                        break;
                    }
                }
            }
        }

        return rendered;
    }

    void set_volume(float gain) {
        std::lock_guard<std::mutex> lock(mutex);
        if (!synth) return;
        const float clamped = std::isfinite(gain) ? std::clamp(gain, 0.0f, 1.0f) : 0.0f;
        tsf_set_volume(synth, clamped);
    }
};

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_tyranor_runtime_wolf_MidiSynthTrack_nativeOpen(
    JNIEnv* env, jobject /*thiz*/, jstring sf2Path, jstring midiPath, jint sampleRate, jboolean loop) {
    const std::string sf2 = to_utf8_string(env, sf2Path);
    const std::string midi = to_utf8_string(env, midiPath);
    if (!is_valid_file(sf2.c_str(), kMaxSf2Bytes)) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Invalid SoundFont file: %s", sf2.c_str());
        return 0;
    }
    if (!is_valid_file(midi.c_str(), kMaxMidiBytes)) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Invalid MIDI file: %s", midi.c_str());
        return 0;
    }

    const int clamped_rate = std::clamp(static_cast<int>(sampleRate), kMinSampleRate, kMaxSampleRate);

    tsf* synth = tsf_load_filename(sf2.c_str());
    if (!synth) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Failed to load SoundFont: %s", sf2.c_str());
        return 0;
    }
    if (tsf_get_presetcount(synth) <= 0) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "SoundFont has no presets: %s", sf2.c_str());
        tsf_close(synth);
        return 0;
    }

    tml_message* messages = tml_load_filename(midi.c_str());
    if (!messages) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag, "Failed to parse MIDI: %s", midi.c_str());
        tsf_close(synth);
        return 0;
    }

    auto session = std::make_unique<MidiSession>();
    session->synth = synth;
    session->midi_head = messages;
    session->midi_cursor = messages;
    session->sample_rate = clamped_rate;
    session->loop = (loop == JNI_TRUE);

    tsf_set_max_voices(session->synth, kMaxVoices);
    tsf_set_output(session->synth, TSF_STEREO_INTERLEAVED, clamped_rate, 0.0f);
    session->init_channels();
    session->scan_loop_markers();

    return reinterpret_cast<jlong>(session.release());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_tyranor_runtime_wolf_MidiSynthTrack_nativeRender(
    JNIEnv* env, jobject /*thiz*/, jlong handle, jshortArray pcmOut, jint frames) {
    if (handle == 0 || !pcmOut || frames <= 0) {
        return 0;
    }
    const jsize array_len = env->GetArrayLength(pcmOut);
    if (array_len <= 0) {
        return 0;
    }
    const int max_frames = static_cast<int>(array_len / 2);
    const int target_frames = std::min(static_cast<int>(frames), max_frames);
    if (target_frames <= 0) {
        return 0;
    }

    auto* session = reinterpret_cast<MidiSession*>(handle);
    jshort* buffer = env->GetShortArrayElements(pcmOut, nullptr);
    if (!buffer) {
        return 0;
    }

    const int rendered = session->render(reinterpret_cast<int16_t*>(buffer), target_frames);
    env->ReleaseShortArrayElements(pcmOut, buffer, rendered > 0 ? 0 : JNI_ABORT);
    return static_cast<jint>(rendered);
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_MidiSynthTrack_nativeSetVolume(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong handle, jfloat gain) {
    if (handle == 0) return;
    auto* session = reinterpret_cast<MidiSession*>(handle);
    session->set_volume(static_cast<float>(gain));
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_MidiSynthTrack_nativeClose(
    JNIEnv* /*env*/, jobject /*thiz*/, jlong handle) {
    if (handle == 0) return;
    auto* session = reinterpret_cast<MidiSession*>(handle);
    delete session;
}
