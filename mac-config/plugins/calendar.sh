#!/bin/bash
source "$HOME/.config/sketchybar/plugins/lib.sh"; pclear clock
d=$(date +%-d); phead clock "$(date '+%B %Y' | tr '[:lower:]' '[:upper:]')"
n=0; while IFS= read -r l; do n=$((n+1)); [ $n -le 2 ] && { [ $n = 2 ] && prow clock "" "$l" "true" $DIM; continue; }
  l=$(echo "$l" | sed -E "s/(^| )$d( |$)/\1•$d\2/; s/(^| )( $d)( |$)/\1•$d\3/"); [ -z "${l// }" ] && continue
  case "$l" in *•*) prow clock "" "$l" "true" $ACCENT;; *) prow clock "" "$l" "true";; esac
done < <(cal -h 2>/dev/null | sed 's/ *$//')
