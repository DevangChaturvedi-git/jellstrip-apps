#!/bin/bash
S="$HOME/.config/jellstrip/state"; i=""
[ -f "$S/night" ] && i+="󰖔 "; [ -f "$S/awake" ] && i+="󰅶 "; pgrep -f "local/bin/jt-relay" >/dev/null && i+="󰚩 "
[ -n "$i" ] && sketchybar --set toggles drawing=on icon="${i% }" || sketchybar --set toggles drawing=off
