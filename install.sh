#!/bin/bash
set -eu
cd "$(dirname "$0")"
. "$HOME/Android/env.sh"
gradle --offline assembleDebug
adb -d install -r build/outputs/apk/debug/AgentHub-debug.apk
adb -d shell run-as local.agenthub mkdir -p files
adb -d shell -T run-as local.agenthub sh -c "'umask 077; cat > files/token'" < "$HOME/.config/agenthub/token"
if [ -f "$HOME/.config/agenthub/gateway" ]; then
    adb -d shell -T run-as local.agenthub sh -c "'umask 077; cat > files/gateway'" < "$HOME/.config/agenthub/gateway"
fi
adb -d shell am start -W -n local.agenthub/.MainActivity
