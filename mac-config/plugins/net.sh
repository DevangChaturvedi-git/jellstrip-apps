#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"
# white = online (through home or not), white with "!" = Tailscale off, red = no Wi-Fi
st=$(/Applications/Tailscale.app/Contents/MacOS/Tailscale status --json 2>/dev/null | jq -r .BackendState 2>/dev/null)
wifi=$(ipconfig getifaddr en0 2>/dev/null)
if [ -z "$wifi" ]; then sym net wifi-off red
elif [ "$st" = Running ]; then sym net wifi fg
else sym net wifi-warn fg; fi
