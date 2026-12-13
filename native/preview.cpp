#define SDL_MAIN_HANDLED
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>
#include <SDL3_ttf/SDL_ttf.h>
#include "wolf.hpp"

#include <algorithm>
#include <cmath>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <utility>

namespace {
namespace fs = std::filesystem;
using namespace wolf;

constexpr SDL_Color ink{238, 243, 248, 255}, muted{165, 183, 203, 255};
constexpr SDL_Color bg{14, 23, 33, 255}, panel{25, 39, 54, 255};
constexpr SDL_Color mint{110, 227, 190, 255}, gold{255, 193, 100, 255};
constexpr SDL_FRect viewport{28, 78, 640, 480};

void check(bool ok) {
    if (!ok) throw std::runtime_error(SDL_GetError());
}

template<auto release, class T>
auto own(T* p) {
    check(p != nullptr);
    return std::unique_ptr<T, decltype(release)>(p, release);
}

auto font(float size) {
    const char* file = SDL_getenv("WOLF_FONT");
    if (!file) file = "C:/Windows/Fonts/msyh.ttc";
    return own<TTF_CloseFont>(TTF_OpenFont(file, size));
}

auto load_title(SDL_Renderer* renderer, const fs::path& path) {
    auto image = own<SDL_DestroySurface>(SDL_LoadPNG(utf8(path).c_str()));
    if (image->w > 640 || image->h > 480) throw std::runtime_error("Title exceeds viewport");
    auto texture = own<SDL_DestroyTexture>(SDL_CreateTextureFromSurface(renderer, image.get()));
    check(SDL_SetTextureScaleMode(texture.get(), SDL_SCALEMODE_NEAREST));
    return texture;
}

class Preview {
    SDL_Renderer* renderer;
    fs::path data;
    Title title;
    decltype(font(16)) normal = font(17), small = font(15), heading = font(23);
    std::unique_ptr<SDL_Texture, decltype(&SDL_DestroyTexture)> image;
    std::optional<Branch> branch;
    size_t selected = 0, position = 0;
    std::string hover;

    void color(SDL_Color c) {
        check(SDL_SetRenderDrawColor(renderer, c.r, c.g, c.b, c.a));
    }
    void fill(SDL_FRect rect, SDL_Color c) {
        color(c);
        check(SDL_RenderFillRect(renderer, &rect));
    }
    void text(float x, float y, const std::string& s, SDL_Color c,
              TTF_Font* face, int wrap = 0) {
        if (s.empty()) return;
        auto surface = own<SDL_DestroySurface>(
            TTF_RenderText_Blended_Wrapped(face, s.data(), s.size(), c, wrap));
        auto texture = own<SDL_DestroyTexture>(SDL_CreateTextureFromSurface(renderer, surface.get()));
        SDL_FRect dest{x, y, float(surface->w), float(surface->h)};
        check(SDL_RenderTexture(renderer, texture.get(), nullptr, &dest));
    }
    static SDL_FRect menu_button(size_t i) {
        return {718, 190 + float(i) * 57, 278, 47};
    }
    static constexpr SDL_FRect next_button{718, 486, 278, 48};

    void button(SDL_FRect r, const std::string& label, bool active) {
        fill(r, active ? mint : bg);
        text(r.x + 17, r.y + 11, label, active ? bg : ink, normal.get());
        if (active) text(r.x + r.w - 36, r.y + 10, "→", bg, normal.get());
    }
    void dot(float cx, float cy, float radius, SDL_Color c) {
        color(c);
        for (float y = -radius; y <= radius; y += 1) {
            const auto dx = std::sqrt(std::max(0.f, radius * radius - y * y));
            check(SDL_RenderLine(renderer, cx - dx, cy + y, cx + dx, cy + y));
        }
    }
    static float cell(const Map& m) {
        return std::min(viewport.w / float(m.width), viewport.h / float(m.height));
    }
    void draw_map(const Destination& t) {
        const auto& m = t.map;
        const auto step = cell(m);
        constexpr SDL_Color palette[] = {
            {37,61,74,255}, {57,88,94,255}, {51,78,82,255}, {61,82,105,255},
            {44,71,78,255}, {84,95,98,255}, {38,57,70,255}
        };
        const uint32_t count = m.width * m.height;
        for (uint32_t i = 0; i < count; ++i) {
            uint32_t hash = 0;
            for (uint32_t l = 0; l < m.layers; ++l)
                hash = hash * 31 + m.tiles[i + count * l];
            fill({viewport.x + float(i % m.width) * step, viewport.y + float(i / m.width) * step,
                  step, step}, palette[hash % std::size(palette)]);
        }
        for (const auto& e : m.events) {
            if (e.x >= m.width || e.y >= m.height) continue;
            const auto x = viewport.x + (float(e.x) + .5f) * step;
            const auto y = viewport.y + (float(e.y) + .5f) * step;
            dot(x, y, std::floor(step * .45f), bg);
            dot(x, y, std::floor(step * .32f), gold);
        }
        fill({viewport.x + float(t.x) * step, viewport.y + float(t.y) * step, step, step}, mint);
        text(718, 398, t.name + "    /    " + std::to_string(m.width) + " × " +
             std::to_string(m.height), muted, small.get());
        text(718, 430, "■ 落点  " + std::to_string(t.x) + ", " + std::to_string(t.y), mint, small.get());
        text(868, 430, "● 事件  " + std::to_string(m.events.size()), gold, small.get());
    }

public:
    Preview(SDL_Renderer* r, fs::path root)
        : renderer(r), data(std::move(root)), title(read_title(data)),
          image(load_title(renderer, title.image)) {
        if (title.choices.size() > 6) throw std::runtime_error("Too many choices for preview");
    }

    void draw() {
        color(bg);
        check(SDL_RenderClear(renderer));
        text(28, 21, "WOLF", mint, heading.get());
        text(126, 27, "标题事件预览    /    TitleMap.mps", ink, normal.get());
        text(820, 29, "C++   /   SDL3    ·    只读", muted, small.get());
        fill(viewport, {8, 14, 20, 255});
        fill({692, 78, 330, 480}, panel);
        if (branch && branch->target) {
            draw_map(*branch->target);
        } else {
            const float scale = std::floor(std::min(viewport.w / float(image->w),
                                                     viewport.h / float(image->h)));
            const float w = float(image->w) * scale, h = float(image->h) * scale;
            SDL_FRect dest{viewport.x + (viewport.w-w)/2, viewport.y + (viewport.h-h)/2, w, h};
            check(SDL_RenderTexture(renderer, image.get(), nullptr, &dest));
        }
        if (!branch) {
            text(718, 104, "选择分支", ink, heading.get());
            text(718, 145, "指令 102    /    显示选项", muted, small.get());
            for (size_t i = 0; i < title.choices.size(); ++i)
                button(menu_button(i), title.choices[i].label, i == selected);
        } else {
            text(718, 104, title.choices[selected].label, mint, heading.get());
            if (position < branch->messages.size()) {
                text(718, 152, "对白    " + std::to_string(position+1) + " / " +
                     std::to_string(branch->messages.size()), muted, small.get());
                text(718, 193, branch->messages[position], ink, normal.get(), 276);
            } else if (branch->common_call) {
                std::string args;
                for (auto arg : *branch->common_call) args += "  " + std::to_string(arg);
                text(718, 174, "公共事件调用\n" + args + "\n\n尚未执行公共事件，未读取存档。", ink,
                     normal.get(), 276);
            } else {
                text(718, 174, "此分支没有可预览的对白。", muted, normal.get());
            }
            button(next_button, position + 1 < branch->messages.size() ? "下一句" : "返回标题", true);
        }
        text(28, 582, branch ? "Enter / Z   继续       Esc / X   返回标题"
                             : "↑ ↓   选择       Enter / Z   确认       鼠标点击选项", muted, small.get());
        if (branch && branch->target)
            text(425, 582, hover.empty() ? "图块编号示意   ·   悬停查看事件" : hover, gold, small.get());
    }

    void back() {
        branch.reset();
        position = 0;
        hover.clear();
    }
    bool advance() {
        if (!branch) {
            branch = preview_branch(data, title.choices.at(selected));
            return !branch->quit;
        }
        if (++position >= branch->messages.size()) back();
        return true;
    }
    bool key(SDL_Keycode k) {
        if (k == SDLK_ESCAPE || k == SDLK_X) back();
        if (k == SDLK_RETURN || k == SDLK_Z || k == SDLK_SPACE) return advance();
        if (!branch && (k == SDLK_DOWN || k == SDLK_UP)) {
            const auto n = title.choices.size();
            selected = (selected + (k == SDLK_DOWN ? 1 : n - 1)) % n;
        }
        return true;
    }
    bool mouse(SDL_FPoint p, bool click) {
        if (!branch) {
            for (size_t i = 0; i < title.choices.size(); ++i) {
                const auto rect = menu_button(i);
                if (SDL_PointInRectFloat(&p, &rect)) {
                    selected = i;
                    return !click || advance();
                }
            }
        } else if (click && SDL_PointInRectFloat(&p, &next_button)) {
            return advance();
        } else if (branch->target) {
            hover.clear();
            const auto& m = branch->target->map;
            const auto step = cell(m);
            for (const auto& e : m.events) {
                SDL_FRect r{viewport.x + float(e.x)*step, viewport.y + float(e.y)*step, step, step};
                if (SDL_PointInRectFloat(&p, &r)) hover = "#" + std::to_string(e.id) + "   " + e.name;
            }
        }
        return true;
    }

    bool move(SDL_FPoint p) {
        auto old_selection = selected;
        auto old_hover = hover;
        mouse(p, false);
        return old_selection != selected || old_hover != hover;
    }

    void smoke_test() {
        auto require = [](bool ok) {
            if (!ok) throw std::runtime_error("Official title preview test failed");
        };
        draw();
        require(mouse({760, 205}, true) && branch && branch->target && branch->messages.size() == 5);
        require(branch->target->x == 15 && branch->target->y == 21);
        require(move({180, 326}) && !hover.empty());
        require(move({0, 0}) && hover.empty());
        for (int i = 0; i < 5; ++i) {
            draw();
            require(key(SDLK_RETURN));
        }
        require(!branch && key(SDLK_DOWN) && key(SDLK_Z) && branch && branch->common_call);
        draw();
        require(key(SDLK_ESCAPE) && key(SDLK_DOWN) && !key(SDLK_SPACE));
    }
};

void run(const fs::path& game, bool test) {
    auto window = own<SDL_DestroyWindow>(SDL_CreateWindow("WOLF  /  标题事件预览", 1050, 628,
                                                        test ? SDL_WINDOW_HIDDEN : 0));
    auto renderer = own<SDL_DestroyRenderer>(SDL_CreateRenderer(window.get(), test ? "software" : nullptr));
    Preview preview(renderer.get(), game / "Data");
    if (test) {
        preview.smoke_test();
        std::cout << "SDL title / transfer / dialogue / common call / exit OK\n";
        return;
    }
    bool running = true;
    bool redraw = true;
    while (running) {
        if (redraw) {
            preview.draw();
            check(SDL_RenderPresent(renderer.get()));
            redraw = false;
        }
        SDL_Event event;
        check(SDL_WaitEvent(&event));
        do {
            if (event.type == SDL_EVENT_QUIT) running = false;
            else if (event.type == SDL_EVENT_KEY_DOWN && !event.key.repeat) {
                running = preview.key(event.key.key);
                redraw = true;
            } else if (event.type == SDL_EVENT_MOUSE_BUTTON_DOWN && event.button.button == SDL_BUTTON_LEFT) {
                running = preview.mouse({event.button.x, event.button.y}, true);
                redraw = true;
            } else if (event.type == SDL_EVENT_MOUSE_MOTION) {
                redraw |= preview.move({event.motion.x, event.motion.y});
            } else if (event.type == SDL_EVENT_WINDOW_EXPOSED) {
                redraw = true;
            }
        } while (running && SDL_PollEvent(&event));
    }
}
} // namespace

#ifdef _WIN32
int wmain(int argc, wchar_t** argv)
#else
int main(int argc, char** argv)
#endif
{
    int status = 0;
    SDL_SetMainReady();
    try {
        if (argc < 2 || argc > 3 || (argc == 3 && wolf::utf8(argv[2]) != "--smoke-test"))
            throw std::runtime_error("Usage: wolf-preview GAME [--smoke-test]");
        check(SDL_Init(SDL_INIT_VIDEO));
        check(TTF_Init());
        run(argv[1], argc == 3);
    } catch (const std::exception& ex) {
        std::cerr << ex.what() << '\n';
        status = 1;
    }
    if (TTF_WasInit()) TTF_Quit();
    SDL_Quit();
    return status;
}
