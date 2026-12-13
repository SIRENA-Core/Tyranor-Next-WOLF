#include "map_scene.hpp"
#include <jni.h>
#include <android/bitmap.h>
#include <android/imagedecoder.h>
#include <nlohmann/json.hpp>
#include <algorithm>
#include <array>
#include <fstream>
#include <memory>
#include <sstream>
#include <string_view>
#include <unordered_map>

namespace {
using namespace wolf;
using json = nlohmann::json;
constexpr int width = 320, height = 240;

JavaVM* java_vm = nullptr;
jclass text_codec = nullptr;
jmethodID decode_method = nullptr;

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

bool looks_like_resource_name(std::span<const uint8_t> bytes) {
    static constexpr std::array<std::string_view, 8> suffixes = {
        ".png", ".jpg", ".jpeg", ".bmp", ".mps", ".ogg", ".wav", ".mp3"};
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
    }
    set_text_decoder([](std::span<const uint8_t> bytes) {
        return decode_with_java(bytes, looks_like_resource_name(bytes) ? "Shift_JIS" : "GBK");
    });
    set_archive_name_decoder([](std::span<const uint8_t> bytes) {
        return decode_with_java(bytes, "Shift_JIS");
    });
}

fs::path prepare_data(const fs::path& root, const fs::path& cache) {
    const auto loose = root / "Data";
    if (fs::is_regular_file(loose / "BasicData/Game.dat") && fs::is_directory(loose / "MapData"))
        return loose;
    const auto archive_path = root / "Data.wolf";
    if (!fs::is_regular_file(archive_path))
        throw std::runtime_error("未找到 Data 或 Data.wolf");
    std::string key = utf8(root);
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
        fs::is_directory(data / "MapData"))
        return data;
    if (fs::exists(cache_root)) fs::remove_all(cache_root);
    fs::create_directories(cache_root);
    WolfArchive::open(archive_path).extract_to(data);
    std::ofstream complete(marker, std::ios::binary);
    complete << "wolf-runtime-cache-v1\n";
    if (!complete) throw std::runtime_error("无法写入 WOLF 缓存标记");
    return data;
}

struct Image {
    int w, h;
    std::vector<uint32_t> pixels;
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
        if (w <= 0 || h <= 0 || w > 4096 || h > 8192 || int64_t(w)*h > 8*1024*1024 ||
            AImageDecoder_setAndroidBitmapFormat(raw, ANDROID_BITMAP_FORMAT_RGBA_8888))
            throw std::runtime_error("Unsupported image dimensions");
        pixels.resize(w * h);
        if (AImageDecoder_decodeImage(raw, pixels.data(), w * 4, pixels.size() * 4))
            throw std::runtime_error("Image decode failed");
    }
};

struct Buffer {
    JNIEnv* env;
    jobject bitmap;
    uint32_t* pixels;
    int stride;
    Buffer(JNIEnv* e, jobject b) : env(e), bitmap(b) {
        AndroidBitmapInfo info{};
        void* dst = nullptr;
        if (AndroidBitmap_getInfo(e, b, &info) || info.width != width || info.height != height ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || AndroidBitmap_lockPixels(e, b, &dst))
            throw std::runtime_error("Cannot draw into bitmap");
        pixels = static_cast<uint32_t*>(dst);
        stride = int(info.stride / 4);
        for (int y = 0; y < height; ++y) std::fill_n(pixels + stride*y, width, 0xff140e08u);
    }
    ~Buffer() { AndroidBitmap_unlockPixels(env, bitmap); }
};

class AndroidScene final : public MapScene {
    std::unordered_map<std::string, Image> textures;
    size_t bytes = 0;
    Buffer* frame = nullptr;

    const Image& texture(const std::string& file) {
        auto it = textures.find(file);
        if (it != textures.end()) return it->second;
        Image image(asset(world.data, file, ".png"));
        bytes += image.pixels.size() * 4;
        if (bytes > 96 * 1024 * 1024) throw std::runtime_error("Texture cache limit reached");
        return textures.emplace(file, std::move(image)).first->second;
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
        // AImageDecoder gives premultiplied RGBA. The map target is always opaque.
        for (int j = std::max(0,-y); j < std::min(h,height-y); ++j) {
            auto* row = frame->pixels + (y+j)*frame->stride;
            const auto* src = sheet.pixels.data() + (v+j)*sheet.w + u;
            for (int i = std::max(0,-x); i < std::min(w,width-x); ++i) {
                uint32_t p = src[i];
                if (!(p >> 24)) continue;
                auto& dest = row[x+i];
                if ((p >> 24) == 255 && opacity == 255 && !flash) { dest = p; continue; }
                const auto remain = 255 - int(p >> 24)*opacity/255;
                uint32_t rgb = 0xff000000;
                for (int c = 0; c < 3; ++c) {
                    auto s = int((p >> (c*8)) & 255) * opacity;
                    auto d = int((dest >> (c*8)) & 255) * remain;
                    if (flash) s += int(s * flash * world.effects.tint[c] / 100);
                    rgb |= uint32_t(std::min(255, (s+d)/255)) << (c*8);
                }
                dest = rgb;
            }
        }
    }
public:
    using MapScene::MapScene;
    void draw(Buffer& target, uint64_t now) {
        frame = &target;
        draw_map(width, height, now);
        frame = nullptr;
    }
};

struct Session {
    struct TitleLayer {
        TitlePicture spec;
        Image image;
    };

    fs::path data;
    Title title;
    Image cover;
    std::vector<TitleLayer> title_layers;
    size_t selected = 0, intro = 0;
    std::optional<Branch> branch;
    std::unique_ptr<AndroidScene> scene;
    bool quest_preview;

    Session(fs::path path, fs::path cache, bool quest) : data(prepare_data(path, cache)), title(read_title(data)),
        cover(title.image), quest_preview(quest) {
        for (const auto& picture : title.initial_pictures)
            title_layers.push_back({picture, Image(asset(data, picture.file, ".png"))});
    }

    void draw_title(Buffer& screen) {
        for (int y = 0; y < height; ++y)
            std::fill_n(screen.pixels + y * screen.stride, width, 0xff000000u);
        if (title_layers.empty()) {
            for (int y = 0; y < height; ++y)
                for (int x = 0; x < width; ++x)
                    screen.pixels[y*screen.stride+x] =
                        cover.pixels[(y*cover.h/height)*cover.w+x*cover.w/width];
            return;
        }
        for (const auto& layer : title_layers) {
            const auto& spec = layer.spec;
            const auto columns = std::max(1, spec.columns);
            const auto rows = std::max(1, spec.rows);
            const auto source_w = layer.image.w / columns;
            const auto source_h = layer.image.h / rows;
            const auto pattern = std::max(0, spec.pattern - 1);
            const auto source_x = (pattern % columns) * source_w;
            const auto source_y = (pattern / columns % rows) * source_h;
            const auto dst_w = std::max(1, source_w * std::max(1, spec.scale) / 100 / 2);
            const auto dst_h = std::max(1, source_h * std::max(1, spec.scale) / 100 / 2);
            const auto center_x = width / 2 + spec.x / 2;
            const auto center_y = height / 2 + spec.y / 2;
            const auto left = spec.position == 20 ? center_x - dst_w / 2 : spec.x / 2;
            const auto top = spec.position == 20 ? center_y - dst_h / 2 : spec.y / 2;
            for (int y = 0; y < dst_h; ++y) {
                const auto dy = top + y;
                if (dy < 0 || dy >= height) continue;
                auto* dst = screen.pixels + dy * screen.stride;
                const auto sy = source_y + y * source_h / dst_h;
                for (int x = 0; x < dst_w; ++x) {
                    const auto dx = left + x;
                    if (dx < 0 || dx >= width) continue;
                    const auto sx = source_x + x * source_w / dst_w;
                    const auto pixel = layer.image.pixels[sy * layer.image.w + sx];
                    const auto alpha = int(pixel >> 24) * std::clamp(spec.opacity, 0, 255) / 255;
                    if (!alpha) continue;
                    const auto remain = 255 - alpha;
                    uint32_t output = 0xff000000u;
                    for (int channel = 0; channel < 3; ++channel) {
                        const auto source = int((pixel >> (channel * 8)) & 255) * alpha;
                        const auto background = int((dst[dx] >> (channel * 8)) & 255) * remain;
                        output |= uint32_t(std::min(255, (source + background) / 255)) << (channel * 8);
                    }
                    dst[dx] = output;
                }
            }
        }
    }

    json frame(Buffer& screen, uint64_t now, int key) {
        json out;
        // Direction codes are WOLF's cardinal values. 5 confirms, 0 cancels,
        // -1 just advances time, and 100+i selects a visible menu entry.
        auto choose = [&](size_t& cursor, size_t count) {
            if (!count) return;
            if (key == 8 || key == 2) cursor = (cursor + (key == 8 ? count-1 : 1)) % count;
            if (key >= 100 && size_t(key-100) < count) { cursor = size_t(key-100); key = 5; }
        };
        if (scene) scene->update(now);
        if (key == 0) {
            if (scene && scene->world.talking()) scene->world.dismiss();
            else if (branch) { scene.reset(); branch.reset(); intro = 0; }
            else return {{"quit",true}};
        } else if (!branch) {
            choose(selected, title.choices.size());
            if (key == 5) {
                branch = preview_branch(data, title.choices.at(selected));
                if (branch->quit) return {{"quit",true}};
                if (branch->target) {
                    scene = std::make_unique<AndroidScene>(data, std::move(*branch->target));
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
            else if (key == 2 || key == 4 || key == 6 || key == 8) scene->step(Facing(key), now);
        }
        auto options = [&](const std::vector<Choice>& items, size_t cursor) {
            for (const auto& c : items) out["options"].push_back(c.label);
            out["selection"] = cursor;
        };
        if (scene) {
            auto& w = scene->world;
            scene->draw(screen, now);
            out["map"] = w.place.name;
            out["x"] = w.player.x;
            out["y"] = w.player.y;
            out["item"] = w.inventory();
            out["gold"] = w.money();
            out["party"] = 1 + w.followers.size();
            out["active"] = scene->walking() || w.waiting() || w.effects.animated();
            out["walking"] = scene->walking();
            out["talking"] = w.talking();
            out["speaker"] = w.speaker;
            out["message"] = w.message;
            out["unsupported"] = w.unsupported;
            options(w.options, w.selection);
            auto& fx = w.effects;
            auto shift = fx.offset();
            out["transform"] = {fx.scale(), fx.center.x, fx.center.y, shift.x, shift.y};
            for (const auto& [id, p] : w.pictures)
                out["pictures"].push_back({p.text, p.position.x, p.position.y});
            for (const auto& se : w.sounds) {
                try {
                    auto file = asset(data, se.file, ".ogg");
                    if (fs::file_size(file) <= 4 * 1024 * 1024)
                        out["sounds"].push_back({utf8(file),se.volume,se.pitch,se.pan});
                } catch (const std::runtime_error&) { /* absent optional sound */ }
            }
            w.sounds.clear();
        } else {
            draw_title(screen);
            if (!branch) options(title.choices, selected);
            else out["message"] = "暂不支持读档";
        }
        if (branch && intro < branch->messages.size()) out["message"] = branch->messages[intro];
        return out;
    }
};

void fail(JNIEnv* env, const std::exception& e) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), e.what());
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_tyranor_runtime_wolf_GameView_open(JNIEnv* env, jobject, jbyteArray folder,
                                            jbyteArray cache_folder, jboolean quest) {
    try {
        install_codecs(env);
        std::string path(env->GetArrayLength(folder), '\0');
        env->GetByteArrayRegion(folder, 0, jsize(path.size()), reinterpret_cast<jbyte*>(path.data()));
        std::string cache(env->GetArrayLength(cache_folder), '\0');
        env->GetByteArrayRegion(cache_folder, 0, jsize(cache.size()),
                                reinterpret_cast<jbyte*>(cache.data()));
        return reinterpret_cast<jlong>(new Session(fs::path(path), fs::path(cache), quest));
    } catch (const std::exception& e) { fail(env, e); return 0; }
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_tyranor_runtime_wolf_GameView_render(JNIEnv* env, jobject, jlong handle, jobject bitmap,
                                             jlong now, jint key) {
    try {
        auto& session = *reinterpret_cast<Session*>(handle);
        Buffer screen(env, bitmap);
        auto encoded = session.frame(screen, now, key).dump();
        auto bytes = env->NewByteArray(jsize(encoded.size()));
        if (bytes) env->SetByteArrayRegion(bytes, 0, jsize(encoded.size()),
                                            reinterpret_cast<const jbyte*>(encoded.data()));
        return bytes;
    } catch (const std::exception& e) { fail(env, e); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_com_tyranor_runtime_wolf_GameView_close(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Session*>(handle);
}
