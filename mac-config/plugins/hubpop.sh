#!/bin/bash
# phone & connectivity panel
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear phone; R="$HOME/.local/bin/jt-run"; F="$HOME/.config/jellstrip/state/hub.json"
J=$(curl -s -m 4 https://yt.adi.arpa/hub/devices || cat "$F"); now=$(date +%s)
ph=$(echo "$J" | jq -c '[.devices[]|select(.kind=="phone")][0]'); mac=$(echo "$J" | jq -c '[.devices[]|select(.kind=="mac")][0]')
phead phone "PHONE"
if [ "$ph" != null ] && [ -n "$ph" ]; then
  n=$(echo "$ph" | jq -r .name); l=$(echo "$ph" | jq -r '.bat.l // "?"'); c=$(echo "$ph" | jq -r '.bat.c // false'); on=$(echo "$ph" | jq -r .online); s=$(echo "$ph" | jq -r '.seen // 0'); id=$(echo "$ph" | jq -r .id)
  ago=$(( now - s )); [ $ago -lt 90 ] && seen="now" || seen="$((ago/60)) min ago"
  prow phone "󰄜" "$n" "true" $FG
  prow phone "$([ "$c" = true ] && echo 󰂄 || echo 󰁹)" "$l%$([ "$c" = true ] && echo '  · charging')  ·  $([ "$on" = true ] && echo "online, seen $seen" || echo "away, seen $seen")" "true" $([ "$on" = true ] && echo $ACCENT || echo $DIM)
  w=$(echo "$ph" | jq -r '.acc[]? | "\(.name)\t\(.l // "")"'); [ -n "$w" ] && while IFS=$'\t' read -r an al; do prow phone "󰖉" "$an${al:+  ·  $al%}" "true" $DIM; done <<< "$w"
  MAC=$(echo "$mac" | jq -r .id)
  prow phone "󱫐" "ring my phone" "curl -s -m 5 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d '{\"to\":\"$id\",\"from\":\"$MAC\",\"type\":\"ctl\",\"cmd\":\"ring\"}' >/dev/null; sketchybar --set phone popup.drawing=off"
  prow phone "󰅇" "send clipboard to phone" "pbpaste | jq -Rs '{to:\"$id\",from:\"$MAC\",type:\"share\",what:\"clip\",text:.}' | curl -s -m 5 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d @- >/dev/null; osascript -e 'display notification \"sent to phone\" with title \"clipboard\"'; sketchybar --set phone popup.drawing=off"
  prow phone "󰀂" "phone hotspot on" "curl -s -m 5 -X POST https://yt.adi.arpa/hub/send -H 'Content-Type: application/json' -d '{\"to\":\"$id\",\"from\":\"$MAC\",\"type\":\"ctl\",\"cmd\":\"hotspot:on\"}' >/dev/null; sketchybar --set phone popup.drawing=off"
else prow phone "󰥐" "phone not connected to the hub" "true" $DIM; fi
phead phone "AIRPODS"
ap=$(echo "$mac" | jq -r '.acc // [] | map(select(.name|test("airpods";"i")))[0] | if . then "\(.name)\t\(.bl // "")\t\(.br // "")\t\(.bc // "")" else empty end')
con=$(blueutil --connected --format json 2>/dev/null | jq -r '[.[]|select(.name|test("airpods";"i"))]|length')
if [ -n "$ap" ]; then IFS=$'\t' read -r an bl br bc <<< "$ap"; prow phone "󰋋" "$an$([ "$con" -gt 0 ] && echo '  · connected')" "true" $([ "$con" -gt 0 ] && echo $ACCENT || echo $FG)
  [ -n "$bl$br" ] && prow phone "󰁹" "left $bl%  ·  right $br%${bc:+  ·  case $bc%}" "true" $DIM; fi
prow phone "󰂱" "$([ "${con:-0}" -gt 0 ] && echo 'disconnect airpods' || echo 'connect airpods')   ⌥⌃⇧B" "$R jt-airpods; sleep 1; $P/hubpop.sh"
phead phone "CONNECTIVITY"
T=/Applications/Tailscale.app/Contents/MacOS/Tailscale; TJ=$($T status --json 2>/dev/null); st=$(echo "$TJ" | jq -r '.BackendState // "off"' | tr '[:upper:]' '[:lower:]'); ex=$(echo "$TJ" | jq -r '.ExitNodeStatus.Online // false')
wifi=$(networksetup -getairportpower en0 2>/dev/null | awk '{print $NF}' | tr '[:upper:]' '[:lower:]')
prow phone "󰖩" "wi-fi $wifi  ·  bluetooth $([ "$(blueutil -p)" = 1 ] && echo on || echo off)" "open 'x-apple.systempreferences:com.apple.wifi-settings-extension'; sketchybar --set phone popup.drawing=off"
prow phone "󰖂" "tailscale $st  ·  $([ "$ex" = true ] && echo 'traffic via home' || echo 'traffic direct')" "$R jt-exit toggle; sleep 2; $P/hubpop.sh" $([ "$st" = running ] && echo $ACCENT || echo $RED)
ms=$(curl -sk -o /dev/null -m 5 -w '%{http_code} %{time_total}' https://yt.adi.arpa/ | awk '{printf "%s %d", $1, $2*1000}')
[ "${ms%% *}" = 200 ] && prow phone "󰒋" "jellstrip server up  ·  ${ms##* } ms" "$R jt-float jt-menu server" $ACCENT || prow phone "󰒎" "jellstrip server unreachable" "true" $RED
