#include "map_scene.hpp"
#include <jni.h>
#include <android/bitmap.h>
#include <android/imagedecoder.h>
#include <nlohmann/json.hpp>
#include <algorithm>
#include <fstream>
#include <memory>
#include <unordered_map>

namespace {
using namespace wolf;
using json = nlohmann::json;
constexpr int width = 320, height = 240;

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
    fs::path data;
    Title title;
    Image cover;
    size_t selected = 0, intro = 0;
    std::optional<Branch> branch;
    std::unique_ptr<AndroidScene> scene;
    bool quest_preview;

    Session(fs::path path, bool quest) : data(std::move(path)), title(read_title(data)),
        cover(title.image), quest_preview(quest) {}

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
            for (int y = 0; y < height; ++y)
                for (int x = 0; x < width; ++x)
                    screen.pixels[y*screen.stride+x] = cover.pixels[(y*cover.h/height)*cover.w+x*cover.w/width];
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
Java_com_tyranor_runtime_wolf_GameView_open(JNIEnv* env, jobject, jbyteArray folder, jboolean quest) {
    try {
        std::string path(env->GetArrayLength(folder), '\0');
        env->GetByteArrayRegion(folder, 0, jsize(path.size()), reinterpret_cast<jbyte*>(path.data()));
        return reinterpret_cast<jlong>(new Session(fs::path(path) / "Data", quest));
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
