#!/bin/bash
[ "$SENDER" = mouse.clicked ] && osascript -e "set volume output volume $PERCENTAGE"
