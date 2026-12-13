#pragma once

#include "world.hpp"
#include <SDL3/SDL.h>
#include <memory>
#include <unordered_map>

namespace wolf {
class Scene {
    using Texture = std::unique_ptr<SDL_Texture, decltype(&SDL_DestroyTexture)>;
    SDL_Renderer* renderer;
    Texture canvas{nullptr, SDL_DestroyTexture};
    std::unordered_map<std::string, Texture> textures;
    SDL_Texture* texture(const std::string& name);
    void chip(uint32_t tile, int x, int y, uint64_t time);
    void actor(const std::string& file, int direction, int pattern, int x, int y, uint8_t opacity,
               const Event* event = nullptr);
    SDL_FRect projection() const;
    Point camera{};
    Point previous{};
    uint64_t started = 0;
    int stride = 0;
    bool moving = false;
public:
    World world;
    bool overview = false;
    Scene(SDL_Renderer* r, fs::path data, Destination start);
    static constexpr uint64_t duration = 160;
    bool walking() const { return moving; }
    void step(Facing dir, uint64_t now);
    void update(uint64_t now);
    void draw(SDL_FRect viewport, uint64_t now);
    Point screen_cell(float x, float y) const;
};
} // namespace wolf
