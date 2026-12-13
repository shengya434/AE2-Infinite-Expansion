"""生成 docs/art-style-swatch.png：把 docs/art-style.md 的色板画成一张对照图。

用法：python tools/gen_palette_swatch.py
依赖：Pillow。输出不参与构建，只是文档配图。
"""
import os

from PIL import Image, ImageDraw

# 与 docs/art-style.md 第 1 节保持一致
PALETTE = [
    ("void", "#05010B", "虚空底 · 大面积背景/空隙"),
    ("panel_dark", "#150229", "深紫面板 · 方块主体面"),
    ("panel_lit", "#20053D", "面板亮面 · 受光斜面"),
    ("frame", "#370F5F", "结构紫 · 边框/凹槽/铆钉座"),
    ("mid", "#420670", "中紫 · 发光带内侧过渡"),
    ("glow_a", "#7D30A5", "发光紫 A · 发光缝/能量纹路"),
    ("glow_b", "#842BC2", "发光紫 B · 发光缝主体"),
    ("hi", "#C88AD9", "荧光紫粉 · 高光/符文/指示灯"),
    ("core", "#F1DBF7", "近白紫 · 核心亮部"),
    ("white", "#FFFFFF", "纯白核 · 1px，仅核心"),
]

W, ROW, PAD = 720, 46, 16


def luminance(hex_color: str) -> float:
    r = int(hex_color[1:3], 16)
    g = int(hex_color[3:5], 16)
    b = int(hex_color[5:7], 16)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def main() -> None:
    height = PAD * 2 + 40 + ROW * len(PALETTE)
    img = Image.new("RGB", (W, height), "#0A020F")
    draw = ImageDraw.Draw(img)
    draw.text((PAD, PAD), "AE2 Addon 2.x palette (from reference art)", fill="#C88AD9")

    y = PAD + 32
    for key, hex_color, desc in PALETTE:
        draw.rectangle([PAD, y, PAD + 120, y + ROW - 6], fill=hex_color, outline="#370F5F")
        text_color = "#05010B" if luminance(hex_color) > 150 else "#C88AD9"
        draw.text((PAD + 136, y + 4), f"{hex_color}  {key}", fill=text_color if False else "#C88AD9")
        draw.text((PAD + 136, y + 22), desc, fill="#6E4E85")
        y += ROW

    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    out = os.path.join(root, "docs", "art-style-swatch.png")
    img.save(out)
    print(f"wrote {out} ({os.path.getsize(out)} bytes)")


if __name__ == "__main__":
    main()
