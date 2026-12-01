#!/bin/bash
# menu-bar apps as live icons (needs Screen Recording for sketchybar). JellsTrip always shown; others behind the arrow.
source "$HOME/.config/jellstrip/colors.sh"; ST="$HOME/.config/jellstrip/state"
SKIP='^(Control Center|Clock|Spotlight|Siri|TextInputMenuAgent|Window Server|Battery|WiFi|AirPlay|Focus|Display|Sound|Bluetooth|NowPlaying|UserSwitcher|SystemUIServer|Tailscale)'
items=$(sketchybar --query default_menu_items 2>/dev/null | jq -r '.[]' 2>/dev/null)
case "$1" in
 init)
  [ -z "$items" ] && exit 0
  echo "$items" | grep -i '^jellstrip' | while IFS= read -r a; do sketchybar --add alias "$a" right --set "$a" alias.color=$FG padding_left=2 padding_right=2 width=28 alias.scale=0.9; done
  sketchybar --add item tray right --set tray icon="󰅁" icon.color=$DIM label.drawing=off click_script="$HOME/.config/sketchybar/plugins/tray.sh toggle"
  echo "$items" | grep -viE '^jellstrip' | grep -vE "$SKIP" | while IFS= read -r a; do sketchybar --add alias "$a" right --set "$a" drawing=off alias.color=$FG padding_left=0 padding_right=0 alias.scale=0.9; echo "$a"; done > "$ST/tray.items";;
 toggle)
  if [ -f "$ST/tray.open" ]; then d=off; rm "$ST/tray.open"; ic="󰅁"; else d=on; touch "$ST/tray.open"; ic="󰅂"; fi
  a=(--set tray icon="$ic"); while IFS= read -r n; do a+=(--set "$n" drawing=$d); done < "$ST/tray.items"; sketchybar --animate tanh 10 "${a[@]}";;
esac
