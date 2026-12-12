"""Read-only inspection of WOLF RPG game directories."""

import argparse
import json
import struct
import sys
from pathlib import Path

import lz4.block

# Restrict parsing to the compressed layout observed in the 3.739 sample.
PREFIX = bytes(10) + b"WOLFM\x00\x55\x00\x00\x00\x67\x00\x00\x00\x69"
SIZES = struct.Struct("<II")
MAX_BYTES = 64 * 1024 * 1024


def read_map(path: Path) -> dict[str, int]:
    with path.open("rb") as stream:
        if stream.read(len(PREFIX)) != PREFIX:
            raise ValueError("不支持的 MPS 文件头")
        sizes = stream.read(SIZES.size)
        if len(sizes) != SIZES.size:
            raise ValueError("MPS 长度字段不完整")
        raw_size, packed_size = SIZES.unpack(sizes)
        if not (0 < raw_size <= MAX_BYTES and 0 < packed_size <= MAX_BYTES):
            raise ValueError("MPS 数据大小超出限制")
        packed = stream.read(packed_size + 1)
        if len(packed) != packed_size:
            raise ValueError("MPS 压缩长度不符")

    try:
        data = lz4.block.decompress(packed, uncompressed_size=raw_size)
    except lz4.block.LZ4BlockError as exc:
        raise ValueError("MPS 解压失败") from exc
    if len(data) != raw_size or len(data) < 4:
        raise ValueError("MPS 解压长度不符")

    # Length includes the NUL terminator. Skip the string and tileset ID.
    text_size = struct.unpack_from("<I", data)[0]
    offset = 4 + text_size + 4
    if not text_size or offset + 16 > len(data) or data[3 + text_size] != 0:
        raise ValueError("地图头不完整")
    width, height, events, layers = struct.unpack_from("<4I", data, offset)
    if not width or not height or not layers or offset + 20 + width * height * layers * 4 > len(data):
        raise ValueError("地图尺寸与图块数据不符")
    return {"width": width, "height": height, "events": events, "layers": layers}


def inspect_game(root: Path) -> dict:
    if not root.is_dir():
        raise ValueError("请传入游戏根目录")
    archive = root / "Data.wolf"
    data = root / "Data"
    report = {}
    if archive.is_file():
        report["archive"] = {"bytes": archive.stat().st_size, "status": "unparsed"}
    if (data / "BasicData" / "Game.dat").is_file() and (data / "MapData").is_dir():
        maps = {}
        for path in sorted((data / "MapData").iterdir()):
            if path.is_file() and path.suffix.lower() == ".mps":
                try:
                    maps[path.name] = read_map(path)
                except (OSError, ValueError) as exc:
                    maps[path.name] = {"error": str(exc)}
        report["maps"] = maps
    if not report:
        raise ValueError("未找到 Data.wolf 或包含 BasicData/Game.dat 和 MapData 的 Data 目录")
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("game", type=Path, help="游戏根目录")
    args = parser.parse_args()
    try:
        report = inspect_game(args.game)
    except (OSError, ValueError) as exc:
        print(exc, file=sys.stderr)
        return 2
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return int(any("error" in entry for entry in report.get("maps", {}).values()))


if __name__ == "__main__":
    sys.exit(main())
