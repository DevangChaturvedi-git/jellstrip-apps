#!/bin/bash
n=$(HOMEBREW_NO_AUTO_UPDATE=1 brew outdated --quiet 2>/dev/null | wc -l | tr -d ' ')
[ "${n:-0}" -gt 0 ] && sketchybar --set update drawing=on label="$n" || sketchybar --set update drawing=off
