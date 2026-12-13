#pragma once
#include "wolf.hpp"
#include <map>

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
    GameData db;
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
    const Page* active_page(const Event& e) const;
    std::string inventory() const;
    bool can_move(Point from, Facing dir) const;
    bool can_stand(Point p) const;
    bool step(Facing dir);
    void arrive(Point from);
    void interact();
    void dismiss();
    bool talking() const { return !frames.empty(); }
private:
    struct Call {
        std::array<int, 100> values{};
        int result = -1, destination = -1;
    };
    struct Frame {
        std::vector<Command> program;
        size_t pc;
        int indent;
        std::optional<Call> call{};
    };
    std::map<std::pair<std::string, uint32_t>, std::array<int, 10>> locals;
    std::map<int, int> globals;
    std::map<int, std::string> strings;
    uint32_t event_id = 0;
    std::vector<Frame> frames;
    int* variable(int address);
    int value(int raw);
    bool execute(const Command& cmd);
    bool condition(const Command& cmd);
    bool calculate(const Command& cmd);
    bool database(const Command& cmd);
    bool call_common(const Command& cmd);
    std::string expand(std::string text);
    void finish_frame();
    void resume();
    void trigger(const Event& event);
};
} // namespace wolf
