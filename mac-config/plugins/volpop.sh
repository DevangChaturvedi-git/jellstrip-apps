#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear volume
V=$(osascript -e 'output volume of (get volume settings)')
phead volume "SOUND"
echo vol.slider >> "$ST/pop.volume"
sketchybar --add slider vol.slider popup.volume 240 --set vol.slider slider.percentage=$V slider.highlight_color=$ACCENT slider.background.height=5 slider.background.corner_radius=3 \
  slider.background.color=$LINE slider.knob="󰝥" slider.knob.color=$BRIGHT icon="󰕾" icon.padding_left=12 label.drawing=off padding_right=14 script="$P/volslider.sh" --subscribe vol.slider mouse.clicked
phead volume "OUTPUT"; cur=$(SwitchAudioSource -c -t output)
while IFS= read -r d; do [ "$d" = "$cur" ] && { i="󰄬"; c=$ACCENT; } || { i="󰓃"; c=$FG; }
  prow volume "$i" "$(echo "$d" | tr '[:upper:]' '[:lower:]')" "SwitchAudioSource -t output -s \"$d\" >/dev/null; $P/volpop.sh" $c; done < <(SwitchAudioSource -a -t output)
phead volume "INPUT"; cur=$(SwitchAudioSource -c -t input)
while IFS= read -r d; do [ "$d" = "$cur" ] && { i="󰄬"; c=$ACCENT; } || { i="󰍬"; c=$FG; }
  prow volume "$i" "$(echo "$d" | tr '[:upper:]' '[:lower:]')" "SwitchAudioSource -t input -s \"$d\" >/dev/null; $P/volpop.sh" $c; done < <(SwitchAudioSource -a -t input)
prow volume "󰒓" "sound settings" "open 'x-apple.systempreferences:com.apple.Sound-Settings.extension'; sketchybar --set volume popup.drawing=off"
