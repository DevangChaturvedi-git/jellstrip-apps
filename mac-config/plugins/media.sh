#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"
J=$(media-control get 2>/dev/null | jq -c '{t:.title,a:.artist,p:.playing}' 2>/dev/null)
T=$(echo "$J" | jq -r '.t // empty'); A=$(echo "$J" | jq -r '.a // empty'); PL=$(echo "$J" | jq -r '.p // false')
[ -z "$T" ] && { sketchybar --set media drawing=on label.drawing=off icon.padding_right=10; sym media music dim; exit; }
[ "$PL" = true ] && K=playing V=accent || K=paused V=fg
sketchybar --set media drawing=on icon.padding_right=6 label.drawing=on label="$T${A:+  ·  $A}"; sym media $K $V
