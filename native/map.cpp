#include "wolf.hpp"
#include <lz4.h>

#include <algorithm>
#include <bit>
#include <fstream>
#include <span>
#include <stdexcept>
#include <string_view>

namespace wolf {
namespace {
constexpr uint32_t max_bytes = 64 * 1024 * 1024;
constexpr uint8_t map_prefix[] = {0,0,0,0,0,0,0,0,0,0,'W','O','L','F','M',0,0x55,0,0,0,0x67,0,0,0,0x69};
constexpr uint8_t db_prefix[] = {0,'W',0,0,'O','L','U','F','M',0,0xc4};

uint32_t little(const uint8_t* b) {
    return b[0] | (uint32_t(b[1]) << 8) | (uint32_t(b[2]) << 16) | (uint32_t(b[3]) << 24);
}

std::vector<uint8_t> unpack(const fs::path& path, std::span<const uint8_t> prefix) {
    std::ifstream in(path, std::ios::binary);
    std::vector<uint8_t> header(prefix.size() + 8);
    if (!in.read(reinterpret_cast<char*>(header.data()), header.size()) ||
        !std::equal(prefix.begin(), prefix.end(), header.begin()))
        throw std::runtime_error("Invalid or unsupported header: " + utf8(path.filename()));
    const auto raw = little(header.data() + prefix.size());
    const auto packed = little(header.data() + prefix.size() + 4);
    if (raw < 4 || raw > max_bytes || !packed || packed > max_bytes)
        throw std::runtime_error("Block size outside limits");
    std::vector<char> compressed(packed);
    if (!in.read(compressed.data(), packed) || in.peek() != std::char_traits<char>::eof())
        throw std::runtime_error("Compressed size mismatch");
    std::vector<uint8_t> data(raw);
    if (LZ4_decompress_safe(compressed.data(), reinterpret_cast<char*>(data.data()),
                            int(packed), int(raw)) != int(raw))
        throw std::runtime_error("Invalid LZ4 block");
    return data;
}

bool valid_utf8(std::span<const uint8_t> bytes) {
    for (size_t i = 0; i < bytes.size();) {
        auto b = bytes[i++];
        if (b < 0x80) continue;
        if (b < 0xc2 || b > 0xf4) return false;
        const size_t n = b < 0xe0 ? 1 : b < 0xf0 ? 2 : 3;
        if (bytes.size() - i < n) return false;
        auto next = bytes[i];
        if ((b == 0xe0 && next < 0xa0) || (b == 0xed && next >= 0xa0) ||
            (b == 0xf0 && next < 0x90) || (b == 0xf4 && next >= 0x90)) return false;
        for (size_t j = 0; j < n; ++j)
            if ((bytes[i++] & 0xc0) != 0x80) return false;
    }
    return true;
}

class Reader {
    std::span<const uint8_t> bytes;
    size_t pos = 0;
    uint32_t budget = 100'000;

public:
    explicit Reader(std::span<const uint8_t> data) : bytes(data) {}
    [[noreturn]] void fail(std::string_view reason) const {
        throw std::runtime_error(std::string(reason) + " at unpacked offset " + std::to_string(pos));
    }
    size_t left() const { return bytes.size() - pos; }
    std::span<const uint8_t> take(size_t n) {
        if (n > left()) fail("Truncated data");
        auto result = bytes.subspan(pos, n);
        pos += n;
        return result;
    }
    uint8_t byte() { return take(1)[0]; }
    uint32_t word() { return little(take(4).data()); }
    void expect(uint8_t value) {
        if (byte() != value) fail("Unexpected marker");
    }
    uint32_t records(uint32_t count) {
        if (count > budget) fail("Record limit exceeded");
        budget -= count;
        return count;
    }
    Args args(uint32_t n) {
        Args result;
        result.reserve(n);
        for (uint32_t i = 0; i < n; ++i) result.push_back(std::bit_cast<std::int32_t>(word()));
        return result;
    }
    std::string text() {
        const auto n = word();
        if (!n || n > 1024 * 1024) fail("Bad string length");
        auto s = take(n - 1);
        expect(0);
        if (!valid_utf8(s)) fail("Invalid UTF-8");
        return {reinterpret_cast<const char*>(s.data()), s.size()};
    }
    Route route() {
        Route result;
        auto settings = take(result.settings.size());
        std::copy(settings.begin(), settings.end(), result.settings.begin());
        for (auto n = records(word()); n; --n) {
            auto code = byte();
            result.steps.push_back({code, args(byte())});
            expect(1);
            expect(0);
        }
        return result;
    }
    Command command() {
        auto count = byte();
        if (!count) fail("Missing opcode");
        Command c;
        c.opcode = word();
        c.args = args(count - 1);
        c.indent = byte();
        for (auto n = records(byte()); n; --n) c.texts.push_back(text());
        auto flag = byte();
        if (flag == 1) c.route = route();
        else if (flag != 0) fail("Unknown route flag");
        expect(0);
        return c;
    }
    Page page() {
        Page p;
        expect(0x79);
        p.chip = std::bit_cast<std::int32_t>(word());
        p.graphic = text();
        p.direction = byte();
        p.pattern = byte();
        p.opacity = byte();
        byte(); // blend
        p.trigger = byte();
        take(36); // page conditions are not evaluated by the inspector
        p.route = route();
        for (auto n = records(word()); n; --n) p.commands.push_back(command());
        take(5); // page metadata and shadow ID
        p.range_x = byte();
        p.range_y = byte();
        expect(0x7a);
        return p;
    }
    Event event() {
        Event e;
        expect(0x6f);
        if (word() != 12345) fail("Event signature mismatch");
        e.id = word();
        e.name = text();
        e.x = word();
        e.y = word();
        auto pages = records(word());
        take(4);
        while (pages--) e.pages.push_back(page());
        expect(0x70);
        return e;
    }
};
} // namespace

std::string utf8(const fs::path& path) {
    auto s = path.u8string();
    return {reinterpret_cast<const char*>(s.data()), s.size()};
}

Map read_map(const fs::path& path, bool full) {
    const auto data = unpack(path, map_prefix);
    Reader r(data);
    r.text();
    Map map;
    map.tileset = r.word();
    map.width = r.word();
    map.height = r.word();
    map.event_count = r.word();
    map.layers = r.word();
    r.word(); // additional layer metadata
    const auto cells = std::uint64_t(map.width) * map.height;
    if (!cells || !map.layers || !r.left() || cells > (r.left() - 1) / 4 / map.layers)
        r.fail("Invalid map dimensions");
    if (!full) return map;
    map.tiles.resize(static_cast<size_t>(cells * map.layers));
    for (auto& tile : map.tiles) tile = r.word();
    for (auto n = r.records(map.event_count); n; --n) map.events.push_back(r.event());
    r.expect(0x66);
    if (r.left()) r.fail("Trailing map data");
    return map;
}

static std::vector<uint8_t> raw_database(const fs::path& path) {
    const auto bytes = fs::file_size(path);
    if (!bytes || bytes > max_bytes) throw std::runtime_error("Invalid database size");
    std::vector<uint8_t> buffer(static_cast<size_t>(bytes));
    std::ifstream stream(path, std::ios::binary);
    if (!stream.read(reinterpret_cast<char*>(buffer.data()), buffer.size()))
        throw std::runtime_error("Incomplete database");
    return buffer;
}

static void database_header(Reader& r, uint8_t version) {
    for (size_t i = 0; i < std::size(db_prefix) - 1; ++i) r.expect(db_prefix[i]);
    r.expect(version);
}

TileSet read_tileset(const fs::path& data, uint32_t index) {
    const auto bytes = raw_database(asset(data, "BasicData/TileSetData.dat", ".dat"));
    Reader r(bytes);
    database_header(r, 210);
    auto count = r.records(r.word());
    if (index >= count) r.fail("Unknown tileset");
    TileSet selected;
    for (uint32_t i = 0; i < count; ++i) {
        TileSet set;
        r.text(); // name
        set.base = r.text();
        // Automatic slot zero is the transparent chip. The other 31 have filenames.
        for (size_t slot = 1; slot < set.automatic.size(); ++slot)
            set.automatic[slot] = r.text();
        r.expect(0xff);
        r.take(r.word()); // numeric tags
        r.expect(0xff);
        auto n = r.records(r.word());
        if (i == index) {
            set.flags.resize(n);
            for (auto& value : set.flags) value = r.word();
            selected = std::move(set);
        } else {
            r.take(n * 4);
        }
    }
    r.expect(0xcf);
    if (r.left()) r.fail("Unexpected tileset trailer");
    return selected;
}

std::string first_actor(const fs::path& data) {
    const auto bytes = raw_database(asset(data, "BasicData/CDataBase.dat", ".dat"));
    Reader r(bytes);
    database_header(r, 194);
    if (!r.word() || r.args(2) != Args{-2, 1}) r.fail("Unsupported actor table");
    const auto columns = r.records(r.word());
    uint32_t numeric = 0, strings = 0;
    for (uint32_t i = 0; i < columns; ++i) {
        auto field = r.word();
        if (field >= 1000 && field < 2000) ++numeric;
        else if (field >= 2000 && field < 3000) ++strings;
        else r.fail("Unknown actor column type");
    }
    if (!r.word() || strings < 3) r.fail("Missing actor graphic");
    r.take(numeric * 4);
    r.text(); // name
    r.text(); // title
    return r.text();
}

std::vector<std::string> map_paths(const fs::path& path) {
    const auto data = unpack(path, db_prefix);
    Reader r(data);
    if (!r.word() || r.args(3) != Args{-2, 0, 8} ||
        r.args(8) != Args{2000, 1000, 1001, 1002, 1003, 2001, 2002, 2003})
        r.fail("Unsupported map table schema");
    std::vector<std::string> paths;
    for (auto n = r.records(r.word()); n; --n) {
        r.take(16);
        paths.push_back(r.text());
        for (int i = 0; i < 3; ++i) r.text();
    }
    return paths; // later tables are outside the supported subset
}
} // namespace wolf
