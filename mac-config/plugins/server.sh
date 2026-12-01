#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"
c=$(curl -sk -o /dev/null -m 5 -w '%{http_code}' https://yt.adi.arpa/)
[ "$c" = 200 ] && sym server server fg || sym server server-off red
