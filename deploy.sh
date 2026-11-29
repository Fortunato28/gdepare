#!/usr/bin/env bash
# Build and install the debug build on top of the existing install (data is kept),
# launch the app and print crashes from logcat.
# Never uninstalls the app or clears its data.
set -euo pipefail

cd "$(dirname "$0")"

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"
PKG="dev.anton.finance"
ACTIVITY="$PKG/.MainActivity"

device_online() {
    "$ADB" devices | awk 'NR > 1 && $2 == "device"' | grep -q .
}

if ! device_online; then
    echo "No device connected, looking for it via mDNS..."
    addr=$("$ADB" mdns services | awk '/_adb-tls-connect\._tcp/ { print $NF; exit }')
    if [[ -z "${addr:-}" ]]; then
        echo "Phone not found via mDNS. Check that Wireless debugging is on and the phone is on the same Wi-Fi." >&2
        exit 1
    fi
    echo "Connecting to $addr"
    "$ADB" connect "$addr"
    sleep 1
    device_online || { echo "Failed to connect to $addr" >&2; exit 1; }
fi

if ! ./gradlew installDebug --console=plain -q; then
    echo >&2
    echo "Install failed. If the error is INSTALL_FAILED_UPDATE_INCOMPATIBLE, a signature" >&2
    echo "mismatch or a version downgrade: STOP. Do not uninstall the app - its data would be lost." >&2
    exit 1
fi

if ! "$ADB" shell dumpsys power | grep -q 'mWakefulness=Awake'; then
    echo "WARNING: phone screen is off or locked. The app will not really start until it is unlocked." >&2
fi

"$ADB" logcat -c
"$ADB" shell am start -n "$ACTIVITY" >/dev/null
echo "Started $ACTIVITY, waiting for logs..."
sleep 5

pid=$("$ADB" shell pidof "$PKG" | tr -d '\r' || true)
if [[ -z "$pid" ]]; then
    echo "WARNING: process $PKG is not running."
fi

echo "---- errors (AndroidRuntime + $PKG) ----"
errors=$("$ADB" logcat -d -s AndroidRuntime:E || true)
if [[ -n "$pid" ]]; then
    errors+=$("$ADB" logcat -d --pid="$pid" '*:E' || true)
fi
# Known harmless noise: Samsung vendor lib;
# Android's NotificationListenerService logs this on every bind; not an app error.
errors=$(grep -vE '^--------- beginning of|libpenguin\.so|No completion listener supplied' <<<"$errors" || true)
if [[ -n "$errors" ]]; then
    echo "$errors"
    exit 2
fi
echo "No errors."
