#pragma once
#include "wolf.hpp"

namespace wolf {
enum class Facing : int { down = 2, left = 4, right = 6, up = 8 };

struct Point {
    int x, y;
    bool operator==(const Point&) const = default;
};

struct World {
    fs::path data;
    Destination place;
    TileSet set;
    std::string hero;
    Point player;
    Facing facing = Facing::down;
    std::string speaker;
    std::string message;
    std::vector<Choice> options;
    size_t selection = 0;
    uint32_t unsupported = 0;

    World(fs::path root, Destination destination);
    const Event* event_at(Point p) const;
    bool can_move(Point from, Facing dir) const;
    bool step(Facing dir);
    void arrive(Point from);
    void interact();
    void dismiss();
    bool talking() const { return !frames.empty(); }
private:
    struct Frame {
        std::vector<Command> program;
        size_t pc;
        int indent;
    };
    std::vector<Frame> frames;
    void resume();
    void trigger(const Event& event);
};
} // namespace wolf
