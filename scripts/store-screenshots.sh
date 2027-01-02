#!/usr/bin/env bash
# Takes the Play store phone screenshots on the Kerf_API36 emulator (scripts/make-avd.sh):
# 1080x2160, then scripts/store-frame.sh cuts off the status and navigation bars (1080x2034) and
# puts a "Kerf Pro" ribbon on the scenes that need Pro; scripts/store-caption.py writes what
# each one shows into the black band above the video. Free features come first.
# Uses the debug build's test hooks
# (DebugIntents) to stage each scene, and the CC BY demo film (scripts/fetch-demo-video.sh).
#
#   ./scripts/store-screenshots.sh            # all locales
#   ./scripts/store-screenshots.sh de-DE      # one locale
#   DEVICE=tablet ./scripts/store-screenshots.sh    # the same scenes on a tablet in landscape
#   OUT=/some/folder ./scripts/store-screenshots.sh en-US    # not into the listings, to look at first
#
# The tablet is the same emulator with another window size: 2560x1552, 16:9 (2560x1440) without the
# bars, as Play wants it. Its pictures serve as both the 7-inch and the 10-inch ones.
#
# Run with the emulator up and no phone attached, or set ANDROID_SERIAL. On a busy machine, wait
# longer for each frame and the thumbnails: SETTLE=30 ./scripts/store-screenshots.sh
set -euo pipefail
cd "$(dirname "$0")/.."

DEVICE=${DEVICE:-phone}
OUT=${OUT:-app/src/main/play/listings}
case $DEVICE in
phone) folders=(phone-screenshots) ;;
tablet)
    folders=(large-tablet-screenshots tablet-screenshots)
    export RAW_HEIGHT=1552 STATUS_BAR=48 NAV_BAR=64 CAPTION_Y=330
    ;;
*) echo "DEVICE is phone or tablet" >&2; exit 1 ;;
esac

PKG=de.steppicrew.kerf.debug
ACTIVITY=$PKG/de.steppicrew.kerf.MainActivity
LOCALES=("${@:-en-US}")
[ $# -eq 0 ] && mapfile -t LOCALES < <(ls app/src/main/play/listings)

video=$(./scripts/fetch-demo-video.sh)
./gw -q assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null
# The export scene would otherwise leave the notification prompt on top of every later scene.
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS

remote=/sdcard/Movies/kerf-demo-bbb.mp4
if ! adb shell ls "$remote" >/dev/null 2>&1; then
    adb push "$video" "$remote" >/dev/null
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$remote" >/dev/null
    sleep 3
fi
id=$(adb shell "content query --uri content://media/external/video/media --projection _id --where \"_display_name='kerf-demo-bbb.mp4'\"" |
    sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
[ -n "$id" ] || { echo "demo video not in MediaStore" >&2; exit 1; }
uri=content://media/external/video/media/$id

# The same film as Matroska with language-tagged audio and subtitles, for the track sheet (scene 5).
tracks=build/demo/kerf-demo-tracks.mkv
if [ ! -f "$tracks" ]; then
    for lang in eng:"Big Buck Bunny" deu:"Big Buck Bunny – ein Film der Blender Foundation" fra:"Big Buck Bunny – un film de la Blender Foundation"; do
        printf '1\n00:00:01,000 --> 00:00:05,000\n%s\n' "${lang#*:}" > "build/demo/${lang%%:*}.srt"
    done
    ffmpeg -v error -y -i "$video" -i build/demo/eng.srt -i build/demo/deu.srt -i build/demo/fra.srt \
        -map 0:v -map 0:a:0 -map 0:a:1 -map 1 -map 2 -map 3 -c copy -c:s srt \
        -metadata:s:a:0 language=eng -metadata:s:a:1 language=eng \
        -metadata:s:s:0 language=eng -metadata:s:s:1 language=deu -metadata:s:s:2 language=fra "$tracks"
fi
tracks_remote=/sdcard/Movies/kerf-demo-tracks.mkv
if ! adb shell ls "$tracks_remote" >/dev/null 2>&1; then
    adb push "$tracks" "$tracks_remote" >/dev/null
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$tracks_remote" >/dev/null
    sleep 3
fi
tracks_id=$(adb shell "content query --uri content://media/external/video/media --projection _id --where \"_display_name='kerf-demo-tracks.mkv'\"" |
    sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
[ -n "$tracks_id" ] || { echo "track demo video not in MediaStore" >&2; exit 1; }

# A clip lying on its side, with a date and a place, for the metadata panel (scene 5). The place is an
# Apple key: Android blanks `loci` and `©xyz` in videos another app hands over, as this script does.
sideways=build/demo/kerf-demo-sideways.mp4
[ -f "$sideways" ] || ffmpeg -v error -y -display_rotation 90 -ss 60 -i "$video" -t 12 -map 0:v:0 -map 0:a:0 -c copy \
    -metadata creation_time=2026-08-14T16:30:00Z -movflags use_metadata_tags \
    -metadata com.apple.quicktime.location.ISO6709=+48.1371+011.5761/ "$sideways"
sideways_remote=/sdcard/Movies/kerf-demo-sideways.mp4
if ! adb shell ls "$sideways_remote" >/dev/null 2>&1; then
    adb push "$sideways" "$sideways_remote" >/dev/null
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$sideways_remote" >/dev/null
    sleep 3
fi
sideways_id=$(adb shell "content query --uri content://media/external/video/media --projection _id --where \"_display_name='kerf-demo-sideways.mp4'\"" |
    sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
[ -n "$sideways_id" ] || { echo "sideways demo video not in MediaStore" >&2; exit 1; }

if [ "$DEVICE" = tablet ]; then
    adb shell wm size 2560x1552
    adb shell wm density 320
    trap 'adb shell wm size reset; adb shell wm density reset' EXIT
    sleep 5
fi

# A busy emulator's own apps hit "isn't responding"; such a dialog must not land in a screenshot.
adb shell settings put global hide_error_dialogs 1

# A clean status bar: fixed clock, full battery and signal, no notification icons.
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 1000
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile show -e datatype none -e level 4
demo notifications -e visible false

# scene <file> <seconds to settle> [debug extras...]: open the demo video, wait until the extras
# are applied (a slow emulator needs a while to index a long video), let the frame render, capture.
# VIDEO_URI and VIDEO_TYPE open another video.
scene() {
    local file=$1 settle=${SETTLE:-$2} target=${VIDEO_URI:-$uri} type=${VIDEO_TYPE:-video/mp4}
    shift 2
    adb shell am force-stop "$PKG"
    # Each scene starts from the bare video: a saved project (e.g. a join) would carry over.
    adb shell run-as "$PKG" rm -rf files/projects
    # The grant does not always last; without it the prompt covers the save and the screen restarts.
    adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
    adb logcat -c
    adb shell am start -a android.intent.action.VIEW -t "$type" -d "$target" --grant-read-uri-permission \
        -n "$ACTIVITY" "$@" >/dev/null
    timeout 120 sh -c 'until adb logcat -d -s Kerf:I | grep -q "debug scene ready"; do sleep 1; done'
    sleep "$settle"
    adb exec-out screencap -p > "$file"
    echo "$file"
}

# Exports made from here on are this script's own, and deleted at the end; older ones stay.
last_id=$(adb shell "content query --uri content://media/external/video/media --projection _id" |
    sed -n 's/.*_id=\([0-9]*\).*/\1/p' | sort -n | tail -1)

for locale in "${LOCALES[@]}"; do
    adb shell cmd locale set-app-locales "$PKG" --locales "$locale"
    out=$OUT/$locale/graphics/${folders[0]}
    # The ribbon goes in the corner where a right-to-left layout has the menu.
    if [ "$locale" = ar ]; then export RIBBON_SIDE=left; else export RIBBON_SIDE=right; fi
    mkdir -p "$out"
    rm -f "$out"/*.png
    # shot <n> <caption> [--pro]: frame the raw capture, add the ribbon for Pro, write the caption.
    shot() {
        ./scripts/store-frame.sh ${3:-} "$out/$1.png" >/dev/null
        ./scripts/store-caption.py "$locale" "$2" "$out/$1.png"
    }
    # Free first: the tour, a trim, saving. Then what Kerf Pro adds.
    # The tour lighting up In and Out.
    scene "$out/1.png" 10 --es kerf.debug.marks "100000000:160000000" --es kerf.debug.position 120000000 \
        --ez kerf.debug.tour true --ei kerf.debug.tourstep 2
    shot 1 tour
    # A trim: start and end removed, one part kept, so free.
    scene "$out/2.png" 10 --es kerf.debug.remove "0:30000000,575000000:634533000" --es kerf.debug.position 30000000
    shot 2 trim
    # Saved: a short export finishes in seconds. One kept part, so free.
    # Now and then the editor restarts behind the save and the shot shows the recent videos: try again.
    for _ in 1 2 3 4; do
        scene "$out/3.png" 10 --es kerf.debug.position 201000000 --es kerf.debug.keep "200000000:215000000"
        adb shell uiautomator dump /sdcard/kerf-ui.xml >/dev/null
        if adb shell cat /sdcard/kerf-ui.xml | grep -q 'Movies/Kerf'; then
            # The first capture may still show the progress.
            adb exec-out screencap -p > "$out/3.png"
            break
        fi
        echo "not the saved dialog, again" >&2
    done
    shot 3 saved
    # Removed parts tinted over the thumbnails; a selection whose end is not a keyframe shows where
    # Remove would really cut (dashed); moving cut points, its end selected. Middle cuts need Pro.
    scene "$out/4.png" 10 --ez kerf.debug.pro true --es kerf.debug.remove "60000000:150000000,420000000:480000000" \
        --es kerf.debug.marks "230000000:301500000" --es kerf.debug.position 301500000 --es kerf.debug.tool cut_points
    shot 4 remove --pro
    # The metadata panel: a clip that lay on its side turned upright, its location to be removed.
    VIDEO_URI=content://media/external/video/media/$sideways_id \
        scene "$out/5.png" 10 --ez kerf.debug.pro true --ei kerf.debug.turn 1 --ez kerf.debug.nolocation true \
        --ez kerf.debug.metadata true
    shot 5 metadata --pro
    # Smart cut: a part removed up to a frame between keyframes, that cut selected, the message saying so.
    scene "$out/6.png" 10 --ez kerf.debug.pro true --ez kerf.debug.smartcut true \
        --es kerf.debug.remove "61000000:152500000" --es kerf.debug.position 152500000 --es kerf.debug.tool cut_points
    shot 6 smartcut --pro
    # Two videos joined on one timeline (the demo twice), a part removed across the join.
    scene "$out/7.png" 10 --ez kerf.debug.pro true --es kerf.debug.append "$uri" \
        --es kerf.debug.remove "560000000:700000000" --es kerf.debug.position 520000000
    shot 7 join --pro
    # Saving a video with several audio tracks and subtitles: choose which to keep.
    VIDEO_URI=content://media/external/video/media/$tracks_id VIDEO_TYPE=video/x-matroska \
        scene "$out/8.png" 10 --ez kerf.debug.pro true --es kerf.debug.position 201000000 --ez kerf.debug.save true
    shot 8 tracks --pro
    for folder in "${folders[@]:1}"; do
        mkdir -p "$out/../$folder"
        rm -f "$out/../$folder"/*.png
        cp "$out"/*.png "$out/../$folder/"
    done
done

# Leave the emulator as found: none of these exports, normal status bar, app language default.
adb shell "content query --uri content://media/external/video/media --projection _id --where \"relative_path LIKE 'Movies/Kerf%' AND _id > ${last_id:?}\"" |
    sed -n 's/.*_id=\([0-9]*\).*/\1/p' | while read -r export_id; do
        # </dev/null: adb would otherwise read the loop's remaining IDs from stdin.
        adb shell content delete --uri "content://media/external/video/media/$export_id" </dev/null
    done
demo exit
adb shell cmd locale set-app-locales "$PKG" --locales ""
adb shell pm clear "$PKG" >/dev/null # drops the faked Pro and the recent projects
adb shell settings put global hide_error_dialogs 0
