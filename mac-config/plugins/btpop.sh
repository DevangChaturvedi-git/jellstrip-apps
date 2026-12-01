#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear bt
on=$(blueutil -p); phead bt "BLUETOOTH"
prow bt "$([ "$on" = 1 ] && echo 󰂯 || echo 󰂲)" "bluetooth $([ "$on" = 1 ] && echo on || echo off)" "blueutil -p toggle; sleep 1; $P/bt.sh; $P/btpop.sh" $([ "$on" = 1 ] && echo $ACCENT || echo $DIM)
if [ "$on" = 1 ]; then phead bt "DEVICES"
  blueutil --paired --format json | jq -r '.[] | [.address,.name,.connected] | @tsv' | while IFS=$'\t' read -r a n c; do
    case "$(echo "$n" | tr '[:upper:]' '[:lower:]')" in *airpods*|*buds*|*head*) ic="󰋋";; *watch*) ic="󰖉";; *keyboard*) ic="󰌌";; *mouse*|*trackpad*) ic="󰍽";; *phone*|*nothing*) ic="󰄜";; *) ic="󰂯";; esac
    if [ "$c" = true ]; then prow bt "$ic" "$n  ·  connected" "blueutil --disconnect $a; sleep 1; $P/bt.sh; $P/btpop.sh" $ACCENT
    else prow bt "$ic" "$n" "blueutil --connect $a; sleep 2; $P/bt.sh; $P/btpop.sh"; fi
  done; fi
prow bt "󰒓" "bluetooth settings" "open 'x-apple.systempreferences:com.apple.BluetoothSettings'; sketchybar --set bt popup.drawing=off"
