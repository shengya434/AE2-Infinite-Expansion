#!/usr/bin/env python3
"""生成千机城第一批结构件贴图。色板与外两圈见 docs/art-style.md §1、§3.1。"""
import colorsys
from pathlib import Path
import struct
import zlib


OUT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/ae2addon/textures/block"
PALETTE = {
    "_": "05010B", ".": "150229", "+": "20053D",  # 凹槽、面板、受光面
    "|": "1A0630", "o": "2A0B45",                # 描边、铆钉
    "#": "370F5F", ":": "420670",                # 棱线、过渡
    "*": "7D30A5", "=": "842BC2", "@": "C88AD9",  # 发光紫、发光缝、指示灯
}
RGBA = {key: bytes.fromhex(value + "FF") for key, value in PALETTE.items()}

# 12×12 内面。框架四个角座围住方孔，亮点落在铆钉内侧。
FRAME = (
    "+#++++++++#+",
    "#*+......+*#",
    "+#+______+#+",
    "+._++++++_.+",
    "+._+____._.+",
    "+._+____._.+",
    "+._+____._.+",
    "+._+____._.+",
    "+._+....._.+",
    "+#+______+#+",
    "#*+......+*#",
    "+#++++++++#+",
)

# 两种基板共用折线接缝。导能版只替换槽口和上下两条护边。
PLATE = (
    "+++++_++++++",
    "...._+......",
    "...._+......",
    "..._+.......",
    "###_+.......",
    "_:*______*:_",
    "++++++++_###",
    "......._+...",
    "......._+...",
    "......_+....",
    "......_+....",
    "......_+....",
)
CONDUCTOR = PLATE[:4] + (
    ".._+#####...",
    "____==@==___",
    "++++#####+++",
) + PLATE[7:]

SHELL = (
    "____________",
    "__##++++++__",
    "_+........__",
    "_+........._",
    "_.........._",
    "_.........._",
    "_.........._",
    "_.........._",
    "_.........._",
    "__........__",
    "________##__",
    "____________",
)

LINKER = (
    "+++______+++",
    "++..____..++",
    "+.*+____+*.+",
    "_.++.__.++._",
    "__..+++...__",
    "___+#=#..___",
    "___+=@=..___",
    "__..#=#+..__",
    "_.++.__.++._",
    "+.*+____+*.+",
    "++..____..++",
    "+++______+++",
)


def face(interior):
    if len(interior) != 12 or any(len(row) != 12 for row in interior):
        raise ValueError("方块内面必须为 12×12")
    edge = "o" + "|" * 14 + "o"
    return [edge, "|" + "+" * 14 + "|",
            *["|+" + row + ".|" for row in interior],
            "|+" + "." * 13 + "|", edge]


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


def write_png(path, rows):
    raw = b"".join(b"\0" + b"".join(RGBA[p] for p in row) for row in rows)
    header = struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header)
                     + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def stats(rows):
    pixels = [RGBA[p][:3] for row in rows for p in row]
    hues, sats, _ = zip(*(colorsys.rgb_to_hsv(*rgb) for rgb in pixels))
    dark = sum(p in "_.+" for row in rows for p in row)
    glow = sum(p in "*=@" for row in rows for p in row)
    white = pixels.count(b"\xff\xff\xff")
    return (f"16x16 H={360 * sum(hues) / len(pixels):.2f} "
            f"S={min(sats):.2%}-{max(sats):.2%} "
            f"dark={dark / len(pixels):.2%} glow={glow / len(pixels):.2%} white={white}")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, interior in (("frame", FRAME), ("plate", PLATE), ("conductor_plate", CONDUCTOR),
                           ("shell", SHELL), ("linker", LINKER)):
        path = OUT / f"qianji_{name}.png"
        rows = face(interior)
        write_png(path, rows)
        print(path.name, stats(rows))
