#!/bin/bash
# phone + airpods in the bar, from your JellsTrip hub
source "$HOME/.config/sketchybar/plugins/lib.sh"
J=$(curl -s -m 4 https://yt.adi.arpa/hub/devices); [ -n "$J" ] && echo "$J" > "$HOME/.config/jellstrip/state/hub.json"
if [ -z "$J" ]; then sym phone phone-off red label="–"; exit; fi
read -r on l c < <(echo "$J" | jq -r '[.devices[]|select(.kind=="phone")][0] | "\(.online) \(.bat.l // "-") \(.bat.c // false)"')
if [ "$on" = true ]; then col=$FG; v=fg; [ "$c" = true ] && { col=$ACCENT; v=accent; }; [ "$l" != - ] && [ "$l" -le 15 ] && { col=$RED; v=red; }
  sym phone phone $v label="$l%" label.color=$col
else sym phone phone-off dim label="away" label.color=$DIM; fi
con=$(blueutil --connected --format json 2>/dev/null | jq '[.[]|select(.name|test("airpods";"i"))]|length')
if [ "${con:-0}" -gt 0 ]; then ap=$(system_profiler -json -detailLevel basic SPBluetoothDataType 2>/dev/null | jq -r '[.SPBluetoothDataType[0].device_connected[]? | to_entries[] | select(.key|test("airpods";"i")) | .value | .device_batteryLevelLeft, .device_batteryLevelRight] | map(select(.!=null) | sub("%";"") | tonumber) | min // empty')
  [ -z "$ap" ] && ap=$(echo "$J" | jq -r '[.devices[]|select(.kind=="mac")][0].acc // [] | map(select(.name|test("airpods";"i")))[0] | if . then ([.bl,.br]|map(select(.!=null))|min) else empty end')
  sketchybar --set airpods drawing=on; sym airpods airpods fg label="${ap:+$ap%}" label.drawing=$([ -n "$ap" ] && echo on || echo off)
else sketchybar --set airpods drawing=off; fi
