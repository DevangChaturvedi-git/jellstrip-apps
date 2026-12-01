#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"
if [ "$(blueutil -p)" = 0 ]; then sym bt bt dim; else sym bt bt fg; fi
