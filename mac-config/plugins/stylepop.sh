#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear style
cur=$(cat "$HOME/.config/jellstrip/theme"); R="$HOME/.local/bin/jt-run"
phead style "BACKGROUND"
prow style "󰸉" "next background" "$R jt-bg next"
prow style "󰋩" "pick background…" "sketchybar --set style popup.drawing=off; $R jt-float jt-bg"
phead style "THEME"
for t in $( { ls -1 "$HOME/.config/jellstrip/themes"; ls -1 "$HOME/.local/share/omarchy/themes"; } | sort -u ); do
  [ "$t" = "$cur" ] && prow style "󰄬" "$t" "true" $ACCENT || prow style "󰝥" "$t" "sketchybar --set style popup.drawing=off; $R jt-theme $t"
done
