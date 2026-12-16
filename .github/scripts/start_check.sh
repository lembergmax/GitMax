#!/usr/bin/env bash
# Start-Test: installiert ein signiertes APK auf einem Emulator, öffnet GitMax mit seinen Kurzbefehlen und prüft, dass die App
# läuft und nicht abstürzt. Ein Release, das beim Start abstürzt, könnte sich auch nicht selbst aktualisieren.
#
# Aufruf: start_check.sh <apk>      (ADB und ANDROID_SERIAL wie bei adb)
set -euo pipefail

apk="${1:?Aufruf: start_check.sh <apk>}"
adb="${ADB:-adb}"
package="de.lembergmax.gitmax"
activity="$package/.ui.MainActivity"
settle_seconds="${SETTLE_SECONDS:-10}"

# Nie auf einem echten Gerät installieren: Am Entwicklerrechner hängt oft ein Handy.
serial="$("$adb" get-serialno | tr -d '\r')"
case "$serial" in
    emulator-*) ;;
    *)
        echo "Start-Test nur auf einem Emulator, nicht auf '$serial'." >&2
        exit 2
        ;;
esac

fail() {
    echo "Start-Test fehlgeschlagen: $1" >&2
    "$adb" logcat -d -b crash >&2 || true
    exit 1
}

check_running() {
    sleep "$settle_seconds"
    if "$adb" logcat -d -b crash | grep -q "$package"; then
        fail "Absturz $1"
    fi
    if [ -z "$("$adb" shell pidof "$package" | tr -d '\r')" ]; then
        fail "GitMax läuft $1 nicht mehr"
    fi
}

"$adb" install -r -t "$apk"
"$adb" logcat -b crash -c

"$adb" shell am start -W -n "$activity"
check_running "nach dem Start"

for action in OPEN_DISCOVER OPEN_ACTIVITY SHOW_BEHIND; do
    "$adb" shell am start -W -n "$activity" -a "$package.action.$action"
    check_running "nach dem Kurzbefehl $action"
done

echo "Start-Test bestanden: GitMax läuft."
