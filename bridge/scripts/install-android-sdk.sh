#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# AgyPocket — Cihaz Ustu ARM64 Android SDK + Gradle + aapt2 + Self-ADB Kurulumu
# ==============================================================================
# Hem Termux (Android ARM64) hem de AVF Debian ARM64 Linux Terminal desteklidir.
# Kurulum sonrasi ajan su donguyu tamamen telefon uzerinde calistirabilir:
#   yaz -> ./gradlew assembleDebug testDebugUnitTest -> adb install -r -> screencap + logcat
# ==============================================================================

IS_TERMUX=0
if [ -n "${TERMUX_VERSION:-}" ] || [ -d "/data/data/com.termux/files/usr" ]; then
  IS_TERMUX=1
fi

if [ "${IS_TERMUX}" -eq 1 ]; then
  INSTALL_DIR="${PREFIX}/bin"
else
  INSTALL_DIR="${HOME}/.local/bin"
fi

ANDROID_SDK_DIR="${ANDROID_HOME:-${HOME}/android-sdk}"
CMDLINE_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
ANDROID_API="${AGY_ANDROID_API:-35}"
ENV_FILE="${HOME}/.config/agy-bridge/android-env.sh"

mkdir -p "${INSTALL_DIR}" "${ANDROID_SDK_DIR}/cmdline-tools" "${HOME}/.gradle" "${HOME}/.config/agy-bridge"

echo "========================================================"
echo "  AgyPocket — ARM64 Android SDK & Self-ADB Kurulumu"
echo "========================================================"

# 1. JDK 17 + adb + native ARM64 aapt2 + unzip/wget
if [ "${IS_TERMUX}" -eq 1 ]; then
  echo "[1/4] Termux paketleri kuruluyor (openjdk-17, gradle, android-tools, aapt2, apksigner, d8)..."
  pkg update -y >/dev/null 2>&1 || true
  pkg install -y openjdk-17 gradle android-tools aapt aapt2 apksigner d8 unzip wget >/dev/null
  JAVA_HOME_DETECTED="${PREFIX}/lib/jvm/java-17-openjdk"
  if [ ! -d "${JAVA_HOME_DETECTED}" ]; then
    JAVA_HOME_DETECTED="$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")"
  fi
else
  echo "[1/4] Debian ARM64 paketleri kuruluyor (openjdk-17, adb, aapt2, unzip, wget)..."
  sudo apt-get update -qq
  sudo apt-get install -y -qq openjdk-17-jdk-headless adb unzip wget
  # Debian reposunda varsa native ARM64 aapt2 & apksigner kur
  sudo apt-get install -y -qq aapt2 apksigner >/dev/null 2>&1 || true
  JAVA_HOME_DETECTED="$(dirname "$(dirname "$(readlink -f "$(command -v java)")")")"
fi

export JAVA_HOME="${JAVA_HOME_DETECTED}"
export ANDROID_HOME="${ANDROID_SDK_DIR}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_DIR}"
export PATH="${JAVA_HOME}/bin:${ANDROID_SDK_DIR}/cmdline-tools/latest/bin:${ANDROID_SDK_DIR}/platform-tools:${INSTALL_DIR}:${PATH}"

# 2. Android Command-Line Tools & Platform API 35 (`android.jar`)
if [ ! -x "${ANDROID_SDK_DIR}/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "[2/4] Android Command-Line Tools indiriliyor..."
  TMP_ZIP="${HOME}/.cache/cmdline-tools.zip"
  TMP_EXTRACT="${HOME}/.cache/cmdline-tools-extract"
  mkdir -p "${HOME}/.cache"
  rm -rf "${TMP_EXTRACT}" "${ANDROID_SDK_DIR}/cmdline-tools/latest"
  curl -fsSL "${CMDLINE_URL}" -o "${TMP_ZIP}"
  unzip -q "${TMP_ZIP}" -d "${TMP_EXTRACT}"
  mv "${TMP_EXTRACT}/cmdline-tools" "${ANDROID_SDK_DIR}/cmdline-tools/latest"
  rm -rf "${TMP_ZIP}" "${TMP_EXTRACT}"
else
  echo "[2/4] Android Command-Line Tools zaten kurulu."
fi

if [ ! -f "${ANDROID_SDK_DIR}/platforms/android-${ANDROID_API}/android.jar" ]; then
  echo "[3/4] Android API ${ANDROID_API} platformu kuruluyor (lisanslar otomatik onaylaniyor)..."
  yes | "${ANDROID_SDK_DIR}/cmdline-tools/latest/bin/sdkmanager" --sdk_root="${ANDROID_SDK_DIR}" --licenses >/dev/null 2>&1 || true
  "${ANDROID_SDK_DIR}/cmdline-tools/latest/bin/sdkmanager" --sdk_root="${ANDROID_SDK_DIR}" \
    "platforms;android-${ANDROID_API}" \
    "build-tools;${ANDROID_API}.0.0" || \
  "${ANDROID_SDK_DIR}/cmdline-tools/latest/bin/sdkmanager" --sdk_root="${ANDROID_SDK_DIR}" \
    "platforms;android-${ANDROID_API}"
else
  echo "[3/4] Android API ${ANDROID_API} platformu zaten kurulu."
fi

# 3. ARM64 aapt2 override + mobil JVM bellek ayari (~/.gradle/gradle.properties)
AAPT2_BIN="$(command -v aapt2 || true)"
GRADLE_PROPS="${HOME}/.gradle/gradle.properties"
touch "${GRADLE_PROPS}"
if [ -n "${AAPT2_BIN}" ]; then
  grep -v '^android.aapt2FromMavenOverride=' "${GRADLE_PROPS}" > "${GRADLE_PROPS}.tmp" || true
  mv "${GRADLE_PROPS}.tmp" "${GRADLE_PROPS}"
  echo "android.aapt2FromMavenOverride=${AAPT2_BIN}" >> "${GRADLE_PROPS}"
  echo "      ARM64 aapt2 override ayarlandi: ${AAPT2_BIN}"
else
  echo "UYARI: Native ARM64 aapt2 bulunamadi. Gradle derlemesinde aapt2 mimari hatasi alirsaniz ARM64 aapt2 kurun."
fi

if ! grep -q '^org.gradle.jvmargs=' "${GRADLE_PROPS}"; then
  echo "org.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8" >> "${GRADLE_PROPS}"
fi

# 4. Kalici ortam degiskenleri + `agy-android-test` otonom test yardimcisi
cat > "${ENV_FILE}" <<EOF
export JAVA_HOME="${JAVA_HOME}"
export ANDROID_HOME="${ANDROID_SDK_DIR}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_DIR}"
export PATH="${JAVA_HOME}/bin:${ANDROID_SDK_DIR}/cmdline-tools/latest/bin:${ANDROID_SDK_DIR}/platform-tools:${INSTALL_DIR}:\$PATH"
EOF

if [ -f "${HOME}/.bashrc" ]; then
  grep -q 'android-env.sh' "${HOME}/.bashrc" || echo '[ -f "$HOME/.config/agy-bridge/android-env.sh" ] && source "$HOME/.config/agy-bridge/android-env.sh"' >> "${HOME}/.bashrc"
else
  echo '[ -f "$HOME/.config/agy-bridge/android-env.sh" ] && source "$HOME/.config/agy-bridge/android-env.sh"' > "${HOME}/.bashrc"
fi

cat > "${INSTALL_DIR}/agy-android-test" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail

# AgyPocket otonom cihaz-ustu Android derleme, kurma ve UI/logcat test yardimcisi
# Kullanim: agy-android-test <proje_dizini> [paket_adi/.MainActivity]

[ -f "${HOME}/.config/agy-bridge/android-env.sh" ] && source "${HOME}/.config/agy-bridge/android-env.sh"

PROJECT_DIR="${1:-.}"
COMPONENT="${2:-}"
OUT_DIR="${TMPDIR:-/tmp}/agy-android-test"
mkdir -p "${OUT_DIR}"

cd "${PROJECT_DIR}"

if [ -x "./gradlew" ]; then
  GRADLE_CMD="./gradlew"
elif command -v gradle >/dev/null 2>&1; then
  GRADLE_CMD="gradle"
else
  echo "HATA: ./gradlew veya gradle bulunamadi." >&2
  exit 1
fi

echo "[1/5] Birim testleri ve Debug APK derleniyor..."
"${GRADLE_CMD}" testDebugUnitTest assembleDebug --no-daemon

APK_PATH="$(find . -path "*/outputs/apk/debug/*.apk" -type f | head -n 1 || true)"
if [ -z "${APK_PATH}" ]; then
  echo "HATA: Debug APK ciktisi bulunamadi." >&2
  exit 1
fi
echo "      APK hazir: ${APK_PATH}"

if ! command -v adb >/dev/null 2>&1; then
  echo "UYARI: adb bulunamadi; derleme tamamlandi ancak cihaz kurulumu atlandi."
  exit 0
fi

if ! adb devices | awk 'NR>1 && $2=="device" {found=1} END {exit !found}'; then
  echo "UYARI: Bagli Self-ADB cihazi yok. AgyPocket -> Ayarlar -> Self-ADB bolumunden baglanin."
  exit 0
fi

echo "[2/5] APK cihaza kuruluyor (adb install -r)..."
adb install -r "${APK_PATH}"

if [ -n "${COMPONENT}" ]; then
  echo "[3/5] Uygulama baslatiliyor: ${COMPONENT}"
  adb logcat -c || true
  adb shell am start -W -n "${COMPONENT}" || true
  sleep 2
else
  echo "[3/5] Aktivite adi verilmedi; mevcut ekran uzerinden kontrol yapiliyor."
fi

echo "[4/5] Ekran goruntusu ve UI hiyerarsisi aliniyor..."
adb exec-out screencap -p > "${OUT_DIR}/screen.png" || true
adb shell uiautomator dump /sdcard/agy-ui.xml >/dev/null 2>&1 && \
  adb pull /sdcard/agy-ui.xml "${OUT_DIR}/ui.xml" >/dev/null 2>&1 || true

echo "[5/5] Son hata loglari (logcat *:E):"
adb logcat -d -t 40 *:E || true

echo ""
echo "TAMAMLANDI:"
echo "  APK:        ${APK_PATH}"
echo "  Screenshot: ${OUT_DIR}/screen.png"
echo "  UI XML:     ${OUT_DIR}/ui.xml"
EOF
chmod +x "${INSTALL_DIR}/agy-android-test"

echo "[4/4] Kurulum tamamlandi!"
echo "  JAVA_HOME:    ${JAVA_HOME}"
echo "  ANDROID_HOME: ${ANDROID_SDK_DIR}"
echo "  aapt2:        ${AAPT2_BIN:-yok}"
echo "  adb:          $(command -v adb || echo yok)"
echo "  Yardimci:     agy-android-test <proje> [paket/.MainActivity]"
echo ""
echo "Simdi AgyPocket -> Ayarlar -> Self-ADB kartindan Kablosuz Hata Ayiklama'yi esleyebilirsiniz."
