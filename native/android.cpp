#include "map_scene.hpp"
#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <android/imagedecoder.h>
#include <nlohmann/json.hpp>
#include <algorithm>
#include <array>
#include <bit>
#include <chrono>
#include <cmath>
#include <numbers>
#include <fstream>
#include <memory>
#include <random>
#include <sstream>
#include <string_view>
#include <unordered_map>

namespace {
using namespace wolf;
using json = nlohmann::json;


JavaVM* java_vm = nullptr;
jclass text_codec = nullptr;
jmethodID decode_method = nullptr;
jmethodID auto_decode_method = nullptr;
jmethodID alternate_filenames_method = nullptr;

std::string decode_with_java(std::span<const uint8_t> bytes, const char* charset) {
    if (!java_vm || !text_codec || !decode_method)
        throw std::runtime_error("Android text codec is not initialized");
    JNIEnv* env = nullptr;
    bool attached = false;
    const auto state = java_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (java_vm->AttachCurrentThread(&env, nullptr) != JNI_OK)
            throw std::runtime_error("Cannot attach text codec thread");
        attached = true;
    } else if (state != JNI_OK) {
        throw std::runtime_error("Unsupported JNI version for text codec");
    }
    const auto finish = [&]() {
        if (attached) java_vm->DetachCurrentThread();
    };
    jbyteArray input = env->NewByteArray(jsize(bytes.size()));
    jstring name = env->NewStringUTF(charset);
    if (!input || !name) {
        if (input) env->DeleteLocalRef(input);
        if (name) env->DeleteLocalRef(name);
        finish();
        throw std::runtime_error("Cannot allocate Android text codec input");
    }
    env->SetByteArrayRegion(input, 0, jsize(bytes.size()),
                            reinterpret_cast<const jbyte*>(bytes.data()));
    auto value = static_cast<jstring>(env->CallStaticObjectMethod(text_codec, decode_method,
                                                                   input, name));
    env->DeleteLocalRef(input);
    env->DeleteLocalRef(name);
    if (env->ExceptionCheck() || !value) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (value) env->DeleteLocalRef(value);
        finish();
        throw std::runtime_error("Android text codec failed");
    }
    const auto* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) {
        env->DeleteLocalRef(value);
        finish();
        throw std::runtime_error("Cannot read Android text codec result");
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    finish();
    return result;
}

std::string decode_auto_with_java(std::span<const uint8_t> bytes) {
    if (!java_vm || !text_codec || !auto_decode_method)
        throw std::runtime_error("Android text codec is not initialized");
    JNIEnv* env = nullptr;
    bool attached = false;
    const auto state = java_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (java_vm->AttachCurrentThread(&env, nullptr) != JNI_OK)
            throw std::runtime_error("Cannot attach text codec thread");
        attached = true;
    } else if (state != JNI_OK) {
        throw std::runtime_error("Unsupported JNI version for text codec");
    }
    const auto finish = [&]() {
        if (attached) java_vm->DetachCurrentThread();
    };
    jbyteArray input = env->NewByteArray(jsize(bytes.size()));
    if (!input) {
        finish();
        throw std::runtime_error("Cannot allocate Android text codec input");
    }
    env->SetByteArrayRegion(input, 0, jsize(bytes.size()),
                            reinterpret_cast<const jbyte*>(bytes.data()));
    auto value = static_cast<jstring>(env->CallStaticObjectMethod(text_codec, auto_decode_method,
                                                                   input));
    env->DeleteLocalRef(input);
    if (env->ExceptionCheck() || !value) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (value) env->DeleteLocalRef(value);
        finish();
        throw std::runtime_error("Android text codec failed");
    }
    const auto* chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) {
        env->DeleteLocalRef(value);
        finish();
        throw std::runtime_error("Cannot read Android text codec result");
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    env->DeleteLocalRef(value);
    finish();
    return result;
}

std::vector<std::string> alternate_filenames_with_java(std::string_view name) {
    if (!java_vm || !text_codec || !alternate_filenames_method) return {};
    JNIEnv* env = nullptr;
    bool attached = false;
    const auto state = java_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (java_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return {};
        attached = true;
    } else if (state != JNI_OK) {
        return {};
    }
    const auto finish = [&]() {
        if (attached) java_vm->DetachCurrentThread();
    };
    std::string copy(name);
    jstring input = env->NewStringUTF(copy.c_str());
    if (!input) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        finish();
        return {};
    }
    auto array = static_cast<jobjectArray>(
        env->CallStaticObjectMethod(text_codec, alternate_filenames_method, input));
    env->DeleteLocalRef(input);
    if (env->ExceptionCheck() || !array) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (array) env->DeleteLocalRef(array);
        finish();
        return {};
    }
    std::vector<std::string> out;
    const jsize count = env->GetArrayLength(array);
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (!item) continue;
        if (const auto* chars = env->GetStringUTFChars(item, nullptr)) {
            out.emplace_back(chars);
            env->ReleaseStringUTFChars(item, chars);
        }
        env->DeleteLocalRef(item);
    }
    env->DeleteLocalRef(array);
    finish();
    return out;
}

bool looks_like_resource_name(std::span<const uint8_t> bytes) {
    static constexpr std::array<std::string_view, 9> suffixes = {
        ".png", ".jpg", ".jpeg", ".bmp", ".mps", ".ogg", ".wav", ".mp3", ".mid"};
    return std::any_of(suffixes.begin(), suffixes.end(), [&](std::string_view suffix) {
        return bytes.size() >= suffix.size() &&
               std::equal(suffix.begin(), suffix.end(), bytes.end() - suffix.size(),
                          [](char left, uint8_t right) { return static_cast<uint8_t>(left) == right; });
    });
}

void install_codecs(JNIEnv* env) {
    if (!java_vm && env->GetJavaVM(&java_vm) != JNI_OK)
        throw std::runtime_error("Cannot initialize Java VM");
    if (!text_codec) {
        auto local = env->FindClass("com/tyranor/runtime/wolf/TextCodec");
        if (!local) throw std::runtime_error("TextCodec class is unavailable");
        text_codec = static_cast<jclass>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
        decode_method = env->GetStaticMethodID(text_codec, "decode",
                                               "([BLjava/lang/String;)Ljava/lang/String;");
        if (!decode_method) throw std::runtime_error("TextCodec.decode is unavailable");
        auto_decode_method = env->GetStaticMethodID(text_codec, "decodeAuto",
                                                    "([B)Ljava/lang/String;");
        if (!auto_decode_method) throw std::runtime_error("TextCodec.decodeAuto is unavailable");
        alternate_filenames_method = env->GetStaticMethodID(
            text_codec, "alternateFilenames", "(Ljava/lang/String;)[Ljava/lang/String;");
        if (!alternate_filenames_method)
            throw std::runtime_error("TextCodec.alternateFilenames is unavailable");
    }
    set_text_decoder([](std::span<const uint8_t> bytes) {
        return decode_auto_with_java(bytes);
    });
    set_filename_transcoder([](std::string_view name) {
        return alternate_filenames_with_java(name);
    });
    set_archive_name_decoder([](std::span<const uint8_t> bytes) {
        return decode_with_java(bytes, "Shift_JIS");
    });
}

void overlay_game_dat(const fs::path& root, const fs::path& data) {
    const auto target = data / "BasicData/Game.dat";
    const auto source = root / "Game.dat";
    if (fs::is_regular_file(target) || !fs::is_regular_file(source)) return;
    fs::create_directories(target.parent_path());
    fs::copy_file(source, target, fs::copy_options::overwrite_existing);
}

fs::path prepare_data(const fs::path& root, const fs::path& cache) {
    const auto loose = root / "Data";
    const bool subpacks = fs::is_directory(loose) && has_wolf_subpacks(loose);
    if (!subpacks && fs::is_regular_file(loose / "BasicData/Game.dat") &&
        fs::is_directory(loose / "MapData")) {
        overlay_game_dat(root, loose);
        return loose;
    }
    const auto archive_path = root / "Data.wolf";
    if (!subpacks && !fs::is_regular_file(archive_path))
        throw std::runtime_error("未找到 Data 或 Data.wolf");
    std::string key = utf8(root);
    if (subpacks) key += "#subpacks";
    std::uint64_t hash = 1469598103934665603ull;
    for (const auto byte : key) {
        hash ^= static_cast<unsigned char>(byte);
        hash *= 1099511628211ull;
    }
    std::ostringstream name;
    name << "wolf-data-" << std::hex << hash;
    const auto cache_root = cache / "wolf-runtime" / name.str();
    const auto data = cache_root / "Data";
    const auto marker = cache_root / ".complete";
    if (fs::is_regular_file(marker) && fs::is_regular_file(data / "BasicData/Game.dat") &&
        fs::is_directory(data / "MapData")) {
        overlay_game_dat(root, data);
        return data;
    }
    if (fs::exists(cache_root)) fs::remove_all(cache_root);
    fs::create_directories(cache_root);
    if (subpacks) {
        extract_wolf_data_dir(loose, data);
    } else {
        WolfArchive::open(archive_path).extract_to(data);
    }
    overlay_game_dat(root, data);
    std::ofstream complete(marker, std::ios::binary);
    complete << "wolf-runtime-cache-v1\n";
    if (!complete) throw std::runtime_error("无法写入 WOLF 缓存标记");
    return data;
}

struct Image {
    int w, h;
    std::vector<uint32_t> pixels;
    Image(JNIEnv* env, const std::string& layout) {
        if (env->PushLocalFrame(4) != JNI_OK) throw std::runtime_error("Caption allocation failed");
        struct LocalFrame {
            JNIEnv* env;
            ~LocalFrame() { env->PopLocalFrame(nullptr); }
        } frame{env};
        auto cls = env->FindClass("com/tyranor/runtime/wolf/CaptionRaster");
        if (!cls) throw std::runtime_error("CaptionRaster unavailable");
        auto method = env->GetStaticMethodID(cls,"render","([B)Landroid/graphics/Bitmap;");
        if (!method) throw std::runtime_error("CaptionRaster.render unavailable");
        auto bytes = env->NewByteArray(jsize(layout.size()));
        if (!bytes) throw std::runtime_error("Caption allocation failed");
        env->SetByteArrayRegion(bytes,0,jsize(layout.size()),reinterpret_cast<const jbyte*>(layout.data()));
        auto bitmap = env->CallStaticObjectMethod(cls,method,bytes);
        AndroidBitmapInfo info{};
        if (env->ExceptionCheck() || !bitmap || AndroidBitmap_getInfo(env,bitmap,&info) ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || !info.width || !info.height ||
            uint64_t(info.width)*info.height > 2*1024*1024)
            throw std::runtime_error("Invalid caption bitmap");
        w = int(info.width);
        h = int(info.height);
        pixels.resize(w*h);
        void* src = nullptr;
        if (AndroidBitmap_lockPixels(env,bitmap,&src)) throw std::runtime_error("Caption pixels unavailable");
        for (int y = 0; y < h; ++y)
            std::copy_n(static_cast<const uint32_t*>(src)+y*(info.stride/4),w,pixels.data()+y*w);
        AndroidBitmap_unlockPixels(env,bitmap);
    }
    explicit Image(const fs::path& path) {
        const auto n = fs::file_size(path);
        if (!n || n > 16 * 1024 * 1024) throw std::runtime_error("Invalid PNG size");
        std::vector<char> bytes(static_cast<size_t>(n));
        std::ifstream in(path, std::ios::binary);
        if (!in.read(bytes.data(), bytes.size())) throw std::runtime_error("Cannot read image");
        AImageDecoder* raw = nullptr;
        if (AImageDecoder_createFromBuffer(bytes.data(), bytes.size(), &raw))
            throw std::runtime_error("Invalid image");
        std::unique_ptr<AImageDecoder, decltype(&AImageDecoder_delete)> decoder(raw, AImageDecoder_delete);
        auto header = AImageDecoder_getHeaderInfo(raw);
        w = AImageDecoderHeaderInfo_getWidth(header);
        h = AImageDecoderHeaderInfo_getHeight(header);
        if (!valid_texture_size(w,h))
            throw std::runtime_error("Unsupported image dimensions: " + std::to_string(w) +
                                     "x" + std::to_string(h));
        if (AImageDecoder_setAndroidBitmapFormat(raw, ANDROID_BITMAP_FORMAT_RGBA_8888))
            throw std::runtime_error("Unsupported image pixel format");
        pixels.resize(w * h);
        if (AImageDecoder_decodeImage(raw, pixels.data(), w * 4, pixels.size() * 4))
            throw std::runtime_error("Image decode failed");
    }
};

struct Buffer {
    JNIEnv* env;
    jobject bitmap;
    uint32_t* pixels;
    int stride, width, height;
    Buffer(JNIEnv* e, jobject b, const Startup& startup)
        : env(e), bitmap(b), width(startup.width), height(startup.height) {
        AndroidBitmapInfo info{};
        void* dst = nullptr;
        if (AndroidBitmap_getInfo(e, b, &info) || info.width != uint32_t(width) || info.height != uint32_t(height) ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || AndroidBitmap_lockPixels(e, b, &dst))
            throw std::runtime_error("Cannot draw into bitmap");
        pixels = static_cast<uint32_t*>(dst);
        stride = int(info.stride / 4);
        for (int y = 0; y < height; ++y) std::fill_n(pixels + stride*y, width, 0xff140e08u);
    }
    ~Buffer() { AndroidBitmap_unlockPixels(env, bitmap); }
};

inline int div255(int v) {
    // Bit-exact for all 0 <= v <= 65025 (255 * 255).
    return (v + 1 + (v >> 8)) >> 8;
}

class AndroidScene final : public MapScene {
    std::unordered_map<std::string, Image> textures;
    std::string last_texture_name;
    const Image* last_texture = nullptr;
    std::vector<uint32_t> map_pixels;
    std::vector<int> source_x;
    size_t bytes = 0;
    Buffer* frame = nullptr;

    // Project the map before compositing screen-space pictures and text.
    void project_map(Buffer& target) {
        const auto& fx = world.effects;
        const auto shift = fx.offset();
        const float zoom = fx.scale();
        if (zoom == 1 && !shift.x && !shift.y) return;
        const int w = target.width, h = target.height;
        map_pixels.resize(size_t(w)*h);
        for (int y = 0; y < h; ++y)
            std::copy_n(target.pixels+y*target.stride,w,map_pixels.data()+y*w);
        auto source = [zoom](int pixel, int center, int offset) {
            return int(std::floor(center+(pixel+0.5f-offset-center)/zoom));
        };
        source_x.resize(w);
        for (int x = 0; x < w; ++x) source_x[x] = source(x,fx.center.x,shift.x);
        for (int y = 0; y < h; ++y) {
            auto* row = target.pixels + y*target.stride;
            const int sy = source(y,fx.center.y,shift.y);
            for (int x = 0; x < w; ++x) {
                const int sx = source_x[x];
                row[x] = sx >= 0 && sx < w && sy >= 0 && sy < h
                    ? map_pixels[sy*w+sx] : 0xff140e08u;
            }
        }
    }

    const Image& texture(const std::string& file) {
        if (last_texture && last_texture_name == file) return *last_texture;
        auto it = textures.find(file);
        if (it != textures.end()) {
            last_texture_name = file;
            last_texture = &it->second;
            return it->second;
        }
        Image image(picture_asset(world.data, file));
        bytes += image.pixels.size() * 4;
        if (bytes > 96 * 1024 * 1024) throw std::runtime_error("Texture cache limit reached");
        auto [inserted, _] = textures.emplace(file, std::move(image));
        last_texture_name = file;
        last_texture = &inserted->second;
        return inserted->second;
    }
    Point dimensions(const std::string& file) override {
        auto& sheet = texture(file);
        return {sheet.w, sheet.h};
    }
    void blit(const std::string& file, int u, int v, int x, int y, int w, int h,
              uint8_t opacity, float flash) override {
        const auto& sheet = texture(file);
        if (u < 0 || v < 0 || u+w > sheet.w || v+h > sheet.h)
            throw std::runtime_error("Sprite outside image");
        const int j0 = std::max(0, -y), j1 = std::min(h, frame->height - y);
        const int i0 = std::max(0, -x), i1 = std::min(w, frame->width - x);
        if (j0 >= j1 || i0 >= i1) return;
        // AImageDecoder gives premultiplied RGBA. The map target is always opaque.
        if (opacity == 255 && !flash) {
            for (int j = j0; j < j1; ++j) {
                auto* row = frame->pixels + (y + j) * frame->stride + x;
                const auto* src = sheet.pixels.data() + (v + j) * sheet.w + u;
                for (int i = i0; i < i1; ++i) {
                    const uint32_t p = src[i];
                    const uint32_t a = p >> 24;
                    if (!a) continue;
                    if (a == 255) { row[i] = p; continue; }
                    const int remain = 255 - int(a);
                    const uint32_t d = row[i];
                    const uint32_t r = std::min(255, int(p & 255) + div255(int(d & 255) * remain));
                    const uint32_t g = std::min(255, int((p >> 8) & 255) + div255(int((d >> 8) & 255) * remain));
                    const uint32_t b = std::min(255, int((p >> 16) & 255) + div255(int((d >> 16) & 255) * remain));
                    row[i] = 0xff000000u | r | (g << 8) | (b << 16);
                }
            }
            return;
        }
        const int op = opacity;
        for (int j = j0; j < j1; ++j) {
            auto* row = frame->pixels + (y + j) * frame->stride + x;
            const auto* src = sheet.pixels.data() + (v + j) * sheet.w + u;
            for (int i = i0; i < i1; ++i) {
                const uint32_t p = src[i];
                const int a = int(p >> 24);
                if (!a) continue;
                const int remain = 255 - div255(a * op);
                const uint32_t d = row[i];
                int r = int(p & 255) * op;
                int g = int((p >> 8) & 255) * op;
                int b = int((p >> 16) & 255) * op;
                if (flash) {
                    r += int(r * flash * world.effects.tint[0] / 100);
                    g += int(g * flash * world.effects.tint[1] / 100);
                    b += int(b * flash * world.effects.tint[2] / 100);
                }
                const uint32_t dr = std::min(255, div255(r + int(d & 255) * remain));
                const uint32_t dg = std::min(255, div255(g + int((d >> 8) & 255) * remain));
                const uint32_t db = std::min(255, div255(b + int((d >> 16) & 255) * remain));
                row[i] = 0xff000000u | dr | (dg << 8) | (db << 16);
            }
        }
    }
public:
    using MapScene::MapScene;
    // MapScene owns the VM, follower trail and in-flight movement. Never
    // copy the locked Android bitmap or decoded texture cache into a slot.
    explicit AndroidScene(const AndroidScene& source) : MapScene(source) {}
    Point rendered_camera() const { return camera; }
    void draw(Buffer& target, uint64_t now) {
        frame = &target;
        draw_map(target.width, target.height, now);
        project_map(target);
        apply_tone(target,world.effects.screen_tone());
        frame = nullptr;
    }
    static void apply_tone(Buffer& target, const std::array<int,3>& tone) {
        if (tone == std::array<int,3>{100,100,100}) return;
        uint8_t lut[3][256];
        for (int c = 0; c < 3; ++c) {
            const int t = tone[c];
            for (int v = 0; v < 256; ++v) lut[c][v] = uint8_t(std::min(255, v * t / 100));
        }
        for (int y = 0; y < target.height; ++y) {
            auto* row = target.pixels + y * target.stride;
            for (int x = 0; x < target.width; ++x) {
                const uint32_t p = row[x];
                row[x] = 0xff000000u
                    | uint32_t(lut[0][p & 255])
                    | (uint32_t(lut[1][(p >> 8) & 255]) << 8)
                    | (uint32_t(lut[2][(p >> 16) & 255]) << 16);
            }
        }
    }
};

struct Session {
#ifdef WOLF_PERF_LOG
    struct PerfStats {
        int frames = 0;
        int64_t vm_us = 0, map_us = 0, pic_us = 0, json_us = 0, total_us = 0, max_us = 0;
        int64_t top_pic_us = 0;
        int top_pic_id = -1, top_pic_blend = 0, top_pic_angle = 0, top_pic_dw = 0, top_pic_dh = 0;
    } perf;
#endif
    bool pending_text_ready = false;
    std::string pending_text;
    uint16_t held_keys = 0;
    std::optional<World> opening;
    int chosen_at = 0;
    std::map<std::string, Image> textures;
    std::map<int,std::string> icons;
    json text_runs(const std::vector<TextRun>& runs) {
        json result = json::array();
        for (const auto& run : runs) {
            if (run.icon < 0) {
                if (run.font == 0) result.push_back(run.text);
                else result.push_back(json{{"text",run.text},{"font",run.font}});
                continue;
            }
            if (!icons.contains(run.icon) && icons.size() >= 1024) {
                result.push_back(run.font ? json{{"icon",""},{"font",run.font}} : json{{"icon",""}});
                continue;
            }
            auto [it, added] = icons.try_emplace(run.icon);
            if (added) {
                try {
                    it->second = utf8(icon_asset(data,run.icon));
                } catch (const std::exception& error) {
                    __android_log_print(ANDROID_LOG_WARN,"WolfRuntime","Icon %d: %s",run.icon,error.what());
                }
            }
            result.push_back(run.font ? json{{"icon",it->second},{"font",run.font}}
                                      : json{{"icon",it->second}});
        }
        return result;
    }
    std::map<std::string, Image> captions;
    size_t caption_pixels = 0;
    const Image& caption(JNIEnv* env, const TitlePicture& spec) {
        json rows = json::array();
        for (const auto& row : spec.rows_text)
            rows.push_back({text_runs(row.runs),row.size,row.x,row.y,row.align,row.spacing,row.outline,row.smooth,row.color});
        const auto key = json{spec.caption_width,spec.caption_height,rows}.dump();
        if (auto it = captions.find(key); it != captions.end()) return it->second;
        if (captions.size() >= 128 || caption_pixels >= 2*1024*1024) {
            captions.clear();
            caption_pixels = 0;
        }
        const auto& image = captions.try_emplace(key,env,key).first->second;
        caption_pixels += image.pixels.size();
        return image;
    }
    size_t pixels = 0;
    const Image& texture(const std::string& name) {
        auto found = textures.find(name);
        if (found != textures.end()) return found->second;
        if (pixels > 24 * 1024 * 1024) {
            textures.clear();
            pixels = 0;
        }
        auto& image = textures.try_emplace(name, picture_asset(data, name)).first->second;
        pixels += image.pixels.size();
        return image;
    }

    fs::path game_root;
    fs::path data;
    fs::path save_dir;
    Title title;
    std::unique_ptr<World> menu;
    std::optional<Image> fog;
    std::optional<uint64_t> started;
    size_t selected = 0, intro = 0, title_sound = 0;
    std::optional<Branch> branch;
    std::unique_ptr<AndroidScene> scene;
#ifdef WOLF_DEBUG
    std::unique_ptr<AndroidScene> checkpoint;
    bool replay_mode;
    bool quest_preview;

    // A live title or prologue may already be running its own event VM
    // before the first map scene is created. Never inspect a stale snapshot.
    World& replay_world() {
        if (replay_mode) {
            if (scene) return scene->world;
            if (opening) return *opening;
            if (menu) return *menu;
        }
        throw std::runtime_error("Variable check requires an active replay");
    }

    // Persisted replays must never overwrite a player's ordinary slots.
    static fs::path save_directory(const fs::path& cache, const fs::path& path,
                                   bool quest, bool replay, int profile) {
        if (quest || (replay && profile < 0)) return {};
        const auto root = cache.parent_path() / "files";
        if (!replay) return game_save_dir(root / "wolf-saves", path);
        auto base = root / "wolf-replay-saves";
        if (profile > 0) base /= "profile-" + std::to_string(profile);
        return game_save_dir(base, path);
    }

#else
    static constexpr bool replay_mode = false;
    static constexpr bool quest_preview = false;
    static fs::path save_directory(const fs::path& cache, const fs::path& path, bool, bool, int) {
        return game_save_dir(cache.parent_path() / "files" / "wolf-saves", path);
    }
#endif
    Session(fs::path path, fs::path cache, bool quest, bool replay, int profile)
        : game_root(path), data(prepare_data(path, cache)),
          save_dir(save_directory(cache, path, quest, replay, profile)),
          title(read_title(data, save_dir)),
          selected(title.selection)
#ifdef WOLF_DEBUG
          , replay_mode(replay), quest_preview(quest)
#endif
    {
        prepare_title();
    }

    json window_art;
    json font_specs;

    json window_image(const WindowImage& image) const {
        if (image.file.empty()) return nullptr;
        try {
            const auto path = picture_asset(data,image.file);
            const auto [width,height] = image_dimensions(path);
            if (image.frames < 1 || image.frames > 1024 ||
                width < 1 || width > 4096 || height < 1 || height > 8192 ||
                height < image.frames || height % image.frames != 0 ||
                int64_t(width)*height > 1024*1024 || fs::file_size(path) > 4*1024*1024)
                throw std::runtime_error("Invalid window image dimensions or file size");
            return json::array({utf8(path),image.frames});
        } catch (const std::exception& error) {
            __android_log_print(ANDROID_LOG_WARN,"WolfRuntime","Window image %s: %s",
                                image.file.c_str(),error.what());
            return nullptr;
        }
    }

    void prepare_title() {
        const auto& art = title.window_art;
        window_art = {{"pause",window_image(art.pause)},{"frame",window_image(art.frame)},
                      {"cursor",window_image(art.cursor)},{"configured",art.configured}};
        const auto faces = resolve_font_faces({game_root, data}, title.startup.fonts);
        font_specs = json::array();
        for (size_t i = 0; i < faces.size(); ++i)
            font_specs.push_back({{"name",title.startup.fonts[i]},
                                  {"path",faces[i].empty() ? std::string{} : utf8(faces[i])}});
        if (int64_t(title.startup.width)*title.startup.height > 4096*2160)
            throw std::runtime_error("WOLF frame exceeds Android texture budget");
        for (const auto& picture : title.initial_pictures)
            if (!picture.file.empty() && !picture.file.starts_with('<')) texture(picture.file);
        fog.reset();
        if (!title.fog.file.empty()) {
            const auto suffix = title.fog.file.ends_with(".jpg") ? ".jpg" : ".png";
            fog.emplace(asset(data, title.fog.file, suffix));
        }
    }

    // AImageDecoder already premultiplies the source channels by pixel alpha.
    struct BlendLut {
        uint8_t src[3][256];
        uint8_t alpha[256];
        bool identity;
        BlendLut(int opacity, const std::array<int,3>& tone)
            : identity(opacity == 255 && tone == std::array<int,3>{100,100,100}) {
            for (int v = 0; v < 256; ++v) {
                alpha[v] = uint8_t(div255(v * opacity));
                for (int c = 0; c < 3; ++c)
                    src[c][v] = uint8_t(std::min(255, v * opacity * tone[c] / 25500));
            }
        }
    };
    static inline void blend_lut(uint32_t& dst, uint32_t src, int mode, const BlendLut& lut) {
        const uint32_t sa = src >> 24;
        if (!sa) return;
        if (mode == 0 && sa == 255 && lut.identity) {
            dst = src;
            return;
        }
        const int a = lut.alpha[sa];
        const int sr = lut.src[0][src & 255];
        const int sg = lut.src[1][(src >> 8) & 255];
        const int sb = lut.src[2][(src >> 16) & 255];
        const uint32_t d = dst;
        const int dr = int(d & 255), dg = int((d >> 8) & 255), db = int((d >> 16) & 255);
        int rr, rg, rb;
        if (mode == 0) {
            const int inv = 255 - a;
            rr = std::min(255, sr + div255(dr * inv));
            rg = std::min(255, sg + div255(dg * inv));
            rb = std::min(255, sb + div255(db * inv));
        } else if (mode == 1) {
            rr = std::min(255, dr + sr);
            rg = std::min(255, dg + sg);
            rb = std::min(255, db + sb);
        } else if (mode == 2) {
            rr = std::max(0, dr - sr);
            rg = std::max(0, dg - sg);
            rb = std::max(0, db - sb);
        } else {
            const int inv = 255 - a;
            rr = std::min(255, div255(dr * (inv + sr) + 127));
            rg = std::min(255, div255(dg * (inv + sg) + 127));
            rb = std::min(255, div255(db * (inv + sb) + 127));
        }
        dst = 0xff000000u | uint32_t(rr) | (uint32_t(rg) << 8) | (uint32_t(rb) << 16);
    }
    // Tight row-level blenders so ARM64 Clang -O2 eliminates per-pixel mode branches and can vectorize.
    static void blend_row_direct(uint32_t* __restrict dst, const uint32_t* __restrict src,
                                 int count, int opacity, int mode, const std::array<int,3>& tone,
                                 const BlendLut& lut) {
        if (mode == 0 && lut.identity) {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                const uint32_t a = s >> 24;
                if (!a) continue;
                if (a == 255) { dst[i] = s; continue; }
                const int inv = 255 - int(a);
                const uint32_t d = dst[i];
                const uint32_t r = std::min(255, int(s & 255) + div255(int(d & 255) * inv));
                const uint32_t g = std::min(255, int((s >> 8) & 255) + div255(int((d >> 8) & 255) * inv));
                const uint32_t b = std::min(255, int((s >> 16) & 255) + div255(int((d >> 16) & 255) * inv));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
            return;
        }
        if (mode == 0 && tone == std::array<int,3>{100,100,100}) {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                const uint32_t sa = s >> 24;
                if (!sa) continue;
                const int inv = 255 - div255(int(sa) * opacity);
                const uint32_t d = dst[i];
                const uint32_t r = std::min(255, div255(int(s & 255) * opacity + int(d & 255) * inv));
                const uint32_t g = std::min(255, div255(int((s >> 8) & 255) * opacity + int((d >> 8) & 255) * inv));
                const uint32_t b = std::min(255, div255(int((s >> 16) & 255) * opacity + int((d >> 16) & 255) * inv));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
            return;
        }
        if (mode == 0) {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                const uint32_t sa = s >> 24;
                if (!sa) continue;
                const int inv = 255 - lut.alpha[sa];
                const uint32_t d = dst[i];
                const uint32_t r = std::min(255, int(lut.src[0][s & 255]) + div255(int(d & 255) * inv));
                const uint32_t g = std::min(255, int(lut.src[1][(s >> 8) & 255]) + div255(int((d >> 8) & 255) * inv));
                const uint32_t b = std::min(255, int(lut.src[2][(s >> 16) & 255]) + div255(int((d >> 16) & 255) * inv));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
        } else if (mode == 1) {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                if (!(s >> 24)) continue;
                const uint32_t d = dst[i];
                const uint32_t r = std::min(255, int(d & 255) + int(lut.src[0][s & 255]));
                const uint32_t g = std::min(255, int((d >> 8) & 255) + int(lut.src[1][(s >> 8) & 255]));
                const uint32_t b = std::min(255, int((d >> 16) & 255) + int(lut.src[2][(s >> 16) & 255]));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
        } else if (mode == 2) {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                if (!(s >> 24)) continue;
                const uint32_t d = dst[i];
                const uint32_t r = std::max(0, int(d & 255) - int(lut.src[0][s & 255]));
                const uint32_t g = std::max(0, int((d >> 8) & 255) - int(lut.src[1][(s >> 8) & 255]));
                const uint32_t b = std::max(0, int((d >> 16) & 255) - int(lut.src[2][(s >> 16) & 255]));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
        } else {
            for (int i = 0; i < count; ++i) {
                const uint32_t s = src[i];
                const uint32_t sa = s >> 24;
                if (!sa) continue;
                const int inv = 255 - lut.alpha[sa];
                const uint32_t d = dst[i];
                const uint32_t r = std::min(255, div255(int(d & 255) * (inv + int(lut.src[0][s & 255])) + 127));
                const uint32_t g = std::min(255, div255(int((d >> 8) & 255) * (inv + int(lut.src[1][(s >> 8) & 255])) + 127));
                const uint32_t b = std::min(255, div255(int((d >> 16) & 255) * (inv + int(lut.src[2][(s >> 16) & 255])) + 127));
                dst[i] = 0xff000000u | r | (g << 8) | (b << 16);
            }
        }
    }
    static void blend(uint32_t& dst, uint32_t src, int opacity, int mode,
                      const std::array<int,3>& tone = {100,100,100}) {
        if (!(src >> 24) || !opacity) return;
        if (mode == 0 && opacity == 255 && (src >> 24) == 255 &&
            tone == std::array<int,3>{100,100,100}) {
            dst = src;
            return;
        }
        const int alpha = div255(int(src >> 24) * opacity);
        uint32_t result = 0xff000000u;
        for (int shift : {0, 8, 16}) {
            int d = (dst >> shift) & 255;
            int s = std::min(255, int((src >> shift) & 255) * opacity * tone[shift/8] / 25500);
            int value = mode == 1 ? d+s : mode == 2 ? d-s :
                        mode == 3 ? div255(d*(255-alpha+s)+127) : s+div255(d*(255-alpha));
            result |= uint32_t(std::clamp(value, 0, 255)) << shift;
        }
        dst = result;
    }

    bool draw_layers(Buffer& screen, int tick, json& out, const World* vm) {
        const auto& config = title.startup;
        const int width = screen.width, height = screen.height;
        // Buffer is always at the game's logical resolution. Clip only the
        // destination; sampling must stay relative to the original origin.
        const auto clip_x = [width](int64_t x) { return int(std::clamp<int64_t>(x,0,width)); };
        const auto clip_y = [height](int64_t y) { return int(std::clamp<int64_t>(y,0,height)); };
        bool active = tick < title.menu_frame;
        if (!vm || !vm->on_map()) {
            for (int y = 0; y < height; ++y)
                std::fill_n(screen.pixels + y * screen.stride, width, 0xff000000u);
        }
        auto draw_fog = [&] {
            if (!fog || (vm && !vm->fog_enabled())) return;
            const auto& f = title.fog;
            active |= f.speed_x != 0 || f.speed_y != 0;
            auto offset = [tick](int speed, int period) {
                return int(int64_t(tick) * speed / 100 % period);
            };
            const auto dx = offset(f.speed_x, fog->w), dy = offset(f.speed_y, fog->h);
            const BlendLut lut(std::clamp(f.opacity, 0, 255), {100, 100, 100});
            const int mode = f.blend;
            std::vector<int> sx_map(static_cast<size_t>(width));
            for (int x = 0; x < width; ++x)
                sx_map[size_t(x)] = (x * config.width / width - dx + fog->w) % fog->w;
            std::vector<uint32_t> tmp_row(static_cast<size_t>(width));
            const int fog_op = std::clamp(f.opacity, 0, 255);
            const std::array<int,3> unit_tone = {100, 100, 100};
            for (int y = 0; y < height; ++y) {
                const int sy = (y * config.height / height - dy + fog->h) % fog->h;
                const auto* src_row = fog->pixels.data() + sy * fog->w;
                for (int x = 0; x < width; ++x) tmp_row[size_t(x)] = src_row[sx_map[size_t(x)]];
                blend_row_direct(screen.pixels + y * screen.stride, tmp_row.data(),
                                 width, fog_op, mode, unit_tone, lut);
            }
        };
        bool fog_drawn = false;
        const int frame = vm ? vm->title_frame() : tick;
        for (const auto& spec : vm ? vm->layers() : title.initial_pictures) {
            if (!fog_drawn && spec.id >= 0) { draw_fog(); fog_drawn = true; }
            if (frame < spec.start || spec.scale <= 0 || spec.scale_y <= 0) continue;
            const int opacity = spec.alpha(frame);
            active |= frame - spec.start < spec.duration;
            if (vm) out["layers"].push_back(spec.id);
            if (spec.empty_shape()) continue;
            if (spec.file.empty() && spec.rows_text.empty()) continue;
            if (replay_mode && spec.file.empty() && opacity > 0)
                out["captions"][std::to_string(spec.id)] = spec.text;
            if (spec.window_width > 0 && spec.file.front() == '<') {
                const auto proc = parse_procedural_window(spec.file);
                if (proc.kind == ProceduralWindow::Kind::none) continue;
                const int sw = spec.window_width, sh = spec.window_height;
                const int64_t dw = std::max<int64_t>(1, int64_t(sw)*spec.scale/100);
                const int64_t dh = std::max<int64_t>(1, int64_t(sh)*spec.scale_y/100);
                const auto offset = vm && spec.linked ? vm->camera_origin() : Point{};
                const int64_t left = int64_t(spec.x) + spec.offset_x - offset.x - (spec.anchor == 1 ? dw/2 : spec.anchor == 3 || spec.anchor == 4 ? dw : 0);
                const int64_t top = int64_t(spec.y) + spec.offset_y - offset.y - (spec.anchor == 1 ? dh/2 : spec.anchor == 2 || spec.anchor == 4 ? dh : 0);
                const int x0 = clip_x(left), x1 = clip_x(left+dw);
                const int y0 = clip_y(top), y1 = clip_y(top+dh);
                if (!opacity || x0 == x1 || y0 == y1) continue;
                for (int y = y0; y < y1; ++y) {
                    const int row = int((y-top) * sh / dh);
                    for (int x = x0; x < x1; ++x) {
                        const int col = int((x-left) * sw / dw);
                        uint32_t src = 0;
                        if (proc.kind == ProceduralWindow::Kind::frame) {
                            if (col != 0 && row != 0 && col != sw - 1 && row != sh - 1) continue;
                            src = 0xffffffffu;
                        } else if (proc.kind == ProceduralWindow::Kind::line) {
                            if (sw > 1 && sh > 1) {
                                const int expect = int(int64_t(col) * (sh - 1) / (sw - 1));
                                if (std::abs(row - expect) > 1) continue;
                            }
                            src = 0xffffffffu;
                        } else if (proc.kind == ProceduralWindow::Kind::circle ||
                                   proc.kind == ProceduralWindow::Kind::circle_frame) {
                            const float rx = std::max(0.5f, float(sw) * 0.5f);
                            const float ry = std::max(0.5f, float(sh) * 0.5f);
                            const float dx = (float(col) + 0.5f - rx) / rx;
                            const float dy = (float(row) + 0.5f - ry) / ry;
                            const float r2 = dx * dx + dy * dy;
                            if (r2 > 1.0f) continue;
                            if (proc.kind == ProceduralWindow::Kind::circle_frame &&
                                r2 < std::pow(1.0f - 1.5f / std::min(rx, ry), 2.0f)) continue;
                            src = 0xffffffffu;
                        } else if (proc.kind == ProceduralWindow::Kind::tri_up ||
                                   proc.kind == ProceduralWindow::Kind::tri_down ||
                                   proc.kind == ProceduralWindow::Kind::tri_left ||
                                   proc.kind == ProceduralWindow::Kind::tri_right) {
                            const float nx = (float(col) + 0.5f) / float(sw);
                            const float ny = (float(row) + 0.5f) / float(sh);
                            const bool inside =
                                proc.kind == ProceduralWindow::Kind::tri_right ? std::abs(ny - 0.5f) <= 0.5f * (1.0f - nx)
                              : proc.kind == ProceduralWindow::Kind::tri_left  ? std::abs(ny - 0.5f) <= 0.5f * nx
                              : proc.kind == ProceduralWindow::Kind::tri_up    ? std::abs(nx - 0.5f) <= 0.5f * ny
                                                                               : std::abs(nx - 0.5f) <= 0.5f * (1.0f - ny);
                            if (!inside) continue;
                            src = 0xffffffffu;
                        } else if (proc.kind == ProceduralWindow::Kind::grad_x ||
                                   proc.kind == ProceduralWindow::Kind::grad_y) {
                            const bool horiz = proc.kind == ProceduralWindow::Kind::grad_x;
                            const int pos = horiz ? col : row;
                            const int len = horiz ? sw : sh;
                            const uint8_t r = uint8_t(int(proc.start_rgb[0]) - (int(proc.start_rgb[0]) - int(proc.end_rgb[0])) * pos / len);
                            const uint8_t g = uint8_t(int(proc.start_rgb[1]) - (int(proc.start_rgb[1]) - int(proc.end_rgb[1])) * pos / len);
                            const uint8_t b = uint8_t(int(proc.start_rgb[2]) - (int(proc.start_rgb[2]) - int(proc.end_rgb[2])) * pos / len);
                            src = 0xff000000u | uint32_t(r) | (uint32_t(g) << 8) | (uint32_t(b) << 16);
                        } else {
                            src = 0xff000000u | uint32_t(proc.start_rgb[0]) |
                                  (uint32_t(proc.start_rgb[1]) << 8) | (uint32_t(proc.start_rgb[2]) << 16);
                        }
                        blend(screen.pixels[y*screen.stride+x], src, opacity, spec.blend, spec.tone);
                    }
                }
                continue;
            }
            const auto& image = spec.file.empty() ? caption(screen.env,spec) : texture(spec.file);
            if (replay_mode && spec.file.empty() && opacity > 0) {
                for (const auto& row : spec.rows_text)
                    for (const auto& run : row.runs)
                        if (run.icon >= 0 && !icons.at(run.icon).empty())
                            out["captionIcons"][std::to_string(spec.id)].push_back(run.icon);
            }
            const bool window = spec.window_width > 0 || spec.window_height > 0;
            const int sw = window ? spec.window_width : image.w / spec.columns;
            const int sh = window ? spec.window_height : image.h / spec.rows;
            if (!sw || !sh || !opacity) continue;
            std::optional<WindowAxis> horizontal, vertical;
            if (window) {
                horizontal.emplace(image.w,sw);
                vertical.emplace(image.h,sh);
            }
            const int u = ((spec.pattern-1) % spec.columns) * sw;
            const int v = ((spec.pattern-1) / spec.columns % spec.rows) * sh;
            const int64_t dw = std::max<int64_t>(1, int64_t(sw)*spec.scale/100);
            const int64_t dh = std::max<int64_t>(1, int64_t(sh)*spec.scale_y/100);
            const auto offset = vm && spec.linked ? vm->camera_origin() : Point{};
            const int64_t left = int64_t(spec.x) + spec.offset_x - offset.x - (spec.anchor == 1 ? dw/2 : spec.anchor == 3 || spec.anchor == 4 ? dw : 0);
            const int64_t top = int64_t(spec.y) + spec.offset_y - offset.y - (spec.anchor == 1 ? dh/2 : spec.anchor == 2 || spec.anchor == 4 ? dh : 0);
            if (spec.angle) {
                // Inverse map pixel centres inside the rotated quad's tight bounding box.
                const double radians = (spec.angle % 3600) * std::numbers::pi / 1800;
                const double c = std::cos(radians), s = std::sin(radians);
                const double cx = left + dw * 0.5, cy = top + dh * 0.5;
                const double hx = dw * 0.5, hy = dh * 0.5;
                const double ext_x = std::abs(hx * c) + std::abs(hy * s);
                const double ext_y = std::abs(hx * s) + std::abs(hy * c);
                const int rx0 = clip_x(int64_t(std::floor(cx - ext_x)));
                const int rx1 = clip_x(int64_t(std::ceil(cx + ext_x)));
                const int ry0 = clip_y(int64_t(std::floor(cy - ext_y)));
                const int ry1 = clip_y(int64_t(std::ceil(cy + ext_y)));
                if (rx0 >= rx1 || ry0 >= ry1) continue;
                const BlendLut lut(opacity, spec.tone);
                const int mode = spec.blend;
                const double inv_dw = 1.0 / double(dw), inv_dh = 1.0 / double(dh);
                const double step_px = c * inv_dw, step_py = -s * inv_dh;
                for (int y = ry0; y < ry1; ++y) {
                    const double dy = (y + 0.5) - cy;
                    const double dx0 = (rx0 + 0.5) - cx;
                    double px = (dx0 * c + dy * s) * inv_dw + 0.5;
                    double py = (dy * c - dx0 * s) * inv_dh + 0.5;
                    auto* dst_row = screen.pixels + y * screen.stride;
                    for (int x = rx0; x < rx1; ++x, px += step_px, py += step_py) {
                        if (px < 0.0 || px >= 1.0 || py < 0.0 || py >= 1.0) continue;
                        const int sx = u + int(px * sw), sy = v + int(py * sh);
                        blend_lut(dst_row[x], image.pixels[sy * image.w + sx], mode, lut);
                    }
                }
                continue;
            }
            const int x0 = clip_x(left), x1 = clip_x(left+dw);
            const int y0 = clip_y(top), y1 = clip_y(top+dh);
            if (x0 == x1 || y0 == y1) continue;
#ifdef WOLF_PERF_LOG
            const auto tl0 = std::chrono::steady_clock::now();
#endif
            const BlendLut lut(opacity, spec.tone);
            const int mode = spec.blend;
            const int count = x1 - x0;
            if (!window && dw == sw && dh == sh) {
                const int src_x0 = u + int(x0 - left);
                for (int y = y0; y < y1; ++y) {
                    const int sy = v + int(y - top);
                    blend_row_direct(screen.pixels + y * screen.stride + x0,
                                     image.pixels.data() + sy * image.w + src_x0,
                                     count, opacity, mode, spec.tone, lut);
                }
            } else {
                std::vector<int> sx_map(static_cast<size_t>(count));
                for (int x = x0; x < x1; ++x) {
                    const int col = int((x - left) * sw / dw);
                    sx_map[size_t(x - x0)] = window ? horizontal->sample(col) : u + col;
                }
                std::vector<uint32_t> tmp_row(static_cast<size_t>(count));
                for (int y = y0; y < y1; ++y) {
                    const int row = int((y - top) * sh / dh);
                    const int sy = window ? vertical->sample(row) : v + row;
                    const auto* src_row = image.pixels.data() + sy * image.w;
                    for (int i = 0; i < count; ++i) tmp_row[size_t(i)] = src_row[sx_map[size_t(i)]];
                    blend_row_direct(screen.pixels + y * screen.stride + x0,
                                     tmp_row.data(), count, opacity, mode, spec.tone, lut);
                }
            }
#ifdef WOLF_PERF_LOG
            const int64_t lus = std::chrono::duration_cast<std::chrono::microseconds>(
                std::chrono::steady_clock::now() - tl0).count();
            if (lus > perf.top_pic_us) {
                perf.top_pic_us = lus;
                perf.top_pic_id = spec.id;
                perf.top_pic_blend = spec.blend;
                perf.top_pic_angle = spec.angle;
                perf.top_pic_dw = int(dw);
                perf.top_pic_dh = int(dh);
            }
#endif
        }
        if (!fog_drawn) draw_fog();
        return active;
    }

    json frame(Buffer& screen, uint64_t now, int key, int pointer_x, int pointer_y, int buttons) {
        json out = json::object();
        auto sample = [&](World& world) {
            world.set_held_keys(held_keys);
            world.set_pointer(pointer_x, pointer_y, buttons);
        };
        if (scene) sample(scene->world);
        if (opening) sample(*opening);
        if (menu) sample(*menu);
        if (pending_text_ready) {
            pending_text_ready = false;
            if (scene && scene->world.awaiting_text()) scene->world.submit_text(pending_text);
            else if (opening && opening->awaiting_text()) opening->submit_text(pending_text);
            else if (menu && menu->awaiting_text()) menu->submit_text(pending_text);
            pending_text.clear();
        }
        if (!started) started = now;
#ifdef WOLF_DEBUG
        if (key == -3 || key == -4) {
            if (!replay_mode || !scene || opening || !scene->world.continuous() ||
                !scene->world.save_dir.empty())
                throw std::runtime_error("TAS checkpoint requires an active memory-only replay map");
            if (key == -3) checkpoint = std::make_unique<AndroidScene>(*scene);
            else {
                if (!checkpoint) throw std::runtime_error("Missing TAS checkpoint");
                scene = std::make_unique<AndroidScene>(*checkpoint);
                sample(scene->world);
            }
            key = -1;
        }
#endif
        int tick = int(std::min<uint64_t>((now - *started) * 60 / 1000, 0x7fffffff));
        // Direction codes are WOLF's cardinal values. 5 confirms, 0 cancels,
        // -1 just advances time, and 100+i selects a visible menu entry.
        auto choose = [&](size_t& cursor, size_t count) {
            if (!count) return;
            if (key == 8 || key == 2) cursor = (cursor + (key == 8 ? count-1 : 1)) % count;
            if (key >= 100 && size_t(key-100) < count) { cursor = size_t(key-100); key = 5; }
        };
        auto emit = [&](const Sound& cue) {
            std::string path;
            bool long_se = false;
            if (!cue.file.empty()) {
                const auto file = audio_asset(data, cue.file);
                const auto sz = fs::file_size(file);
                if (sz > 64 * 1024 * 1024)
                    throw std::runtime_error("Audio file exceeds playback limit");
                long_se = bool(opening) || sz > 256 * 1024;
                path = utf8(file);
            }
            out["sounds"].push_back({path,cue.volume,cue.pitch,cue.pan,int(cue.channel),cue.fade,
                                     long_se,cue.seek_ms});
        };
        auto play_title_sounds = [&] {
            while (title_sound < title.sounds.size() && tick >= title.sounds[title_sound].frame)
                emit(title.sounds[title_sound++]);
        };
        if (!branch) play_title_sounds();
        if (scene) scene->update(now);
        if (scene && scene->world.stopped()) key = -1;
        if (opening && (!opening->unsupported || key != 0)) {
            if (!opening->unsupported) {
                const int input = key == 5 ? 10 : key == 0 ? 11 : key > 0 ? key : 0;
                opening->advance_title(tick - chosen_at, input);
            }
        } else if (scene && intro >= branch->messages.size() && scene->world.awaiting_key()) {
            scene->world.press(key == 5 ? 10 : key == 0 ? 11 : key);
        } else if (key == 0) {
            if (scene && scene->world.talking() && !scene->world.continuous()) scene->world.dismiss();
            else if (scene && scene->world.continuous() && !scene->world.unsupported) {
                if (!scene->world.options.empty()) {
                    scene->world.cancel_choice();
                } else if (!scene->world.talking()) {
                    scene->world.feed_key(11);
                    scene->update(now);
                }
            } else if (branch) {
                scene.reset(); opening.reset(); branch.reset(); intro = 0;
                started = now;
                title_sound = 0;
            }
            else return {{"quit",true}};
        } else if (!branch && tick < title.menu_frame) {
            // The startup wait has not reached the choice yet.
        } else if (!branch && title.choices.empty() && title.continuation) {
            branch.emplace();
            chosen_at = tick;
            opening.emplace(*title.continuation);
            sample(*opening);
            opening->advance_title(0, -1);
        } else if (!branch) {
            choose(selected, title.choices.size());
            if (title.live_menu && !menu) {
                World::update_menu(title, menu, selected, 0);
                sample(*menu);
            }
            World::update_menu(title,menu,selected,tick-title.menu_frame);
            if (menu) {
                for (const auto& cue : menu->sounds) emit(cue);
                menu->sounds.clear();
            }
            if (key == 5) {
                // Static map previews are reserved for the opt-in quest sandbox.
                if (quest_preview) branch = preview_branch(data, title.choices.at(selected));
                else branch.emplace();
                if (branch->quit) return {{"quit",true}};
                if (!branch->target) {
                    chosen_at = tick;
                    opening.emplace(World::choose_title(title, selected, tick - title.menu_frame,
                                                        std::move(menu)));
                    sample(*opening);
                    branch->messages.clear();
                } else {
                    scene = std::make_unique<AndroidScene>(data, std::move(*branch->target));
                    sample(scene->world);
                    if (quest_preview) scene->world.enable_sample_quest();
                    branch->target.reset();
                }
            }
        } else if (intro < branch->messages.size()) {
            if (key == 5) ++intro;
        } else if (!scene) {
            if (key == 5) { branch.reset(); intro = 0; }
        } else if (!scene->walking()) {
            auto& w = scene->world;
            choose(w.selection, w.options.size());
            if (key == 5) w.interact();
            else if (key == 12 && w.continuous() && !w.talking()) {
                w.feed_key(12);
                scene->update(now);
            }
            else if (key == 2 || key == 4 || key == 6 || key == 8) scene->step(Facing(key), now);
            else if (key == 1 || key == 3 || key == 7 || key == 9) {
                const Facing h = (key == 1 || key == 7) ? Facing::left : Facing::right;
                const Facing v = (key == 1 || key == 3) ? Facing::down : Facing::up;
                scene->step_diagonal(h, v, now);
            }
        }
        auto options = [&](const std::vector<Choice>& items, size_t cursor) {
            for (const auto& c : items) {
                out["options"].push_back(c.label);
                out["colors"].push_back(c.color);
                out["optionRuns"].push_back(text_runs(inline_text(c.label)));
            }
            out["selection"] = cursor;
        };
        if ((opening && opening->quit_requested) || (scene && scene->world.quit_requested))
            return {{"quit",true}};
        World* pending = opening ? &*opening : scene ? &scene->world : nullptr;
        if (pending && pending->title_requested) {
            if (replay_mode)
                for (const auto& issue : pending->parallel_issues)
                    out["parallelIssues"].push_back({issue.common_id, issue.pc, issue.opcode, issue.args});
            title = std::move(*pending).restart_title();
            scene.reset();
            opening.reset();
            menu.reset();
            branch.reset();
#ifdef WOLF_DEBUG
            checkpoint.reset();
#endif
            prepare_title();
            started = now;
            tick = chosen_at = 0;
            intro = title_sound = 0;
            selected = title.selection;
            out.erase("sounds");
            out["returnedToTitle"] = true;
            play_title_sounds();
        }
        if (opening) {
            for (const auto& cue : opening->sounds) emit(cue);
            opening->sounds.clear();
            if (opening->on_map()) {
                opening->attach_clock(now);
                scene = std::make_unique<AndroidScene>(std::move(*opening));
                opening.reset();
            } else if (!opening->talking() && !opening->live_title() && !opening->unsupported) {
                opening.reset();
                branch.reset();
            }
        }
        if (scene) {
            auto& w = scene->world;
#ifdef WOLF_PERF_LOG
            const auto t_map0 = std::chrono::steady_clock::now();
#endif
            scene->draw(screen, now);
#ifdef WOLF_PERF_LOG
            const auto t_map1 = std::chrono::steady_clock::now();
            perf.map_us += std::chrono::duration_cast<std::chrono::microseconds>(t_map1 - t_map0).count();
#endif
            if (replay_mode) {
                const auto view = scene->rendered_camera();
                out["camera"] = {view.x,view.y};
                if (!scene->missing_base_tiles().empty())
                    out["missingTiles"] = scene->missing_base_tiles();
            }
            out["map"] = w.place.name;
            out["x"] = w.player.x;
            out["y"] = w.player.y;
            out["item"] = w.inventory();
            out["gold"] = w.money();
            out["party"] = 1 + w.followers.size();
#ifdef WOLF_PERF_LOG
            const auto t_pic0 = std::chrono::steady_clock::now();
#endif
            const bool layers = w.continuous() && draw_layers(screen, tick, out, &w);
#ifdef WOLF_PERF_LOG
            const auto t_pic1 = std::chrono::steady_clock::now();
            perf.pic_us += std::chrono::duration_cast<std::chrono::microseconds>(t_pic1 - t_pic0).count();
#endif
            const auto flash = w.effects.screen_flash();
            if (flash[3]) out["screenFlash"] = flash;
            out["active"] = scene->walking() || w.waiting() || w.effects.animated() ||
                            (!w.unsupported && (layers || w.continuous()));
            if (w.continuous()) {
                out["event"] = w.current_event();
                if (replay_mode) {
                    auto& erased = out["erasedEvents"] = json::array();
                    for (const auto& event : w.place.map.events)
                        if (w.erased(event.id)) erased.push_back(event.id);
                }
                out["openingFrame"] = w.title_frame() - title.menu_frame;
                for (const auto& issue : w.parallel_issues)
                    out["parallelIssues"].push_back({issue.common_id, issue.pc, issue.opcode, issue.args});
                if (auto issue = w.issue())
                    out["issue"] = {issue->common_id, issue->pc, issue->opcode, issue->args};
            }
            out["walking"] = scene->walking();
            out["talking"] = w.talking();
            out["canWalk"] = w.can_walk();
            out["speaker"] = w.speaker;
            out["message"] = w.message;
            out["unsupported"] = w.unsupported;
            options(w.options, w.selection);
            for (const auto& [id, p] : w.pictures)
                out["pictures"].push_back({p.text, p.position.x, p.position.y});
            for (const auto& se : w.sounds) emit(se);
            w.sounds.clear();
        } else {
            const World* current = opening ? &*opening : menu.get();
            out["active"] = draw_layers(screen, tick, out, current) || menu ||
                            (opening && !opening->unsupported) || (!branch && title_sound < title.sounds.size());
            if (current) {
                if (current->is_holding_black()) AndroidScene::apply_tone(screen, {0, 0, 0});
                const auto flash = current->effects.screen_flash();
                if (flash[3]) out["screenFlash"] = flash;
            }
            out["startupMap"] = title.startup.map;
            out["deferred"] = title.deferred;
            for (const auto& issue : current ? current->parallel_issues : title.parallel_issues)
                out["parallelIssues"].push_back({issue.common_id, issue.pc, issue.opcode, issue.args});
            if (!branch && tick >= title.menu_frame) {
                options(title.choices, selected);
                out["window"] = title.window;
                if (title.continuation) out["menuSize"] = title.continuation->choice_size();
                if (title.menu_x != -1) out["menuX"] = title.menu_x * 640.0 / title.startup.width;
                if (title.menu_y != -1) out["menuY"] = title.menu_y * 480.0 / title.startup.height;
            } else if (opening) {
                out["openingFrame"] = opening->title_frame() - title.menu_frame;
                out["unsupported"] = opening->unsupported;
                if (auto issue = opening->issue())
                    out["issue"] = {issue->common_id, issue->pc, issue->opcode, issue->args};
                if (!opening->message.empty()) out["message"] = opening->message;
                options(opening->options, opening->selection);
            }
        }
        if (scene && scene->world.awaiting_text())
            out["textInput"] = scene->world.text_input_max();
        else if (opening && opening->awaiting_text())
            out["textInput"] = opening->text_input_max();
        else if (!branch && menu && menu->awaiting_text())
            out["textInput"] = menu->text_input_max();
        if (branch && intro < branch->messages.size()) out["message"] = branch->messages[intro];
        const World* vm = scene ? &scene->world : opening ? &*opening : nullptr;
        if (const World* input = vm ? vm : menu.get(); input && input->uses_pointer())
            out["usesPointer"] = true;
        if (vm) {
            out["centered"] = vm->message_centered;
            out["face"] = vm->face_id();
            if (!vm->message.empty()) {
                const auto offset = vm->pause_offset();
                out["pauseOffset"] = {offset.x,offset.y};
                if (vm->message_origin.x != -1 || vm->message_origin.y != -1 || vm->message_size > 0)
                    out["messageLayout"] = {vm->message_origin.x,vm->message_origin.y,vm->message_size};
                std::istringstream lines(vm->message);
                int line_count = 0, current_font = 0;
                for (std::string line; std::getline(lines,line);) {
                    if (++line_count > 512) break;
                    const auto runs = inline_text(line, current_font, &current_font);
                    bool icons = false, styled = false;
                    for (const auto& run : runs) {
                        icons |= run.icon >= 0;
                        styled |= run.icon >= 0 || run.font != 0;
                    }
                    if (icons) out["messageIcons"] = true;
                    if (styled) out["messageStyled"] = true;
                    out["messageRuns"].push_back(text_runs(runs));
                }
            }
            if (!vm->options.empty()) {
                const auto origin = vm->choice_origin();
                if (origin.x != -1) out["menuX"] = origin.x * 640.0 / title.startup.width;
                if (origin.y != -1) out["menuY"] = origin.y * 480.0 / title.startup.height;
                out["window"] = vm->choice_window();
                out["menuSize"] = vm->choice_size();
            }
            out["mapId"] = vm->place.map_id;
            out["saved"] = vm->games_saved;
            out["loaded"] = vm->games_loaded;
            out["keyWait"] = vm->awaiting_key();
            out["confirmReady"] = vm->accepts_auto_confirm();
            for (const auto& layer : vm->layers()) {
                if (layer.blink) { out["active"] = true; break; }
            }
        }
        if (out.contains("options") || out.contains("message")) {
            out["windowArt"] = window_art;
            out["uiFrame"] = tick;
            bool menu_onscreen = true;
            if (out.contains("options")) {
                int ox = -1, oy = -1;
                if (vm && !vm->options.empty()) {
                    const auto origin = vm->choice_origin();
                    ox = origin.x; oy = origin.y;
                } else if (!branch && tick >= title.menu_frame) {
                    ox = title.menu_x; oy = title.menu_y;
                }
                const int w = title.startup.width, h = title.startup.height;
                if ((ox != -1 && (ox < -100 || ox > w+100)) ||
                    (oy != -1 && (oy < -100 || oy > h+100)))
                    menu_onscreen = false;
            }
            if ((out.contains("options") && menu_onscreen &&
                 !window_art["cursor"].is_null() && title.window_art.cursor.frames > 1) ||
                (out.contains("message") && !window_art["pause"].is_null() && title.window_art.pause.frames > 1))
                out["active"] = true;
        }
        return out;
    }
};

void fail(JNIEnv* env, const std::exception& e) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), e.what());
}

constexpr size_t wcs_max_bytes = 16u * 1024u * 1024u;
constexpr uint32_t wcs_format = 0x01534357u;

uint64_t wcs_hash_bytes(std::string_view data) {
    uint64_t hash = 14695981039346656037ull;
    for (unsigned char byte : data) hash = (hash ^ byte) * 1099511628211ull;
    return hash;
}

uint32_t wcs_checksum(std::span<const uint8_t> data) {
    return uint32_t(wcs_hash_bytes({reinterpret_cast<const char*>(data.data()), data.size()}));
}

fs::path wcs_slot_file(const fs::path& directory, const std::string& key) {
    return directory / (std::to_string(wcs_hash_bytes(key)) + ".wcs");
}

bool is_valid_slot_key(std::string_view key) {
    return !key.empty() && key.size() <= 1024 && key.front() != '/' &&
           key.find("..") == std::string_view::npos &&
           key.find(':') == std::string_view::npos &&
           key.find('\\') == std::string_view::npos &&
           key.find('\0') == std::string_view::npos;
}

std::string read_jbyte_string(JNIEnv* env, jbyteArray array, const char* label) {
    if (!array) throw std::runtime_error(std::string("Missing ") + label);
    const jsize len = env->GetArrayLength(array);
    if (len <= 0) throw std::runtime_error(std::string("Empty ") + label);
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(array, 0, len, reinterpret_cast<jbyte*>(out.data()));
    if (env->ExceptionCheck()) throw std::runtime_error(std::string("Failed to read ") + label);
    return out;
}

std::vector<uint8_t> read_bounded_file(const fs::path& path, size_t min_size, size_t max_size) {
    if (!fs::exists(path) || fs::is_symlink(path) || !fs::is_regular_file(path))
        throw std::runtime_error("Save file is missing or not a regular file");
    const auto sz = fs::file_size(path);
    if (sz < min_size || sz > max_size)
        throw std::runtime_error("Save file size is outside supported bounds");
    std::vector<uint8_t> bytes(static_cast<size_t>(sz));
    std::ifstream in(path, std::ios::binary);
    if (!in.read(reinterpret_cast<char*>(bytes.data()), std::streamsize(sz)))
        throw std::runtime_error("Failed to read save file");
    return bytes;
}

void write_file_atomic(const fs::path& target, std::span<const uint8_t> bytes) {
    if (target.empty() || fs::is_symlink(target))
        throw std::runtime_error("Invalid output save path");
    const auto parent = target.parent_path();
    if (!parent.empty()) {
        fs::create_directories(parent);
        if (fs::is_symlink(parent))
            throw std::runtime_error("Output save directory is a symlink");
    }
    const auto tmp = parent / (".sav_" + std::to_string(std::random_device{}()) + ".tmp");
    if (fs::exists(tmp) || fs::is_symlink(tmp))
        throw std::runtime_error("Temporary save path collision");
    std::ofstream out(tmp, std::ios::binary);
    if (!out) throw std::runtime_error("Cannot open output save file");
    out.write(reinterpret_cast<const char*>(bytes.data()), std::streamsize(bytes.size()));
    out.close();
    std::error_code ec;
    if (out) fs::rename(tmp, target, ec);
    if (!out || ec) {
        fs::remove(tmp, ec);
        throw std::runtime_error("Failed to write output save file");
    }
}

struct WcsWriter {
    std::vector<uint8_t> bytes;
    void word(uint32_t v) {
        if (bytes.size() > wcs_max_bytes - 4) throw std::length_error("WCS save too large");
        for (int i = 0; i < 4; ++i) bytes.push_back(uint8_t((v >> (8 * i)) & 0xffu));
    }
    void size(size_t count) {
        if (count > wcs_max_bytes) throw std::length_error("WCS field too large");
        word(uint32_t(count));
    }
    void text(const std::string& v) {
        size(v.size());
        if (v.size() > wcs_max_bytes - bytes.size()) throw std::length_error("WCS save too large");
        bytes.insert(bytes.end(), v.begin(), v.end());
    }
};

struct WcsReader {
    std::span<const uint8_t> bytes;
    uint32_t word() {
        if (bytes.size() < 4) throw std::runtime_error("Truncated WCS save");
        uint32_t v = 0;
        for (int i = 0; i < 4; ++i) v |= uint32_t(bytes[i]) << (8 * i);
        bytes = bytes.subspan(4);
        return v;
    }
    int number() { return std::bit_cast<int32_t>(word()); }
    uint32_t count(size_t limit) {
        const auto n = word();
        if (n > limit) throw std::runtime_error("Invalid WCS field count");
        return n;
    }
    std::string text() {
        const auto sz = count(1u << 20);
        if (sz > bytes.size()) throw std::runtime_error("Truncated WCS string");
        std::string v(reinterpret_cast<const char*>(bytes.data()), sz);
        bytes = bytes.subspan(sz);
        return v;
    }
};

std::string read_wcs_key_from_bytes(std::span<const uint8_t> bytes) {
    WcsReader r{bytes};
    if (r.word() != wcs_format) throw std::runtime_error("Not a valid WCS save file");
    const uint32_t expected = r.word();
    if (expected != wcs_checksum(r.bytes)) throw std::runtime_error("WCS checksum mismatch");
    auto key = r.text();
    if (!is_valid_slot_key(key)) throw std::runtime_error("Invalid WCS slot key");
    return key;
}

struct QuickSaveDbTable {
    std::vector<std::vector<int>> numbers;
    std::vector<std::vector<std::string>> strings;
};

struct QuickSavePayload {
    NativeSaveSnapshot snapshot;
    std::vector<QuickSaveDbTable> db_tables;
    bool has_db = false;
};

QuickSavePayload parse_wcs_payload(std::span<const uint8_t> bytes) {
    WcsReader r{bytes};
    if (r.word() != wcs_format) throw std::runtime_error("Not a valid WCS save file");
    const uint32_t expected = r.word();
    if (expected != wcs_checksum(r.bytes)) throw std::runtime_error("WCS checksum mismatch");
    const auto key = r.text();
    if (!is_valid_slot_key(key)) throw std::runtime_error("Invalid WCS slot key");

    QuickSavePayload payload;
    auto& snap = payload.snapshot;
    for (auto i = r.count(200000); i; --i) {
        const int address = r.number();
        const int val = r.number();
        if (address >= 2000000 && address < 3000000) {
            snap.globals[address] = val;
        } else if (address >= 9000000 && address < 9001000) {
            const int id = address - 9000000;
            snap.system_vars[id] = val;
            if (id == 29) snap.playtime_seconds = std::max(0, val);
            else if (id == 30) snap.playtime_millis = std::clamp(val, 0, 999);
        } else if (!(address >= 15000000 && address < 16000000 && (address % 100 < 5 || address % 100 > 9)) &&
                   !(address >= 1100000000 && address < 1200000000)) {
            throw std::runtime_error("Invalid WCS numeric variable address");
        }
    }
    for (auto i = r.count(100000); i; --i) {
        const int address = r.number();
        auto val = r.text();
        if (address >= 3000000 && address < 3100000) {
            snap.strings[address] = std::move(val);
        } else if (!(address >= 9900000 && address < 9901000) &&
                   !(address >= 15000000 && address < 16000000 && address % 100 >= 5 && address % 100 <= 9) &&
                   !(address >= 1100000000 && address < 1200000000)) {
            throw std::runtime_error("Invalid WCS string variable address");
        }
    }
    if (r.bytes.empty()) throw std::runtime_error("WCS save contains no world state");

    r.word(); // config.version
    snap.map_id = r.number();
    snap.hero_half_x = int(r.count(20000));
    snap.hero_half_y = int(r.count(20000));
    snap.facing = r.number();
    if (snap.facing != 2 && snap.facing != 4 && snap.facing != 6 && snap.facing != 8)
        throw std::runtime_error("Invalid WCS facing direction");
    snap.hero_graphic = r.text();
    const auto follower_count = r.count(16);
    snap.followers.reserve(follower_count);
    for (uint32_t i = 0; i < follower_count; ++i) snap.followers.push_back(r.text());
    snap.party_hidden = r.count(1) != 0;
    snap.motion_opacity = int(r.count(255));
    snap.motion_speed = int(r.count(6));
    r.count(2);  // motion.width
    r.count(4);  // motion.pattern
    r.count(31); // animation
    snap.motion_through = r.count(1) != 0;
    snap.motion_fixed = r.count(1) != 0;
    snap.motion_above = r.count(1) != 0;
    for (auto& ch : snap.screen_tone) ch = int(r.count(200));
    for (auto i = r.count(1000); i; --i) {
        const int id = int(r.count(999));
        snap.system_strings[id] = r.text();
    }
    if (!r.bytes.empty()) {
        for (auto i = r.count(100000); i; --i) {
            r.text();
            r.word();
            for (int k = 0; k < 10; ++k) r.number();
        }
        if (!r.bytes.empty()) {
            const size_t table_count = r.count(1000);
            payload.db_tables.resize(table_count);
            for (size_t t = 0; t < table_count; ++t) {
                auto& table = payload.db_tables[t];
                const size_t n_rows = r.count(100000);
                table.numbers.resize(n_rows);
                for (size_t row = 0; row < n_rows; ++row) {
                    const size_t n_cols = r.count(10000);
                    table.numbers[row].resize(n_cols);
                    for (size_t col = 0; col < n_cols; ++col) {
                        table.numbers[row][col] = r.number();
                    }
                }
                const size_t s_rows = r.count(100000);
                table.strings.resize(s_rows);
                for (size_t row = 0; row < s_rows; ++row) {
                    const size_t s_cols = r.count(10000);
                    table.strings[row].resize(s_cols);
                    for (size_t col = 0; col < s_cols; ++col) {
                        table.strings[row][col] = r.text();
                    }
                }
            }
            payload.has_db = true;
        }
    }
    return payload;
}

NativeSaveSnapshot parse_wcs_to_snapshot(std::span<const uint8_t> bytes) {
    return parse_wcs_payload(bytes).snapshot;
}

bool apply_quicksave_db(World& world, const std::vector<QuickSaveDbTable>& tables) {
    if (tables.size() != world.db.state.size()) return false;
    for (size_t t = 0; t < tables.size(); ++t) {
        const auto& src = tables[t];
        const auto& dst = world.db.state[t];
        if (src.numbers.size() != dst.numbers.size() ||
            src.strings.size() != dst.strings.size()) return false;
        for (size_t r = 0; r < src.numbers.size(); ++r) {
            if (src.numbers[r].size() != dst.numbers[r].size()) return false;
        }
        for (size_t r = 0; r < src.strings.size(); ++r) {
            if (src.strings[r].size() != dst.strings[r].size()) return false;
        }
    }
    for (size_t t = 0; t < tables.size(); ++t) {
        world.db.state[t].numbers = tables[t].numbers;
        world.db.state[t].strings = tables[t].strings;
    }
    return true;
}

constexpr const char* quicksave_filename = "quicksave.wcs";
constexpr const char* quicksave_slot_key = "quicksave";

std::vector<uint8_t> serialize_world_to_wcs(const World& world,
                                            const NativeSaveSnapshot& snapshot,
                                            const std::string& key) {
    WcsWriter out;
    out.word(wcs_format);
    out.word(0); // checksum placeholder
    out.text(key);

    std::map<int, int> numbers = snapshot.globals;
    for (const auto& [id, val] : snapshot.system_vars) numbers[9000000 + id] = val;
    numbers[9000029] = snapshot.playtime_seconds;
    numbers[9000030] = snapshot.playtime_millis;
    if (!numbers.contains(9000119)) numbers[9000119] = world.config.base_scale();

    out.size(numbers.size());
    for (const auto& [addr, val] : numbers) {
        out.word(std::bit_cast<uint32_t>(addr));
        out.word(std::bit_cast<uint32_t>(val));
    }
    out.size(snapshot.strings.size());
    for (const auto& [addr, text] : snapshot.strings) {
        out.word(std::bit_cast<uint32_t>(addr));
        out.text(text);
    }

    // Slot world state (matches wolf-core World::game_save layout)
    out.word(world.config.version);
    out.word(std::bit_cast<uint32_t>(world.place.map_id));
    const auto half = world.player_half();
    out.word(std::bit_cast<uint32_t>(half.x));
    out.word(std::bit_cast<uint32_t>(half.y));
    out.word(std::bit_cast<uint32_t>(int(world.facing)));
    out.text(world.hero);
    out.size(world.followers.size());
    for (const auto& f : world.followers) out.text(f);
    out.word(world.party_hidden ? 1u : 0u);
    out.word(uint32_t(snapshot.motion_opacity));
    out.word(uint32_t(snapshot.motion_speed));
    out.word(0u); // motion.width
    out.word(1u); // motion.pattern
    out.word(1u | ((3u + 1u) << 2)); // animate=true, idle=false, animation_speed=3
    out.word(snapshot.motion_through ? 1u : 0u);
    out.word(snapshot.motion_fixed ? 1u : 0u);
    out.word(snapshot.motion_above ? 1u : 0u);
    for (int ch : snapshot.screen_tone) out.word(uint32_t(ch));
    out.size(snapshot.system_strings.size());
    for (const auto& [id, text] : snapshot.system_strings) {
        out.word(uint32_t(id));
        out.text(text);
    }
    out.size(0); // locals
    out.size(world.db.state.size());
    for (const auto& table : world.db.state) {
        out.size(table.numbers.size());
        for (const auto& row : table.numbers) {
            out.size(row.size());
            for (int v : row) out.word(std::bit_cast<uint32_t>(v));
        }
        out.size(table.strings.size());
        for (const auto& row : table.strings) {
            out.size(row.size());
            for (const auto& v : row) out.text(v);
        }
    }
    out.size(0); // common_values
    out.size(0); // common_strings

    const uint32_t sum = wcs_checksum(std::span<const uint8_t>(out.bytes).subspan(8));
    for (int i = 0; i < 4; ++i) out.bytes[4 + size_t(i)] = uint8_t((sum >> (8 * i)) & 0xffu);
    return out.bytes;
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_tyranor_runtime_wolf_GameView_open(JNIEnv* env, jobject, jbyteArray folder,
                                            jbyteArray cache_folder, jboolean quest, jboolean replay,
                                            jint profile) {
    try {
        install_codecs(env);
        std::string path(env->GetArrayLength(folder), '\0');
        env->GetByteArrayRegion(folder, 0, jsize(path.size()), reinterpret_cast<jbyte*>(path.data()));
        std::string cache(env->GetArrayLength(cache_folder), '\0');
        env->GetByteArrayRegion(cache_folder, 0, jsize(cache.size()),
                                reinterpret_cast<jbyte*>(cache.data()));
        return reinterpret_cast<jlong>(new Session(fs::path(path), fs::path(cache), quest, replay, profile));
    } catch (const std::exception& e) { fail(env, e); return 0; }
}

#ifdef WOLF_DEBUG
extern "C" JNIEXPORT jintArray JNICALL
Java_com_tyranor_runtime_wolf_GameView_replayActor(JNIEnv* env, jobject, jlong handle, jint event) {
    try {
        const auto& session = *reinterpret_cast<Session*>(handle);
        if (!session.replay_mode || !session.scene || event < 0)
            throw std::runtime_error("Actor check requires a replay map and a valid event ID");
        const auto& world = session.scene->world;
        for (const auto& actor : world.place.map.events) {
            if (actor.id != uint32_t(event)) continue;
            const auto* page = world.active_page(actor);
            if (!page) break;
            const auto pose = world.event_pose(actor, page);
            const jint values[] = {pose.half.x, pose.half.y, int(pose.direction)};
            auto result = env->NewIntArray(3);
            if (result) env->SetIntArrayRegion(result, 0, 3, values);
            return result;
        }
        throw std::runtime_error("No active page for requested event");
    } catch (const std::exception& e) { fail(env, e); return nullptr; }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_tyranor_runtime_wolf_GameView_replayGlobal(JNIEnv* env, jobject, jlong handle, jint index) {
    try {
        auto& session = *reinterpret_cast<Session*>(handle);
        return session.replay_world().global_number(index);
    } catch (const std::exception& e) { fail(env, e); return 0; }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_tyranor_runtime_wolf_GameView_replayCell(JNIEnv* env, jobject, jlong handle,
                                                jint table, jint row, jint field) {
    // Only read a requested cell at an assertion boundary. No database dump
    // in the per-frame JSON and no fallback to a missing row's default.
    try {
        auto& session = *reinterpret_cast<Session*>(handle);
        auto& tables = session.replay_world().db.state;
        if (size_t(table) < tables.size()) {
            if (const auto* cell = tables[table].numeric_cell(row,field)) return *cell;
        }
        throw std::runtime_error("Missing or non-numeric database cell");
    } catch (const std::exception& e) { fail(env, e); return 0; }
}

#endif
extern "C" JNIEXPORT jint JNICALL
Java_com_tyranor_runtime_wolf_GameView_frameSize(JNIEnv*, jobject, jlong handle) {
    const auto& config = reinterpret_cast<Session*>(handle)->title.startup;
    return (config.width << 16) | config.height;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_tyranor_runtime_wolf_GameView_fontInfo(JNIEnv* env, jobject, jlong handle) {
    try {
        const auto& session = *reinterpret_cast<Session*>(handle);
        const auto encoded = session.font_specs.dump();
        auto bytes = env->NewByteArray(jsize(encoded.size()));
        if (bytes) env->SetByteArrayRegion(bytes, 0, jsize(encoded.size()),
                                           reinterpret_cast<const jbyte*>(encoded.data()));
        return bytes;
    } catch (const std::exception& e) { fail(env, e); return nullptr; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_tyranor_runtime_wolf_GameView_render(JNIEnv* env, jobject, jlong handle, jobject bitmap,
                                             jlong now, jint key, jint x, jint y, jint buttons) {
    try {
        auto& session = *reinterpret_cast<Session*>(handle);
#ifdef WOLF_PERF_LOG
        const auto t0 = std::chrono::steady_clock::now();
        const int64_t map_before = session.perf.map_us;
        const int64_t pic_before = session.perf.pic_us;
#endif
        Buffer screen(env, bitmap, session.title.startup);
        auto out = session.frame(screen, now, key, x, y, buttons);
#ifdef WOLF_PERF_LOG
        const auto t_json0 = std::chrono::steady_clock::now();
#endif
        auto encoded = out.dump();
#ifdef WOLF_PERF_LOG
        const auto t1 = std::chrono::steady_clock::now();
        const int64_t total_us = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count();
        const int64_t json_us = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t_json0).count();
        const int64_t map_us = session.perf.map_us - map_before;
        const int64_t pic_us = session.perf.pic_us - pic_before;
        session.perf.vm_us += std::max<int64_t>(0, total_us - json_us - map_us - pic_us);
        session.perf.json_us += json_us;
        session.perf.total_us += total_us;
        if (total_us > session.perf.max_us) session.perf.max_us = total_us;
        if (++session.perf.frames >= 60) {
            const double n = session.perf.frames * 1000.0;
            const std::string m = out.contains("map") && out["map"].is_string()
                ? out["map"].get<std::string>() : "(title)";
            const size_t nlayers = out.contains("layers") && out["layers"].is_array()
                ? out["layers"].size() : 0;
            __android_log_print(ANDROID_LOG_INFO, "WolfPerf",
                "avg(ms) vm=%.2f map=%.2f pic=%.2f json=%.2f total=%.2f | max=%.2f | topPic(id=%d %.2fms %dx%d b=%d a=%d) | map=%s layers=%zu",
                session.perf.vm_us / n, session.perf.map_us / n, session.perf.pic_us / n,
                session.perf.json_us / n, session.perf.total_us / n, session.perf.max_us / 1000.0,
                session.perf.top_pic_id, session.perf.top_pic_us / 1000.0,
                session.perf.top_pic_dw, session.perf.top_pic_dh,
                session.perf.top_pic_blend, session.perf.top_pic_angle,
                m.c_str(), nlayers);
            session.perf = {};
        }
#endif
        auto bytes = env->NewByteArray(jsize(encoded.size()));
        if (bytes) env->SetByteArrayRegion(bytes, 0, jsize(encoded.size()),
                                            reinterpret_cast<const jbyte*>(encoded.data()));
        return bytes;
    } catch (const std::exception& e) { fail(env, e); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_GameView_submitText(JNIEnv* env, jobject, jlong handle, jstring text) {
    if (!handle || !text) return;
    auto& session = *reinterpret_cast<Session*>(handle);
    const char* chars = env->GetStringUTFChars(text, nullptr);
    if (!chars) return;
    session.pending_text = chars;
    session.pending_text_ready = true;
    env->ReleaseStringUTFChars(text, chars);
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_GameView_setHeldKeys(JNIEnv*, jobject, jlong handle, jint mask) {
    if (!handle) return;
    reinterpret_cast<Session*>(handle)->held_keys = uint16_t(mask & 0x1fde);
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_GameView_close(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Session*>(handle);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tyranor_runtime_wolf_NativeSaveBridge_nativeGameSaveDir(JNIEnv* env, jclass,
                                                                 jbyteArray saves_base,
                                                                 jbyteArray game_dir) {
    try {
        const auto base = read_jbyte_string(env, saves_base, "savesBase");
        const auto game = read_jbyte_string(env, game_dir, "gameDir");
        const auto resolved = utf8(game_save_dir(fs::path(base), fs::path(game)));
        return env->NewStringUTF(resolved.c_str());
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    } catch (...) {
        fail(env, std::runtime_error("Unknown native error"));
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tyranor_runtime_wolf_NativeSaveBridge_nativeSlotFilePath(JNIEnv* env, jclass,
                                                                  jbyteArray saves_base,
                                                                  jbyteArray game_dir,
                                                                  jbyteArray slot_key) {
    try {
        const auto base = read_jbyte_string(env, saves_base, "savesBase");
        const auto game = read_jbyte_string(env, game_dir, "gameDir");
        const auto key = read_jbyte_string(env, slot_key, "slotKey");
        if (!is_valid_slot_key(key)) throw std::runtime_error("Invalid save slot key");
        const auto dir = game_save_dir(fs::path(base), fs::path(game));
        const auto resolved = utf8(wcs_slot_file(dir, key));
        return env->NewStringUTF(resolved.c_str());
    } catch (const std::exception& e) {
        fail(env, e);
        return nullptr;
    } catch (...) {
        fail(env, std::runtime_error("Unknown native error"));
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_tyranor_runtime_wolf_NativeSaveBridge_nativeReadWcsKey(JNIEnv* env, jclass,
                                                                jbyteArray wcs_path) {
    try {
        const auto path = read_jbyte_string(env, wcs_path, "wcsPath");
        const auto bytes = read_bounded_file(fs::path(path), 16, wcs_max_bytes);
        const auto key = read_wcs_key_from_bytes(bytes);
        return env->NewStringUTF(key.c_str());
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tyranor_runtime_wolf_NativeSaveBridge_nativeExportSav(JNIEnv* env, jclass,
                                                               jbyteArray game_dir,
                                                               jbyteArray cache_dir,
                                                               jbyteArray wcs_path,
                                                               jbyteArray sav_out_path) {
    try {
        install_codecs(env);
        const auto game = read_jbyte_string(env, game_dir, "gameDir");
        const auto cache = read_jbyte_string(env, cache_dir, "cacheDir");
        const auto wcs = read_jbyte_string(env, wcs_path, "wcsPath");
        const auto sav_out = read_jbyte_string(env, sav_out_path, "savOutPath");

        const auto wcs_bytes = read_bounded_file(fs::path(wcs), 16, wcs_max_bytes);
        const auto snapshot = parse_wcs_to_snapshot(wcs_bytes);
        const auto data = prepare_data(fs::path(game), fs::path(cache));

        World world(data, transfer(data, {-1, snapshot.hero_half_x / 2,
                                          snapshot.hero_half_y / 2, snapshot.map_id}));
        if (!world.import_native_save_snapshot(snapshot))
            throw std::runtime_error("Failed to load WCS snapshot into game world");
        const auto sav_bytes = world.export_native_save();
        write_file_atomic(fs::path(sav_out), sav_bytes);
        return JNI_TRUE;
    } catch (const std::exception& e) {
        fail(env, e);
        return JNI_FALSE;
    } catch (...) {
        fail(env, std::runtime_error("Unknown native error"));
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tyranor_runtime_wolf_NativeSaveBridge_nativeImportSav(JNIEnv* env, jclass,
                                                               jbyteArray game_dir,
                                                               jbyteArray cache_dir,
                                                               jbyteArray sav_path,
                                                               jbyteArray wcs_out_path,
                                                               jbyteArray slot_key) {
    try {
        install_codecs(env);
        const auto game = read_jbyte_string(env, game_dir, "gameDir");
        const auto cache = read_jbyte_string(env, cache_dir, "cacheDir");
        const auto sav = read_jbyte_string(env, sav_path, "savPath");
        const auto wcs_out = read_jbyte_string(env, wcs_out_path, "wcsOutPath");
        const auto key = read_jbyte_string(env, slot_key, "slotKey");
        if (!is_valid_slot_key(key)) throw std::runtime_error("Invalid save slot key");

        const auto sav_bytes = read_bounded_file(fs::path(sav), 139, wcs_max_bytes);
        const auto envelope = decode_native_save(sav_bytes);
        const auto snapshot = decode_native_save_snapshot(envelope.snapshot);
        const auto data = prepare_data(fs::path(game), fs::path(cache));

        World world(data, transfer(data, {-1, snapshot.hero_half_x / 2,
                                          snapshot.hero_half_y / 2, snapshot.map_id}));
        if (!world.import_native_save(sav_bytes))
            throw std::runtime_error("Failed to import native .sav into game world");
        const auto wcs_bytes = serialize_world_to_wcs(world, snapshot, key);
        write_file_atomic(fs::path(wcs_out), wcs_bytes);
        return JNI_TRUE;
    } catch (const std::exception& e) {
        fail(env, e);
        return JNI_FALSE;
    } catch (...) {
        fail(env, std::runtime_error("Unknown native error"));
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tyranor_runtime_wolf_QuickSaveBridge_nativeQuickSave(JNIEnv*, jclass, jlong handle) {
    if (!handle) return JNI_FALSE;
    try {
        const auto& session = *reinterpret_cast<Session*>(handle);
        if (session.save_dir.empty()) return JNI_FALSE;
        if (!session.scene || !session.scene->world.on_map() || session.scene->world.place.map_id < 0)
            return JNI_FALSE;
        const auto snapshot = session.scene->world.export_native_save_snapshot();
        const auto wcs_bytes = serialize_world_to_wcs(session.scene->world, snapshot, quicksave_slot_key);
        write_file_atomic(session.save_dir / quicksave_filename, wcs_bytes);
        return JNI_TRUE;
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_WARN, "WolfRuntime", "QuickSave failed: %s", e.what());
        return JNI_FALSE;
    } catch (...) {
        __android_log_print(ANDROID_LOG_WARN, "WolfRuntime", "QuickSave failed: unknown error");
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tyranor_runtime_wolf_QuickSaveBridge_nativeQuickLoad(JNIEnv*, jclass, jlong handle) {
    if (!handle) return JNI_FALSE;
    try {
        auto& session = *reinterpret_cast<Session*>(handle);
        if (session.save_dir.empty()) return JNI_FALSE;
        const World* source_world = session.scene ? &session.scene->world
                                  : session.opening ? &*session.opening
                                  : nullptr;
        if (!source_world) return JNI_FALSE;
        const auto wcs_bytes = read_bounded_file(session.save_dir / quicksave_filename, 16, wcs_max_bytes);
        const auto payload = parse_wcs_payload(wcs_bytes);

        World restored = *source_world;
        if (!restored.import_native_save_snapshot(payload.snapshot)) return JNI_FALSE;
        if (payload.has_db && !apply_quicksave_db(restored, payload.db_tables)) return JNI_FALSE;
        restored.save_dir = session.save_dir;

        session.scene = std::make_unique<AndroidScene>(std::move(restored));
        session.opening.reset();
        session.menu.reset();
        if (!session.branch) session.branch.emplace();
        session.branch->messages.clear();
        session.intro = 0;
        session.pending_text_ready = false;
        session.pending_text.clear();
#ifdef WOLF_DEBUG
        session.checkpoint.reset();
#endif
        return JNI_TRUE;
    } catch (const std::exception& e) {
        __android_log_print(ANDROID_LOG_WARN, "WolfRuntime", "QuickLoad failed: %s", e.what());
        return JNI_FALSE;
    } catch (...) {
        __android_log_print(ANDROID_LOG_WARN, "WolfRuntime", "QuickLoad failed: unknown error");
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tyranor_runtime_wolf_QuickSaveBridge_nativeHasQuickSave(JNIEnv*, jclass, jlong handle) {
    if (!handle) return JNI_FALSE;
    try {
        const auto& session = *reinterpret_cast<Session*>(handle);
        if (session.save_dir.empty()) return JNI_FALSE;
        const auto path = session.save_dir / quicksave_filename;
        std::error_code ec;
        if (!fs::exists(path, ec) || ec) return JNI_FALSE;
        if (fs::is_symlink(path, ec) || ec) return JNI_FALSE;
        if (!fs::is_regular_file(path, ec) || ec) return JNI_FALSE;
        const auto sz = fs::file_size(path, ec);
        if (ec || sz < 16 || sz > wcs_max_bytes) return JNI_FALSE;
        std::ifstream in(path, std::ios::binary);
        return in.good() ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}
