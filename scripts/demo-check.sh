#!/usr/bin/env bash
# Pre-demo check: is the local server up and can the phones reach this Mac? Run it on the demo network, before showing.
#   scripts/demo-check.sh        (changes nothing)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"; APP="$ROOT/applications/facilitymanagement"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
ok(){ echo "  OK   $*"; }; bad(){ echo "  FIX  $*"; FAIL=1; }; FAIL=0
IP=$(scutil --get LocalHostName).local  # the apps use this name, so it works on any Wi-Fi

echo "Server"
curl -s -m 3 http://127.0.0.1:8080/api/health | grep -q ok && ok "running on this Mac" || bad "not running: docker compose up -d (in $ROOT)"
[ -n "$IP" ] && ok "this Mac's name: $IP" || bad "no Mac name"
[ -n "$IP" ] && { curl -s -m 3 "http://$IP:8080/api/health" | grep -q ok && ok "reachable on $IP" \
  || bad "not reachable on $IP: set BIND_ADDR=0.0.0.0 in .env, then docker compose up -d"; }

echo "Address built into the apps (must be $IP)"
A=$(grep -ho 'DEV_SERVER_HOST = "[^"]*"' "$APP"/androidApp/build/generated/source/buildConfig/debug/*/*/*/BuildConfig.java 2>/dev/null | cut -d'"' -f2)
I=$(grep -ho 'DEV_SERVER_HOST = "[^"]*"' "$APP"/sharedLogic/build/generated/devServerHost/iosMain/*/*/*/data/remote/DevServerHost.kt 2>/dev/null | cut -d'"' -f2)
[ "$A" = "$IP" ] && ok "Android: $A" || bad "Android built with '${A:-nothing}': press Run in Android Studio once (only needed after this change, not per Wi-Fi)"
[ "$I" = "$IP" ] && ok "iPhone:  $I" || bad "iPhone built with '${I:-nothing}' (this checkout): press Run in Xcode once (only needed after this change, not per Wi-Fi)"

echo "Android phones (USB or Wi-Fi debugging)"
DEVS=$([ -x "$ADB" ] && "$ADB" devices | awk 'NR>1 && $2=="device"{print $1}')
[ -z "$DEVS" ] && echo "  --   none connected (skipped)"
for d in $DEVS; do
  "$ADB" -s "$d" shell "curl -s -m 4 http://$IP:8080/api/health" 2>/dev/null | grep -q ok && ok "$d reaches the server" \
    || bad "$d can't reach $IP: same Wi-Fi? This Wi-Fi may block devices from each other: use a phone hotspot"
done
echo "iPhone: if the app says Offline, Settings > Apps > WeClean > Local Network must be on."
[ $FAIL = 0 ] && echo "All good." || { echo "Fix the FIX lines above."; exit 1; }
