#!/bin/bash
# all workspaces in one pass: number + app icons, active one lit in the theme colour
source "$HOME/.config/jellstrip/colors.sh"; source "$HOME/.config/sketchybar/plugins/icon_map.sh" 2>/dev/null
F=${FOCUSED_WORKSPACE:-$(aerospace list-workspaces --focused)}
W=$(aerospace list-windows --all --format '%{workspace}|%{app-name}' 2>/dev/null | sort -u)
args=()
for s in 1 2 3 4 5 6 7 8 9 S; do
  ic=""; while IFS='|' read -r w a; do [ "$w" = "$s" ] && { __icon_map "$a"; ic+="$icon_result "; }; done <<< "$W"; ic=${ic% }
  lab=( label="$ic" label.drawing=$([ -n "$ic" ] && echo on || echo off) )
  if [ "$s" = "$F" ]; then args+=(--set space.$s drawing=on background.drawing=on icon.color=$ONACC label.color=$ONACC "${lab[@]}")
  elif [ -n "$ic" ]; then args+=(--set space.$s drawing=on background.drawing=off icon.color=$FG label.color=$DIM "${lab[@]}")
  elif [[ "$s" =~ ^[1-5]$ ]]; then args+=(--set space.$s drawing=on background.drawing=off icon.color=$DIM label.drawing=off)
  else args+=(--set space.$s drawing=off); fi
done
sketchybar --animate tanh 8 "${args[@]}"
