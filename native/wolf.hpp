#pragma once

#include <array>
#include <cstdint>
#include <filesystem>
#include <optional>
#include <string>
#include <vector>

namespace wolf {
namespace fs = std::filesystem;
using std::uint32_t;
using std::uint8_t;
using Args = std::vector<std::int32_t>;

struct Step {
    uint8_t code;
    Args args;
};
struct Route {
    std::array<uint8_t, 6> settings;
    std::vector<Step> steps;
};
struct Command {
    uint32_t opcode;
    uint8_t indent;
    Args args;
    std::vector<std::string> texts;
    std::optional<Route> route;
};
struct Page {
    std::string graphic;
    uint8_t trigger;
    Route route;
    std::vector<Command> commands;
};
struct Event {
    uint32_t id;
    std::string name;
    uint32_t x, y;
    std::vector<Page> pages;
};
struct Map {
    uint32_t width, height, event_count, layers;
    std::vector<uint32_t> tiles; // layer-major, then row-major
    std::vector<Event> events;
};

std::string utf8(const fs::path& path);
Map read_map(const fs::path& path, bool full = true);
std::vector<std::string> map_paths(const fs::path& path);

struct Choice {
    std::string label;
    std::vector<Command> commands;
};
struct Title {
    fs::path image;
    std::vector<Choice> choices;
};
struct Destination {
    std::string name;
    uint32_t x, y;
    Map map;
};
struct Branch {
    std::optional<Destination> target;
    std::vector<std::string> messages;
    std::optional<Args> common_call;
    bool quit = false;
};

Title read_title(const fs::path& data);
Branch preview_branch(const fs::path& data, const Choice& choice);
} // namespace wolf
