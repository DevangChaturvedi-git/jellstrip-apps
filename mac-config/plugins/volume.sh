#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"

V=${INFO:-$(osascript -e 'output volume of (get volume settings)')}
if [ "$V" = 0 ]; then K=vol-0; elif [ "$V" -lt 34 ]; then K=vol-1; elif [ "$V" -lt 67 ]; then K=vol-2; else K=vol-3; fi
d=$(SwitchAudioSource -c -t output 2>/dev/null | tr "[:upper:]" "[:lower:]")
case "$d" in *airpods*) K=airpods;; *head*|*buds*|*cmf*|*earphone*) K=headphones;; *macbook*|*built-in*|"") ;; *tv*|*display*|*hdmi*) K=tv;; *) K=speaker;; esac
[ "$V" = 0 ] && K=vol-0
sym volume $K fg; sketchybar --set vol.slider slider.percentage="$V" 2>/dev/null
