#!/bin/bash
source "$HOME/.config/jellstrip/colors.sh"
c=$(ps -A -o %cpu= | awk -v n=$(sysctl -n hw.ncpu) '{s+=$1} END {printf "%d", s/n}')
sketchybar --set cpu icon="󰍛" icon.color=$([ "$c" -ge 70 ] && echo $AMBER || echo $FG)
