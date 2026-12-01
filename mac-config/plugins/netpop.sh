#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear net; T=/Applications/Tailscale.app/Contents/MacOS/Tailscale
J=$($T status --json 2>/dev/null); st=$(echo "$J" | jq -r .BackendState | tr '[:upper:]' '[:lower:]'); ex=$(echo "$J" | jq -r '.ExitNodeStatus.Online // false')
phead net "NETWORK"
prow net "󰖩" "wi-fi settings" "open 'x-apple.systempreferences:com.apple.wifi-settings-extension'; sketchybar --set net popup.drawing=off"
phead net "JELLSTRIP"
prow net "󰖂" "tailscale · $st" "open -a Tailscale; sketchybar --set net popup.drawing=off" $([ "$st" = running ] && echo $ACCENT || echo $DIM)
prow net "󰒃" "$([ "$ex" = true ] && echo 'via home · tap for direct' || echo 'direct · tap to go via home')" "$HOME/.local/bin/jt-run jt-exit toggle; sleep 2; $P/netpop.sh" $([ "$ex" = true ] && echo $ACCENT || echo $FG)
prow net "󰍹" "dns $(scutil --dns | awk '/nameserver\[0\]/{print $3; exit}')" "true" $DIM
