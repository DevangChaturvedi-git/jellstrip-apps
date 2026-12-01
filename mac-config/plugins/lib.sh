# pop-up helpers: themed rows with hover, rebuilt in place
source "$HOME/.config/jellstrip/colors.sh"
FONT="$(cat "$HOME/.config/jellstrip/font" 2>/dev/null || echo 'JetBrainsMono Nerd Font')"
ST="$HOME/.config/jellstrip/state"; P="$HOME/.config/sketchybar/plugins"
pclear(){ f="$ST/pop.$1"; if [ -s "$f" ]; then a=(); while read -r n; do a+=(--remove "$n"); done < "$f"; sketchybar "${a[@]}" 2>/dev/null; fi; : > "$f"; }
phead(){ n="$1.h$RANDOM"; echo "$n" >> "$ST/pop.$1"; sketchybar --add item "$n" popup.$1 --set "$n" icon.drawing=off label="$2" label.font="$FONT:Bold:11.0" label.color=$ACCENT \
  label.padding_left=14 label.padding_right=14 background.height=26 width=${3:-dynamic}; }
prow(){ # parent icon label click [colour]
  n="$1.r$RANDOM$RANDOM"; echo "$n" >> "$ST/pop.$1"
  sketchybar --add item "$n" popup.$1 --set "$n" icon="$2" icon.color=${5:-$FG} label="$3" label.color=${5:-$FG} label.font="$FONT:Medium:12.5" icon.padding_left=12 \
    label.padding_right=16 background.height=28 background.color=$ITEM background.corner_radius=6 background.drawing=off click_script="$4" script="$P/hover.sh" \
    --subscribe "$n" mouse.entered mouse.exited; }

# SF Symbol icon (drawn by a@ into ~/.config/jellstrip/icons): sym <item> <icon> [fg|dim|accent|red] [extra sketchybar args]
IC="$HOME/.config/jellstrip/icons"
sym(){ local it="$1" k="$2" v="${3:-fg}"; shift 3 2>/dev/null || shift $#
  if [ -f "$IC/$k-$v.png" ]; then sketchybar --set "$it" icon="" icon.background.drawing=on icon.background.color=0x00000000 icon.background.image="$IC/$k-$v.png" icon.background.image.scale=0.5 "$@"
  else sketchybar --set "$it" "$@"; fi; }
