#!/usr/bin/env bash
set -euo pipefail

# AgyPocket — Tek-Tik Android USB Kurulum Betigi (Linux / macOS)
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK_PATH="${REPO_ROOT}/android/app/build/outputs/apk/debug/app-debug.apk"
ASSETS_DIR="${REPO_ROOT}/android/app/build/generated/avfAssets"

if ! command -v adb >/dev/null 2>&1; then
  echo "HATA: adb bulunamadi. Android platform-tools paketini kurun."
  exit 1
fi

if ! adb devices | grep -q $'\tdevice$'; then
  echo "HATA: Bagli ve onayli Android cihaz bulunamadi."
  exit 1
fi

if [ ! -f "${APK_PATH}" ]; then
  echo "[1/4] APK derleniyor..."
  (cd "${REPO_ROOT}/android" && ./gradlew assembleDebug --no-daemon)
fi

echo "[2/4] AgyPocket APK kuruluyor..."
adb install -r "${APK_PATH}"

echo "[3/4] AVF kurulum dosyalari /sdcard/Download (/mnt/shared) icine aktariliyor..."
[ -f "${ASSETS_DIR}/agy-setup.sh" ] && adb push "${ASSETS_DIR}/agy-setup.sh" /sdcard/Download/agy-setup.sh >/dev/null
[ -f "${ASSETS_DIR}/agy-android-sdk.sh" ] && adb push "${ASSETS_DIR}/agy-android-sdk.sh" /sdcard/Download/agy-android-sdk.sh >/dev/null
[ -f "${ASSETS_DIR}/agy-bridge-src.tgz" ] && adb push "${ASSETS_DIR}/agy-bridge-src.tgz" /sdcard/Download/agy-bridge-src.tgz >/dev/null
[ -f "${REPO_ROOT}/bridge/prebuilt/agy-bridge-arm64" ] && adb push "${REPO_ROOT}/bridge/prebuilt/agy-bridge-arm64" /sdcard/Download/agy-bridge-arm64 >/dev/null

echo "[4/4] Doze uyku korumasi ve tam yetki izinleri uygulaniyor..."
adb shell cmd deviceidle whitelist +dev.agypocket.app >/dev/null 2>&1 || true
adb shell appops set dev.agypocket.app MANAGE_EXTERNAL_STORAGE allow >/dev/null 2>&1 || true
for perm in \
  android.permission.POST_NOTIFICATIONS \
  android.permission.RECORD_AUDIO \
  android.permission.CAMERA \
  android.permission.READ_MEDIA_IMAGES \
  android.permission.READ_MEDIA_VIDEO \
  android.permission.READ_MEDIA_AUDIO; do
  adb shell pm grant dev.agypocket.app "$perm" >/dev/null 2>&1 || true
done
adb shell cmd deviceidle whitelist +com.android.virtualization.terminal >/dev/null 2>&1 || true
adb shell am set-standby-bucket com.android.virtualization.terminal active >/dev/null 2>&1 || true
adb shell monkey -p dev.agypocket.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true

echo ""
echo "TAMAMLANDI! Telefonda Linux Terminal icinde 'bash /mnt/shared/agy-setup.sh' calistirin,"
echo "Port Control'den 18420 portunu acin ve 6 haneli kodu AgyPocket'a girin."
