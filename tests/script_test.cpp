#include "world.hpp"
#include <iostream>
#include <source_location>
#include <stdexcept>
#include <utility>

namespace {
using namespace wolf;
void require(bool ok, std::source_location location = std::source_location::current()) {
    if (!ok) throw std::runtime_error("VM test failed at line " + std::to_string(location.line()));
}

void test(const fs::path& root) {
    // Use the sample only to initialize the map and database. All programs below
    // are synthetic, installed into one adjacent event in memory.
    auto data = root / "Data";
    World w(data, transfer(data, {-1, 1, 1, 1}));
    Event event{0, "test", 1, 2, {Page{}}};
    w.place.map.events = {event};
    auto run = [&](std::vector<Command> program) {
        w.dismiss();
        w.place.map.events.front().pages.front().commands = std::move(program);
        w.interact();
    };
    constexpr int count = 2000000;
    run({
        {121, 0, {count, 3, 0, 0}},
        {179, 0, {0}}, {999, 1}, {498, 0},
        {179, 0, {count}},
            {170, 1},
                {121, 2, {count, 1, 0, 256}},
                {111, 2, {1, count, 3, 0}},
                {401, 2, {1}}, {171, 3}, {499, 2},
                {999, 2},
            {498, 1},
        {498, 0},
        {180, 0, {count}}, {101, 0, {}, {"done"}}
    });
    require(w.waiting());
    w.update(99);
    w.interact();
    require(w.waiting() && w.message.empty());
    w.update(100); // 3 initial + 3 increments, six frames at 60 Hz
    require(w.message == "done" && !w.unsupported);

    // An early return unwinds only the current call, including a nested loop.
    w.db.common = {{0, "early", 0, 0, 0, {
        {179, 0, {2}}, {121, 1, {1600000, 7, 0, 0}}, {172, 1}, {498, 0}, {999, 0}
    }}};
    run({
        {210, 0, {500000, 0x1000000, count}},
        {111, 0, {1, count, 7, 2}}, {401, 0, {1}}, {101, 1, {}, {"returned"}}, {499, 0},
        {172, 0}, {999, 0}
    });
    require(w.message == "returned" && !w.unsupported);
    w.interact();
    require(!w.talking());
    w.db.common.front().program = {{171, 0}};
    run({{179, 0, {1}}, {210, 1, {500000, 0}}, {498, 0}});
    require(w.unsupported == 171); // cannot break the caller's loop
    run({{179, 0, {1}}, {103, 1}});
    require(w.unsupported == 179);
    run({{170, 0}, {498, 0}});
    require(w.unsupported == 170); // empty infinite loop must also consume budget
    run({{121, 0, {count, 1, 0, 0x3302}}});
    require(w.unsupported == 121);
    run({{122, 0, {3000000, 0}, {"x"}}, {179, 0, {30}},
         {122, 1, {3000000, 0}, {"\\s[0]\\s[0]"}}, {498, 0}});
    require(w.unsupported == 122);
    run({{180, 0, {5}}, {999, 0}});
    w.dismiss();
    w.update(90000);
    require(!w.talking() && !w.waiting() && !w.unsupported);
}
} // namespace

#ifdef _WIN32
int wmain(int argc, wchar_t** argv)
#else
int main(int argc, char** argv)
#endif
{
    if (argc != 2) return 2;
    try {
        test(argv[1]);
    } catch (const std::exception& ex) {
        std::cerr << ex.what() << '\n';
        return 1;
    }
    return 0;
}
