"""Paritas 아이콘 파일을 만든다: console/web/favicon.svg, favicon.ico(16·32·48), apple-touch-icon.png(180).

아이콘은 32 격자의 등호. 위 막대 가운데의 틈은 "바이트 단위로 쪼개서 대조"를 뜻한다.
SVG 와 래스터를 같은 좌표에서 그리므로 모양이 바뀌면 이 파일만 고치고 다시 실행한다.
    python console/design/brand/make_icons.py
"""
from pathlib import Path

from PIL import Image, ImageDraw

BG = "#1d5bd6"
FG = "#ffffff"
RADIUS = 7
STROKE = 3.2
# (x1, x2, y) 32 격자 좌표, 둥근 끝
BARS = [(8.5, 14.7, 12), (17.3, 23.5, 12), (8.5, 23.5, 20)]

WEB = Path(__file__).resolve().parents[2] / "web"


def svg() -> str:
    d = "".join(f"M{x1} {y}H{x2}" for x1, x2, y in BARS)
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32">'
        f'<rect width="32" height="32" rx="{RADIUS}" fill="{BG}"/>'
        f'<path d="{d}" stroke="{FG}" stroke-width="{STROKE}" stroke-linecap="round" fill="none"/>'
        "</svg>\n"
    )


def raster(size: int, full_bleed: bool = False) -> Image.Image:
    """8배로 그린 뒤 줄여서 가장자리를 부드럽게 한다. full_bleed 는 iOS 가 모서리를 직접 깎는 앱 아이콘용."""
    k = size * 8 / 32
    img = Image.new("RGBA", (size * 8, size * 8), (0, 0, 0, 0))
    g = ImageDraw.Draw(img)
    g.rounded_rectangle([0, 0, size * 8 - 1, size * 8 - 1], radius=0 if full_bleed else RADIUS * k, fill=BG)
    r = STROKE * k / 2
    for x1, x2, y in BARS:
        g.rounded_rectangle([x1 * k - r, y * k - r, x2 * k + r, y * k + r], radius=r, fill=FG)
    return img.resize((size, size), Image.LANCZOS)


def main() -> None:
    (WEB / "favicon.svg").write_text(svg(), encoding="utf-8")
    raster(48).save(WEB / "favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)], append_images=[raster(16), raster(32)])
    raster(180, full_bleed=True).save(WEB / "apple-touch-icon.png")
    for f in ("favicon.svg", "favicon.ico", "apple-touch-icon.png"):
        print(f, (WEB / f).stat().st_size, "bytes")


if __name__ == "__main__":
    main()
