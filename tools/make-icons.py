#!/usr/bin/env python3
"""生成 ohMyTv 的电视横幅与各密度启动图标。

横幅用于 Android TV 桌面（Leanback banner，320x180）。
图标使用各密度 PNG 而非自适应图标 XML：部分 TV 桌面只读取传统
位图，`mipmap-anydpi-v26` 在 API 26+ 又会压过密度资源，导致新图标
无法显示。
"""

from __future__ import annotations

import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
BANNER_OUT = ROOT / "app/src/main/res/drawable-xhdpi/tv_banner.png"
PREVIEW_OUT = ROOT / "app/build/icon-preview.png"

# 传统 launcher icon 的标准密度尺寸。
LAUNCHER_SIZES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

FONT_BOLD = "C:/Windows/Fonts/segoeuib.ttf"
FONT_CJK = "C:/Windows/Fonts/msyhbd.ttc"

ACCENT = (76, 179, 240)
BAR = (125, 211, 252)
SCREEN_FILL = (12, 27, 38)
INK = (255, 255, 255)
MUTED = (143, 166, 181)

# 图标图形在 108 视口内的坐标，与设计稿保持一致。
SCREEN = (29, 33, 79, 67)
SCREEN_RADIUS = 8
STROKE = 3.5
BARS = [
    ((45.5, 50), (48.5, 50)),
    ((54, 42.5), (54, 57.5)),
    ((62.5, 46.5), (62.5, 53.5)),
]
BAR_STROKE = 4
STAND = ((44, 76), (64, 76))


def lerp(a: int, b: int, t: float) -> int:
    return round(a + (b - a) * t)


def vertical_gradient(size: tuple[int, int], top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    width, height = size
    image = Image.new("RGB", size)
    draw = ImageDraw.Draw(image)
    for y in range(height):
        t = y / max(height - 1, 1)
        color = tuple(lerp(top[i], bottom[i], t) for i in range(3))
        draw.line([(0, y), (width, y)], fill=color)
    return image


def radial_glow(size: tuple[int, int], center: tuple[int, int], radius: int, color: tuple[int, int, int], alpha: int) -> Image.Image:
    """在透明层上画一圈柔和的蓝色辉光。"""
    width, height = size
    glow = Image.new("L", size, 0)
    draw = ImageDraw.Draw(glow)
    steps = 24
    for i in range(steps, 0, -1):
        t = i / steps
        r = int(radius * t)
        value = int(alpha * (1 - t) ** 2)
        draw.ellipse(
            [center[0] - r, center[1] - r, center[0] + r, center[1] + r],
            fill=value,
        )
    glow = glow.filter(ImageFilter.GaussianBlur(radius // 8))
    layer = Image.new("RGBA", size, (*color, 0))
    layer.putalpha(glow)
    return layer


def draw_mark(draw: ImageDraw.ImageDraw, ox: float, oy: float, scale: float) -> None:
    """按 108 视口坐标绘制电视与语音波形。"""
    def p(point: tuple[float, float]) -> tuple[float, float]:
        return (ox + point[0] * scale, oy + point[1] * scale)

    stroke = max(1, round(STROKE * scale))
    x0 = ox + SCREEN[0] * scale
    y0 = oy + SCREEN[1] * scale
    x1 = ox + SCREEN[2] * scale
    y1 = oy + SCREEN[3] * scale
    draw.rounded_rectangle(
        [x0, y0, x1, y1],
        radius=SCREEN_RADIUS * scale,
        fill=SCREEN_FILL,
        outline=ACCENT,
        width=stroke,
    )

    bar_width = max(1, round(BAR_STROKE * scale))
    for start, end in BARS:
        draw.line([p(start), p(end)], fill=BAR, width=bar_width)

    stand_width = max(1, round(STROKE * scale))
    draw.line([p(STAND[0]), p(STAND[1])], fill=ACCENT, width=stand_width)


def make_banner() -> Image.Image:
    scale = 4
    size = (320 * scale, 180 * scale)
    image = vertical_gradient(size, (5, 8, 13), (10, 24, 34)).convert("RGBA")
    image.alpha_composite(radial_glow(size, (66 * scale, 84 * scale), 118 * scale, ACCENT, 90))

    draw = ImageDraw.Draw(image)

    # 图形位于左侧，缩放后与 108 视口中心对齐到 (65, 84)。
    mark_scale = 1.24 * scale
    draw_mark(draw, 65 * scale - 54 * mark_scale, 84 * scale - 50 * mark_scale, mark_scale)

    title_font = ImageFont.truetype(FONT_BOLD, 44 * scale)
    subtitle_font = ImageFont.truetype(FONT_CJK, 14 * scale)
    draw.text((120 * scale, 92 * scale), "ohMyTV", font=title_font, fill=INK, anchor="ls")
    draw.text((122 * scale, 117 * scale), "电视语音控制", font=subtitle_font, fill=MUTED, anchor="ls")
    draw.rounded_rectangle(
        [122 * scale, 127 * scale, 152 * scale, 130 * scale],
        radius=1.5 * scale,
        fill=ACCENT,
    )

    return image.convert("RGB").resize((320, 180), Image.LANCZOS)


def make_icon(tile: int, mask: str) -> Image.Image:
    """渲染自适应图标预览：背景 + 前景，并按桌面形状裁切。"""
    scale = 2
    size = (tile * scale, tile * scale)
    image = vertical_gradient(size, (10, 23, 33), (2, 4, 7)).convert("RGBA")
    image.alpha_composite(radial_glow(size, (tile * scale // 2, int(tile * scale * 0.45)), int(tile * scale * 0.5), ACCENT, 100))

    draw = ImageDraw.Draw(image)
    mark_scale = tile * scale / 108
    draw_mark(draw, 0, 0, mark_scale)

    mask_layer = Image.new("L", size, 0)
    mask_draw = ImageDraw.Draw(mask_layer)
    if mask == "circle":
        mask_draw.ellipse([0, 0, size[0] - 1, size[1] - 1], fill=255)
    elif mask == "squircle":
        mask_draw.rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], radius=int(tile * scale * 0.22), fill=255)
    else:
        mask_draw.rectangle([0, 0, size[0] - 1, size[1] - 1], fill=255)

    image.putalpha(mask_layer)
    return image.resize((tile, tile), Image.LANCZOS)


def make_preview() -> Image.Image:
    tile = 240
    gap = 24
    canvas = Image.new("RGBA", (tile * 3 + gap * 4, tile + gap * 2), (17, 17, 17, 255))
    for index, mask in enumerate(("circle", "squircle", "square")):
        icon = make_icon(tile, mask)
        canvas.alpha_composite(icon, (gap + index * (tile + gap), gap))
    return canvas.convert("RGB")


def write_launcher_icons() -> list[Path]:
    """按标准密度输出方形与圆形启动图标，作为 adaptive icon 的位图回退。"""
    written: list[Path] = []
    for density, size in LAUNCHER_SIZES.items():
        out_dir = ROOT / f"app/src/main/res/mipmap-{density}"
        out_dir.mkdir(parents=True, exist_ok=True)
        for name, mask in (("ic_launcher.png", "squircle"), ("ic_launcher_round.png", "circle")):
            path = out_dir / name
            make_icon(size, mask).save(path)
            written.append(path)
    return written


def main() -> int:
    BANNER_OUT.parent.mkdir(parents=True, exist_ok=True)
    PREVIEW_OUT.parent.mkdir(parents=True, exist_ok=True)
    make_banner().save(BANNER_OUT)
    make_preview().save(PREVIEW_OUT)
    for path in write_launcher_icons():
        print(f"icon: {path}")
    print(f"banner: {BANNER_OUT}")
    print(f"preview: {PREVIEW_OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
