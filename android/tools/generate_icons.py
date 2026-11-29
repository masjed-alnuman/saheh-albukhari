"""يولّد أيقونات التطبيق من logo.jpg.

التشغيل من جذر المستودع:
    python android/tools/generate_icons.py

يتطلب Pillow. يُنتج:
  - mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png
  - mipmap-*/ic_launcher_round.png
  - drawable-*/ic_launcher_foreground.png (أيقونة تكيفية)
  - drawable-nodpi/logo.jpg (نسخة للشاشة الداخلية)
"""

from pathlib import Path
import shutil

from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT.parent / "logo.jpg"
RES = ROOT / "app" / "src" / "main" / "res"

DENSITIES = {
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}


def load_square() -> Image.Image:
    image = Image.open(SRC).convert("RGB")

    # قصّ الهوامش البيضاء حول الشعار.
    white = Image.new("RGB", image.size, (255, 255, 255))
    bbox = ImageChops.difference(image, white).getbbox()
    if bbox:
        pad = 12
        bbox = (
            max(0, bbox[0] - pad),
            max(0, bbox[1] - pad),
            min(image.width, bbox[2] + pad),
            min(image.height, bbox[3] + pad),
        )
        image = image.crop(bbox)

    # لوحة مربعة بيضاء مع الحفاظ على النسبة.
    side = max(image.size)
    square = Image.new("RGB", (side, side), (255, 255, 255))
    square.paste(image, ((side - image.width) // 2, (side - image.height) // 2))
    return square


def legacy_icon(square: Image.Image, size: int) -> Image.Image:
    canvas = Image.new("RGB", (size, size), (255, 255, 255))
    inner = max(1, int(round(size * 0.94)))
    art = square.resize((inner, inner), Image.LANCZOS)
    offset = (size - inner) // 2
    canvas.paste(art, (offset, offset))
    return canvas


def round_icon(square: Image.Image, size: int) -> Image.Image:
    big = size * 4
    canvas = Image.new("RGB", (big, big), (255, 255, 255))
    inner = int(round(big * 0.94))
    art = square.resize((inner, inner), Image.LANCZOS)
    offset = (big - inner) // 2
    canvas.paste(art, (offset, offset))

    rgba = canvas.convert("RGBA")
    mask = Image.new("L", (big, big), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, big - 1, big - 1), fill=255)
    rgba.putalpha(mask)
    return rgba.resize((size, size), Image.LANCZOS)


def adaptive_foreground(square: Image.Image, size: int) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    inner = max(1, int(round(size * 0.60)))
    art = square.resize((inner, inner), Image.LANCZOS).convert("RGBA")
    offset = (size - inner) // 2
    canvas.paste(art, (offset, offset), art)
    return canvas


def main() -> None:
    if not SRC.exists():
        raise SystemExit(f"logo.jpg not found: {SRC}")

    square = load_square()

    for density, (legacy_size, foreground_size) in DENSITIES.items():
        mipmap_dir = RES / f"mipmap-{density}"
        drawable_dir = RES / f"drawable-{density}"
        mipmap_dir.mkdir(parents=True, exist_ok=True)
        drawable_dir.mkdir(parents=True, exist_ok=True)

        legacy_icon(square, legacy_size).save(
            mipmap_dir / "ic_launcher.png", "PNG", optimize=True)
        round_icon(square, legacy_size).save(
            mipmap_dir / "ic_launcher_round.png", "PNG", optimize=True)
        adaptive_foreground(square, foreground_size).save(
            drawable_dir / "ic_launcher_foreground.png", "PNG", optimize=True)

    nodpi = RES / "drawable-nodpi"
    nodpi.mkdir(parents=True, exist_ok=True)
    shutil.copy2(SRC, nodpi / "logo.jpg")

    print("icons generated in", RES)


if __name__ == "__main__":
    main()
