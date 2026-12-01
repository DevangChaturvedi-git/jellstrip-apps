#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"

B=$(pmset -g batt); P=$(echo "$B" | grep -oE '[0-9]+%' | tr -d %); [ -z "$P" ] && exit 0
ac=$(echo "$B" | grep -q 'AC Power' && echo 1)
K=bat-$(( (P + 5) / 10 * 10 )); V=fg; C=$FG
[ -n "$ac" ] && { K=$K-c; V=accent; C=$ACCENT; }; [ "$P" -le 15 ] && [ -z "$ac" ] && { V=red; C=$RED; }
sym battery $K $V label="$P%" label.color=$C
if [ "$1" = pop ]; then pclear battery; t=$(echo "$B" | grep -oE '[0-9]+:[0-9]+ remaining'); L=(󰂎 󰁺 󰁻 󰁼 󰁽 󰁾 󰁿 󰂀 󰂁 󰂂 󰁹)
  phead battery "POWER"; prow battery "${L[$((P/10))]}" "$P%  ·  ${t:-$([ -n "$ac" ] && echo charging || echo calculating)}" "true" $C
  prow battery "󰍛" "what's using energy" "open -a 'Activity Monitor'; sketchybar --set battery popup.drawing=off"
  prow battery "󰒓" "battery settings" "open 'x-apple.systempreferences:com.apple.Battery-Settings.extension'; sketchybar --set battery popup.drawing=off"; fi
