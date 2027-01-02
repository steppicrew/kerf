#!/usr/bin/env bash
# Frames a raw store screenshot in place: cuts off the status bar and the navigation bar (63 px each
# on the Kerf_API36 emulator, 1080x2160 → 1080x2034), and with --pro adds a "Kerf Pro" ribbon
# across the top right corner (RIBBON_SIDE=left for right-to-left languages). Kerf Pro is the product's name, so it is the same in every language.
#
#   ./scripts/store-frame.sh [--pro] file.png...
set -euo pipefail

TOP=${STATUS_BAR:-63}
BOTTOM=${NAV_BAR:-63}
COLOR=${RIBBON_COLOR:-#F57C00}
EDGE=${RIBBON_EDGE:-#FFE0B2}
FONT=${BADGE_FONT:-/usr/share/fonts/noto/NotoSans-Bold.ttf}

pro=false
[ "${1:-}" = --pro ] && { pro=true; shift; }
# Right-to-left layouts (Arabic) have the menu top left and the Edit/Result switch top right.
SIDE=${RIBBON_SIDE:-right}
if [ "$SIDE" = left ]; then angle=-45 corner=northwest; else angle=45 corner=northeast; fi

ribbon=$(mktemp --suffix=.png)
trap 'rm -f "$ribbon"' EXIT
# A band with a thin light edge on both sides, then turned to lie across the corner.
magick -size 620x84 xc:"$COLOR" \
    -fill none -stroke "$EDGE" -strokewidth 3 -draw 'line 0,9 620,9' -draw 'line 0,74 620,74' \
    -stroke none -fill white -font "$FONT" -pointsize 38 -gravity center -annotate +0+0 'KERF PRO' \
    -background none -rotate "$angle" \
    \( +clone -background '#00000066' -shadow 60x6+0+6 \) +swap -background none -layers merge +repage \
    "$ribbon"

for file in "$@"; do
    height=$(magick identify -format %h "$file")
    if [ "$height" -eq "${RAW_HEIGHT:-2160}" ]; then
        magick "$file" -gravity north -chop 0x"$TOP" -gravity south -chop 0x"$BOTTOM" +repage "$file"
    fi
    # The ribbon's centre sits on the corner's diagonal, about 120 px in from each edge.
    $pro && magick "$file" "$ribbon" -gravity "$corner" -geometry -150-150 -composite "$file"
    echo "$file"
done
