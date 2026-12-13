#include "scene.hpp"
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace wolf {
namespace {
constexpr int size = 16;
void check(bool ok) {
    if (!ok) throw std::runtime_error(SDL_GetError());
}
void blit(SDL_Renderer* renderer, SDL_Texture* image, int u, int v, int x, int y, int w, int h) {
    if (u < 0 || v < 0 || u + w > image->w || v + h > image->h)
        throw std::runtime_error("Sprite outside image");
    SDL_FRect src{float(u), float(v), float(w), float(h)};
    SDL_FRect dst{float(x), float(y), float(w), float(h)};
    check(SDL_RenderTexture(renderer, image, &src, &dst));
}
} // namespace

Scene::Scene(SDL_Renderer* r, fs::path data, Destination start)
    : renderer(r), world(std::move(data), std::move(start)) {}

SDL_Texture* Scene::texture(const std::string& name) {
    auto found = textures.find(name);
    if (found != textures.end()) return found->second.get();
    auto file = asset(world.data, name, ".png");
    std::unique_ptr<SDL_Surface, decltype(&SDL_DestroySurface)> pixels(
        SDL_LoadPNG(utf8(file).c_str()), SDL_DestroySurface);
    check(pixels != nullptr);
    Texture t(SDL_CreateTextureFromSurface(renderer, pixels.get()), SDL_DestroyTexture);
    check(t != nullptr);
    check(SDL_SetTextureScaleMode(t.get(), SDL_SCALEMODE_NEAREST));
    return textures.emplace(name, std::move(t)).first->second.get();
}

void Scene::chip(uint32_t tile, int x, int y, uint64_t time) {
    if (tile < 100000) {
        auto* sheet = texture(world.set.base);
        blit(renderer, sheet, int(tile % 8) * size, int(tile / 8) * size, x, y, size, size);
        return;
    }
    auto index = tile / 100000 - 1;
    if (!index) return;
    auto* sheet = texture(world.set.automatic.at(index));
    if (sheet->w % size || sheet->h != 5 * size) throw std::runtime_error("Unsupported autotile");
    int frame = int((time / 240) % (sheet->w / size));
    constexpr int divisors[] = {1000, 100, 10, 1};
    for (int i = 0; i < 4; ++i) {
        int ox = i % 2 * 8, oy = i / 2 * 8;
        int mode = int(tile / divisors[i] % 10);
        blit(renderer, sheet, frame * size + ox, mode * size + oy, x + ox, y + oy, 8, 8);
    }
}

void Scene::actor(const std::string& file, int direction, int pattern, int x, int y, uint8_t opacity,
                  const Event* event) {
    auto* sheet = texture(file);
    if (sheet->w % 6 || sheet->h % 4) throw std::runtime_error("Expected a 6 by 4 character sheet");
    int w = sheet->w / 6, h = sheet->h / 4;
    // Numpad directions. Cardinal and diagonal poses occupy separate sets of three columns.
    constexpr int rows[] = {0, 0, 0, 1, 1, 0, 2, 2, 3, 3};
    if (direction < 1 || direction > 9) direction = 2;
    int col = (direction % 2) * 3 + std::clamp(pattern, 0, 2);
    const auto& fx = world.effects;
    auto shift = event ? fx.offset(event->id) : Point{};
    const auto paint = [&] {
        blit(renderer, sheet, col * w, rows[direction] * h, x + (size - w) / 2 + shift.x,
             y + size - h + shift.y, w, h);
    };
    check(SDL_SetTextureAlphaMod(sheet, opacity));
    paint();
    const float strength = 1 - fx.flash.progress(fx.now);
    if (event && event->id == fx.flashing && strength > 0) {
        SDL_BlendMode mode;
        check(SDL_GetTextureBlendMode(sheet, &mode));
        check(SDL_SetTextureBlendMode(sheet, SDL_BLENDMODE_ADD));
        auto tint = [&](int channel) { return uint8_t(fx.tint[channel] * 255 / 100); };
        check(SDL_SetTextureColorMod(sheet, tint(0), tint(1), tint(2)));
        check(SDL_SetTextureAlphaMod(sheet, uint8_t(opacity * strength)));
        paint();
        check(SDL_SetTextureColorMod(sheet, 255, 255, 255));
        check(SDL_SetTextureAlphaMod(sheet, opacity));
        check(SDL_SetTextureBlendMode(sheet, mode));
    }
}

void Scene::step(Facing dir, uint64_t now) {
    if (moving) return;
    previous = world.player;
    moving = world.step(dir);
    if (moving) {
        started = now;
        stride = 2 - stride;
    }
}

void Scene::update(uint64_t now) {
    world.update(now);
    if (moving && now - started >= duration) {
        moving = false;
        world.arrive(previous);
    }
}

SDL_FRect Scene::projection() const {
    const auto& fx = world.effects;
    const float zoom = fx.scale();
    const auto shift = fx.offset();
    return {2.f * (shift.x + fx.center.x * (1 - zoom)),
            2.f * (shift.y + fx.center.y * (1 - zoom)), 640 * zoom, 480 * zoom};
}

Point Scene::screen_cell(float x, float y) const {
    const auto rect = projection();
    const SDL_FPoint point{x, y};
    if (!SDL_PointInRectFloat(&point, &rect)) return {-1, -1};
    float scale = rect.w / (overview ? 640.f : 320.f);
    return {int(std::floor(((x - rect.x) / scale + camera.x) / size)),
            int(std::floor(((y - rect.y) / scale + camera.y) / size))};
}

void Scene::draw(SDL_FRect viewport, uint64_t now) {
    const auto& m = world.place.map;
    int scale = overview ? 1 : 2;
    int view_w = int(viewport.w) / scale, view_h = int(viewport.h) / scale;
    int px = world.player.x * size, py = world.player.y * size;
    int pattern = 1;
    if (moving) {
        int phase = std::min(int(now - started), int(duration));
        px += (previous.x - world.player.x) * (size - phase * size / int(duration));
        py += (previous.y - world.player.y) * (size - phase * size / int(duration));
        if (phase >= 30 && phase < 130) pattern = stride;
    }
    auto origin = [](int center, int pixels, int extent) {
        if (pixels < extent) return (pixels - extent) / 2;
        return std::clamp(center + size/2 - extent/2, 0, pixels - extent);
    };
    camera = {origin(px, int(m.width)*size, view_w), origin(py, int(m.height)*size, view_h)};
    // Keep sprite copies at native resolution even when switching zoom levels.
    if (!canvas || canvas->w != view_w || canvas->h != view_h) {
        canvas.reset(SDL_CreateTexture(renderer, SDL_PIXELFORMAT_RGBA8888, SDL_TEXTUREACCESS_TARGET,
                                       view_w, view_h));
        check(canvas != nullptr);
        check(SDL_SetTextureScaleMode(canvas.get(), SDL_SCALEMODE_NEAREST));
    }
    check(SDL_SetRenderTarget(renderer, canvas.get()));
    check(SDL_SetRenderDrawColor(renderer, 8, 14, 20, 255));
    check(SDL_RenderClear(renderer));

    auto layers = [&](bool above) {
        for (int y = std::max(0, camera.y / size); y < int(m.height) && y*size < camera.y + view_h; ++y) {
            for (int x = std::max(0, camera.x / size); x < int(m.width) && x*size < camera.x + view_w; ++x) {
                bool front = false;
                for (uint32_t l = 0; l < m.layers; ++l) {
                    auto id = m.tile(x, y, l);
                    auto flags = world.set.properties(id);
                    front |= (flags & 0x10) || ((flags & 0x100) && y * size >= py);
                    if (above == front) chip(id, x*size - camera.x, y*size - camera.y, now);
                }
            }
        }
    };
    layers(false);
    bool player_drawn = false;
    auto draw_player = [&] {
        actor(world.hero, int(world.facing), pattern, px - camera.x, py - camera.y, 255);
        player_drawn = true;
    };
    for (uint32_t y = 0; y < m.height; ++y) {
        if (!player_drawn && int(y)*size > py) draw_player();
        for (const auto& event : m.events) {
            if (event.y != y || event.x >= m.width) continue;
            auto active = world.active_page(event);
            if (!active) continue;
            const auto& page = *active;
            int sx = int(event.x) * size - camera.x, sy = int(y) * size - camera.y;
            if (!page.graphic.empty())
                actor(page.graphic, page.direction, page.pattern, sx, sy, page.opacity, &event);
            else if (page.chip >= 0) chip(page.chip, sx, sy, now);
        }
    }
    if (!player_drawn) draw_player();
    layers(true);
    check(SDL_SetRenderTarget(renderer, nullptr));
    auto target = projection();
    target.x += viewport.x;
    target.y += viewport.y;
    SDL_Rect clip{int(viewport.x), int(viewport.y), int(viewport.w), int(viewport.h)};
    check(SDL_SetRenderClipRect(renderer, &clip));
    check(SDL_RenderTexture(renderer, canvas.get(), nullptr, &target));
    check(SDL_SetRenderClipRect(renderer, nullptr));
}
} // namespace wolf
