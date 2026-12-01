#!/bin/bash
source "$HOME/.config/sketchybar/plugins/icon_map.sh" 2>/dev/null
A=${INFO:-$(aerospace list-windows --focused --format '%{app-name}' 2>/dev/null)}
T=$(aerospace list-windows --focused --format '%{window-title}' 2>/dev/null)
__icon_map "$A"; L=$(echo "$A" | tr '[:upper:]' '[:lower:]'); [ -n "$T" ] && [ "$T" != "$A" ] && L="$L  ·  $(echo "$T" | cut -c1-34)"
sketchybar --set front icon="$icon_result" label="$L"
