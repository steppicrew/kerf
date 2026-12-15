#!/usr/bin/env python3
"""Draws the Play feature graphic (1024x500) for every listing.

A tilted film strip of Big Buck Bunny frames, cut in two by an amber kerf with scissors above it,
and the app's name with a line from the listing's title and a two-line promise in that language.
Play shows the graphic small and crops its sides to about 1.8:1, so all of it that matters keeps
SAFE px from the left and right edges. Writes play-preview.png next to each graphic in build/ for
checking: cropped and scaled as the store shows it.

    ./scripts/feature-graphic.py            # all listings
    ./scripts/feature-graphic.py de-DE ar   # some

Needs Pillow with raqm (Arabic, Devanagari), fontconfig, ffmpeg, DejaVu and Noto fonts, and the
demo film from scripts/fetch-demo-video.sh.
"""

import subprocess
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
LISTINGS = ROOT / "app/src/main/play/listings"
BUILD = ROOT / "build/feature"
W, H = 1024, 500
SAFE = 80
BG = (38, 50, 56)
AMBER = (255, 179, 0)
SUBTLE = (207, 216, 220)
FILM = (18, 18, 20)
# Seconds into the film; frames that read well small.
FRAME_TIMES = [25, 60, 95, 140, 190, 250, 300, 345, 400]

# The promise under the title, two short lines per listing.
PROMISE: dict[str, tuple[str, str]] = {
    "en-US": ("No re-encoding.", "No quality loss."),
    "de-DE": ("Keine Neukodierung.", "Kein Qualitätsverlust."),
    "es-ES": ("Sin recodificar.", "Sin pérdida de calidad."),
    "es-419": ("Sin recodificar.", "Sin pérdida de calidad."),
    "fr-FR": ("Sans réencodage.", "Sans perte de qualité."),
    "it-IT": ("Nessuna ricodifica.", "Qualità intatta."),
    "pt-BR": ("Sem recodificação.", "Sem perda de qualidade."),
    "nl-NL": ("Geen hercodering.", "Geen kwaliteitsverlies."),
    "pl-PL": ("Bez rekodowania.", "Bez utraty jakości."),
    "tr-TR": ("Yeniden kodlama yok.", "Kalite kaybı yok."),
    "ru-RU": ("Без перекодирования.", "Без потери качества."),
    "ja-JP": ("再エンコードなし。", "画質の劣化なし。"),
    "ko-KR": ("재인코딩 없음.", "화질 손실 없음."),
    "zh-CN": ("无需重新编码。", "画质无损。"),
    "zh-TW": ("不必重新編碼。", "畫質無損。"),
    "hi-IN": ("री-एनकोडिंग नहीं।", "क्वालिटी में कोई कमी नहीं।"),
    "id": ("Tanpa encode ulang.", "Kualitas tetap utuh."),
    "ar": ("دون إعادة ترميز.", "دون فقدان الجودة."),
}

# fontconfig patterns for the text in each script; Latin, Greek and Cyrillic use the default.
FONTS: dict[str, str] = {
    "ja-JP": "Noto Sans CJK JP",
    "ko-KR": "Noto Sans CJK KR",
    "zh-CN": "Noto Sans CJK SC",
    "zh-TW": "Noto Sans CJK TC",
    "hi-IN": "Noto Sans Devanagari",
    "ar": "Noto Sans Arabic",
}
DEFAULT_FONT = "DejaVu Sans"
SYMBOLS = "Noto Sans Symbols 2"


def font(family: str, size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    """The font fontconfig finds for [family], including the face index inside a collection."""
    pattern = f"{family}:bold" if bold else family
    found = subprocess.run(["fc-match", "-f", "%{file}\t%{index}", pattern], capture_output=True, text=True, check=True)
    file, index = found.stdout.split("\t")
    return ImageFont.truetype(file, size, index=int(index))


def frames() -> list[Image.Image]:
    """The film's frames at FRAME_TIMES, extracted once into build/."""
    video = Path(subprocess.run([str(ROOT / "scripts/fetch-demo-video.sh")], capture_output=True, text=True, check=True).stdout.strip())
    out = BUILD / "frames"
    out.mkdir(parents=True, exist_ok=True)
    result = []
    for t in FRAME_TIMES:
        jpg = out / f"f{t}.jpg"
        if not jpg.exists():
            subprocess.run(
                ["ffmpeg", "-v", "error", "-y", "-ss", str(t), "-i", str(video), "-frames:v", "1", "-vf", "scale=320:-2", str(jpg)],
                check=True,
            )
        result.append(Image.open(jpg).convert("RGB"))
    return result


def strip(pictures: list[Image.Image], fw: int = 200, fh: int = 112) -> Image.Image:
    """A strip of 35 mm film: the pictures in a row, sprocket holes above and below."""
    pad, gap, hole_w, hole_h = 30, 8, 14, 10
    img = Image.new("RGBA", (len(pictures) * (fw + gap) + gap, fh + 2 * pad), FILM + (255,))
    d = ImageDraw.Draw(img)
    for i, picture in enumerate(pictures):
        img.paste(picture.resize((fw, fh)), (gap + i * (fw + gap), pad))
    for x in range(6, img.width, 24):
        for y in (pad // 2 - hole_h // 2, img.height - pad // 2 - hole_h // 2):
            d.rounded_rectangle((x, y, x + hole_w, y + hole_h), 3, fill=(235, 235, 230, 255))
    return img


def shadowed(base: Image.Image, layer: Image.Image, at: tuple[int, int], blur: int = 10) -> None:
    """Puts [layer] on [base] with a soft drop shadow."""
    shadow = Image.new("RGBA", layer.size, (0, 0, 0, 0))
    shadow.paste((0, 0, 0, 150), mask=layer.split()[3])
    base.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(blur)), (at[0] + 6, at[1] + 10))
    base.alpha_composite(layer, at)


def scissors(size: int, angle: float) -> Image.Image:
    img = Image.new("RGBA", (size * 2, size * 2), (0, 0, 0, 0))
    ImageDraw.Draw(img).text((size, size), "✂", font=font(SYMBOLS, size), fill=AMBER, anchor="mm")
    turned = img.rotate(angle, resample=Image.Resampling.BICUBIC)
    return turned.crop(turned.getbbox())


def background(pictures: list[Image.Image]) -> Image.Image:
    """The film strip cut in two, tilted across the left half, fading out under the text."""
    img = Image.new("RGBA", (W, H), BG + (255,))
    film = strip(pictures)
    split = 3 * 208 + 4
    left, right = film.crop((0, 0, split, film.height)), film.crop((split, 0, film.width, film.height))
    layer = Image.new("RGBA", (1800, 900), (0, 0, 0, 0))
    layer.alpha_composite(left, (100, 380))
    layer.alpha_composite(right, (100 + left.width + 46, 380))
    cx = 100 + left.width + 23
    ImageDraw.Draw(layer).rectangle((cx - 5, 330, cx + 5, 380 + film.height + 50), fill=AMBER)
    layer = layer.rotate(14, resample=Image.Resampling.BICUBIC, center=(cx, 470))
    shadowed(img, layer, (330 - cx, 270 - 470))
    cut = scissors(120, 14 - 90)
    shadowed(img, cut, (330 - cut.width // 2, 40), 6)
    wash = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    wd = ImageDraw.Draw(wash)
    for x in range(W):
        wd.line((x, 0, x, H), fill=BG + (max(0, min(240, int((x - 420) * 1.6))),))
    img.alpha_composite(wash)
    return img


def fitting(family: str, text: str, size: int, width: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    """[family] at [size] or smaller, so that [text] fits [width]."""
    while size > 10 and font(family, size, bold).getlength(text) > width:
        size -= 1
    return font(family, size, bold)


def subtitle(locale: str) -> str:
    """The listing's title after "Kerf –" (or ":" / "—"), starting with a capital."""
    title = (LISTINGS / locale / "title.txt").read_text(encoding="utf-8").strip()
    for sep in (" – ", " — ", ": "):
        if sep in title:
            title = title.split(sep, 1)[1]
            break
    return title[:1].upper() + title[1:]


def wrapped(family: str, text: str, width: int) -> tuple[ImageFont.FreeTypeFont, list[str]]:
    """[text] on one line at up to 52 px, or on two at 40 px or more if one would get smaller."""
    one = fitting(family, text, 52, width)
    words = text.split()
    if one.size >= 40 or len(words) < 2:
        return one, [text]
    best = min(range(1, len(words)), key=lambda i: abs(len(" ".join(words[:i])) - len(" ".join(words[i:]))))
    lines = [" ".join(words[:best]), " ".join(words[best:])]
    return fitting(family, max(lines, key=len), 48, width), lines


def draw_text(img: Image.Image, locale: str) -> None:
    """Name, subtitle and promise in the right part, centred vertically, sized to the block."""
    family = FONTS.get(locale, DEFAULT_FONT)
    rtl = locale == "ar"
    x0, width = 540, W - SAFE - 540
    title_font = fitting(DEFAULT_FONT, "Kerf", 150, width, bold=True)
    sub_font, sub_lines = wrapped(family, subtitle(locale), width)
    promise = PROMISE[locale]
    promise_font = fitting(family, max(promise, key=lambda s: font(family, 38).getlength(s)), 38, width)
    rows: list[tuple[str, ImageFont.FreeTypeFont, tuple[int, int, int], int]] = [("Kerf", title_font, (255, 255, 255), int(title_font.size * 1.12))]
    rows += [(line, sub_font, SUBTLE, int(sub_font.size * 1.25)) for line in sub_lines]
    rows[-1] = (rows[-1][0], rows[-1][1], rows[-1][2], int(sub_font.size * 1.6))
    rows += [(line, promise_font, AMBER, int(promise_font.size * 1.35)) for line in promise]
    height = sum(r[3] for r in rows) - int(promise_font.size * 0.35)
    y = (H - height) // 2
    anchor, x = ("ra", x0 + width) if rtl else ("la", x0)
    d = ImageDraw.Draw(img)
    for text, f, color, step in rows:
        shift = -int(f.size) // 16 if text == "Kerf" and not rtl else 0
        d.text((x + shift, y), text, font=f, fill=color, anchor=anchor, direction="rtl" if rtl and text != "Kerf" else None)
        y += step


def play_preview(img: Image.Image) -> Image.Image:
    """Roughly as the store shows it: sides cropped to 1.8:1, 420 px wide, rounded corners."""
    cut = (W - int(H * 1.8)) // 2
    small = img.crop((cut, 0, W - cut, H)).resize((420, 233), Image.Resampling.LANCZOS)
    mask = Image.new("L", small.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 419, 232), 12, fill=255)
    out = Image.new("RGB", (440, 253), (255, 255, 255))
    out.paste(small, (10, 10), mask)
    return out


def main(locales: list[str]) -> None:
    base = background(frames())
    for locale in locales or sorted(p.name for p in LISTINGS.iterdir()):
        img = base.copy()
        draw_text(img, locale)
        out = LISTINGS / locale / "graphics/feature-graphic"
        out.mkdir(parents=True, exist_ok=True)
        img.convert("RGB").save(out / "feature.png")
        (BUILD / locale).mkdir(parents=True, exist_ok=True)
        play_preview(img).save(BUILD / locale / "play-preview.png")
        print(out / "feature.png")


if __name__ == "__main__":
    main(sys.argv[1:])
