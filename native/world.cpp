#include "world.hpp"

#include <stdexcept>
#include <utility>

namespace wolf {
uint32_t TileSet::properties(uint32_t tile) const {
    if (tile < 100000) return flags.at(tile + 32);
    auto index = tile / 100000 - 1;
    if (index >= automatic.size()) throw std::runtime_error("Invalid automatic tile slot");
    return index ? flags.at(index) : 0x200; // transparent tile inherits the layer below
}

namespace {
Point adjacent(Point p, Facing direction) {
    switch (direction) {
    case Facing::up: --p.y; break;
    case Facing::down: ++p.y; break;
    case Facing::left: --p.x; break;
    case Facing::right: ++p.x; break;
    }
    return p;
}

uint32_t edge(Facing direction) {
    switch (direction) {
    case Facing::down: return 1;
    case Facing::left: return 2;
    case Facing::right: return 4;
    case Facing::up: return 8;
    }
    throw std::runtime_error("Invalid facing");
}

bool inside(const Map& m, Point p) {
    return p.x >= 0 && p.y >= 0 && uint32_t(p.x) < m.width && uint32_t(p.y) < m.height;
}

uint32_t blocked(const Map& m, const TileSet& set, Point p) {
    for (auto layer = m.layers; layer > 0; --layer) {
        auto bits = set.properties(m.tile(p.x, p.y, layer - 1));
        if (bits & 0x200) continue;
        // Whole-cell movement only. Require all four subcells on quarter tiles.
        if (bits & 0x20) return (bits & 15) == 15 ? 0 : 15;
        return bits & 15;
    }
    return 0;
}
} // namespace

World::World(fs::path root, Destination destination)
    : data(std::move(root)), place(std::move(destination)),
      set(read_tileset(data, place.map.tileset)), hero(first_actor(data)),
      player{int(place.x), int(place.y)} {}

const Event* World::event_at(Point p) const {
    for (const auto& e : place.map.events) {
        if (!e.pages.empty() && e.x == uint32_t(p.x) && e.y == uint32_t(p.y)) return &e;
    }
    return nullptr;
}

bool World::can_move(Point from, Facing dir) const {
    auto to = adjacent(from, dir);
    auto reverse = Facing(10 - int(dir));
    const auto& m = place.map;
    if (!inside(m, from) || !inside(m, to) ||
        (blocked(m, set, from) & edge(dir)) || (blocked(m, set, to) & edge(reverse))) return false;
    if (const auto* e = event_at(to)) {
        const auto& page = e->pages.front();
        if (page.chip >= 0 || !page.graphic.empty()) return false;
    }
    return true;
}

bool World::step(Facing dir) {
    if (talking()) return false;
    facing = dir;
    if (!can_move(player, dir)) return false;
    player = adjacent(player, dir);
    return true;
}

void World::dismiss() {
    frames.clear();
    speaker.clear();
    message.clear();
    options.clear();
    selection = 0;
    unsupported = 0;
}

void World::trigger(const Event& event) {
    dismiss();
    speaker = event.name;
    frames.push_back({event.pages.front().commands, 0, 0});
    resume();
}

void World::resume() {
    message.clear();
    if (unsupported) return dismiss();
    if (!options.empty()) {
        const int indent = frames.back().indent + 1;
        frames.push_back({std::move(options.at(selection).commands), 0, indent});
        options.clear();
        selection = 0;
    }
    while (!frames.empty()) {
        auto& frame = frames.back();
        if (frame.pc == frame.program.size() || !frame.program[frame.pc].opcode) {
            frames.pop_back();
            continue;
        }
        const auto& cmd = frame.program[frame.pc];
        if (cmd.indent != frame.indent) {
            unsupported = cmd.opcode;
            return;
        }
        if (cmd.opcode == 102) {
            options = read_choices(frame.program, frame.pc);
            return;
        }
        ++frame.pc;
        switch (cmd.opcode) {
        case 103: break;
        case 101:
            if (!cmd.texts.empty()) message = plain_text(cmd.texts.front());
            if (!message.empty()) return;
            break;
        case 130: {
            auto next = transfer(data, cmd.args);
            if (next.map.tileset != place.map.tileset) set = read_tileset(data, next.map.tileset);
            place = std::move(next);
            player = {int(place.x), int(place.y)};
            return dismiss();
        }
        default:
            unsupported = cmd.opcode;
            return;
        }
    }
    dismiss();
}

void World::arrive(Point from) {
    for (const auto& e : place.map.events) {
        if (e.pages.empty() || e.pages.front().trigger != 3) continue;
        const auto& page = e.pages.front();
        // Sample trigger extents are in half steps. Fire once on entering the area.
        auto covers = [&](Point p) {
            auto x = uint32_t(p.x), y = uint32_t(p.y);
            return (x > e.x ? x - e.x : e.x - x) <= page.range_x / 2u &&
                   (y > e.y ? y - e.y : e.y - y) <= page.range_y / 2u;
        };
        if (covers(player) && !covers(from)) return trigger(e);
    }
}

void World::interact() {
    if (talking()) return resume();
    auto target = adjacent(player, facing);
    auto e = event_at(target);
    if (!e && inside(place.map, target)) {
        const auto& m = place.map;
        for (uint32_t l = 0; l < m.layers; ++l) {
            if (set.properties(m.tile(target.x, target.y, l)) & 0x80) {
                e = event_at(adjacent(target, facing));
                break;
            }
        }
    }
    if (e && e->pages.front().trigger == 0) trigger(*e);
}
} // namespace wolf
