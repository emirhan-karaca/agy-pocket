#!/usr/bin/env bash
set -euo pipefail

# ==============================================================================
# AgyPocket — Android AVF Linux Terminal VE Termux Ortak Tek-Adim Kurulum Betigi
# ==============================================================================
# AVF Linux Terminal (Pixel / Android 15-16 AVF):
#   bash /mnt/shared/agy-setup.sh
#
# Termux (Xiaomi HyperOS / Samsung OneUI / tum ARM64 Android cihazlar):
#   bash /sdcard/Download/agy-setup.sh
# ==============================================================================

REBUILD=0
WITH_ANDROID_SDK=0
for arg in "$@"; do
  case "$arg" in
    --rebuild) REBUILD=1 ;;
    --with-android-sdk) WITH_ANDROID_SDK=1 ;;
  esac
done

IS_TERMUX=0
if [ -n "${TERMUX_VERSION:-}" ] || [ -d "/data/data/com.termux/files/usr" ]; then
  IS_TERMUX=1
fi

if [ "${IS_TERMUX}" -eq 1 ]; then
  if [ -d "${HOME}/storage/downloads" ]; then
    SHARED_DIR="${HOME}/storage/downloads"
  else
    SHARED_DIR="/sdcard/Download"
  fi
  INSTALL_DIR="${PREFIX}/bin"
else
  SHARED_DIR="/mnt/shared"
  INSTALL_DIR="${HOME}/.local/bin"
fi

SYSTEMD_USER_DIR="${HOME}/.config/systemd/user"
BUILD_TMP_DIR="${HOME}/.cache/agy-pocket-build"
PORT="${AGY_BRIDGE_PORT:-18420}"

echo "========================================================"
if [ "${IS_TERMUX}" -eq 1 ]; then
  echo "  AgyPocket — Termux (Android ARM64) Hizli Kurulum"
else
  echo "  AgyPocket — Android 15/16 AVF Hizli Kurulum"
fi
echo "========================================================"

mkdir -p "${INSTALL_DIR}" "${HOME}/.local/bin" "${HOME}/.config/agy-bridge" "${HOME}/projects" "${HOME}/.cache"
export PATH="${INSTALL_DIR}:${HOME}/.local/bin:${HOME}/.cargo/bin:${PATH}"
export AGY_BRIDGE_CONFIG="${HOME}/.config/agy-bridge/config.json"
BASH_BIN="$(command -v bash)"

# 1. Temel paketler
if [ "${IS_TERMUX}" -eq 1 ]; then
  if ! command -v curl >/dev/null 2>&1 || ! command -v git >/dev/null 2>&1 || ! command -v tar >/dev/null 2>&1 || ! command -v sha512sum >/dev/null 2>&1; then
    echo "[1/5] Termux temel paketleri kuruluyor..."
    pkg update -y >/dev/null 2>&1 || true
    pkg install -y curl git tar coreutils >/dev/null
  else
    echo "[1/5] Temel paketler hazir."
  fi
else
  if ! command -v curl >/dev/null 2>&1 || ! command -v git >/dev/null 2>&1 || ! command -v tar >/dev/null 2>&1; then
    echo "[1/5] Debian temel paketleri kuruluyor (curl, git, tar, ca-certificates)..."
    sudo apt-get update -qq
    sudo apt-get install -y -qq curl git tar ca-certificates
  else
    echo "[1/5] Temel paketler hazir."
  fi
fi

# 2. Resmi Google Antigravity CLI (`agy` - native android_arm64 / linux_arm64)
if [ "${IS_TERMUX}" -eq 1 ]; then
  # Daha once ~/.local/bin/agy altina kurulduysa PREFIX/bin icine tasi/bagla
  if [ -x "${HOME}/.local/bin/agy" ] && [ ! -e "${PREFIX}/bin/agy" ]; then
    ln -sf "${HOME}/.local/bin/agy" "${PREFIX}/bin/agy"
  fi
  if ! command -v agy >/dev/null 2>&1; then
    echo "[2/5] Resmi Google Antigravity CLI (agy android_arm64) kuruluyor..."
    curl -fsSL https://antigravity.google/cli/install.sh | bash -s -- --dir "${PREFIX}/bin"
  else
    echo "[2/5] agy hazir: $(command -v agy)"
  fi
else
  if ! command -v agy >/dev/null 2>&1; then
    echo "[2/5] Resmi Google Antigravity CLI (agy) kuruluyor..."
    curl -fsSL https://antigravity.google/cli/install.sh | bash
  else
    echo "[2/5] agy hazir: $(command -v agy)"
  fi
fi

# PATH'i ~/.bashrc icine kalici ekle
if [ -f "${HOME}/.bashrc" ]; then
  grep -q 'HOME/.local/bin' "${HOME}/.bashrc" || echo 'export PATH="$HOME/.local/bin:$PATH"' >> "${HOME}/.bashrc"
else
  echo 'export PATH="$HOME/.local/bin:$PATH"' > "${HOME}/.bashrc"
fi

if command -v agy >/dev/null 2>&1; then
  echo "      agy dogrulandi: $(agy --version 2>/dev/null || command -v agy)"
else
  echo "UYARI: agy kurulamadi! Manuel denemek icin: curl -fsSL https://antigravity.google/cli/install.sh | bash -s -- --dir ${INSTALL_DIR}"
fi

# 3. agy-bridge kurulumu (zaten kuruluysa tekrar derlemeden hizlica gecer)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd || true)"
BRIDGE_SRC_DIR="$(cd "${SCRIPT_DIR}/.." 2>/dev/null && pwd || true)"

install_from_rust_source() {
  local src_dir="$1"
  if [ "${IS_TERMUX}" -eq 1 ]; then
    if ! command -v cargo >/dev/null 2>&1 || ! command -v cc >/dev/null 2>&1; then
      echo "  -> Termux Rust & Clang kuruluyor..."
      pkg install -y rust clang pkg-config >/dev/null
    fi
  else
    if ! command -v cc >/dev/null 2>&1; then
      echo "  -> C derleyici (build-essential) kuruluyor..."
      sudo apt-get update -qq
      sudo apt-get install -y -qq build-essential pkg-config
    fi
    if ! command -v cargo >/dev/null 2>&1; then
      echo "  -> Rust (minimal) kuruluyor..."
      curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y --profile minimal
      # shellcheck disable=SC1091
      source "${HOME}/.cargo/env"
    fi
  fi
  echo "  -> agy-bridge derleniyor (ilk seferde 2-4 dk surebilir)..."
  (cd "${src_dir}" && cargo build --release)
  cp "${src_dir}/target/release/agy-bridge" "${INSTALL_DIR}/agy-bridge"
  chmod +x "${INSTALL_DIR}/agy-bridge"
}

find_source_archive() {
  local d f
  for d in "${SHARED_DIR}" "${HOME}/storage/downloads" "/sdcard/Download" "/mnt/shared"; do
    for f in "agy-bridge-src.tgz" "agy-bridge-src.tar.gz" "agy-bridge-src.tgz.gz"; do
      if [ -f "${d}/${f}" ]; then
        echo "${d}/${f}"
        return 0
      fi
    done
  done
  return 1
}

if [ "${REBUILD}" -eq 0 ] && [ -x "${INSTALL_DIR}/agy-bridge" ]; then
  echo "[3/5] agy-bridge zaten kurulu: ${INSTALL_DIR}/agy-bridge (yeniden derlemek icin --rebuild ekleyin)"
else
  ARCHIVE_PATH="$(find_source_archive || true)"

  if [ "${IS_TERMUX}" -eq 0 ] && [ -f "${SHARED_DIR}/agy-bridge-arm64" ]; then
    echo "[3/5] Hazir ARM64 binary bulundu (${SHARED_DIR}/agy-bridge-arm64)..."
    cp "${SHARED_DIR}/agy-bridge-arm64" "${INSTALL_DIR}/agy-bridge"
    chmod +x "${INSTALL_DIR}/agy-bridge"
  elif [ "${IS_TERMUX}" -eq 0 ] && [ -n "${AGY_BRIDGE_RELEASE_URL:-}" ]; then
    echo "[3/5] agy-bridge ARM64 binary indiriliyor..."
    curl -fsSL "${AGY_BRIDGE_RELEASE_URL}" -o "${INSTALL_DIR}/agy-bridge"
    chmod +x "${INSTALL_DIR}/agy-bridge"
  elif [ -n "${ARCHIVE_PATH}" ]; then
    echo "[3/5] Aktarilan kaynak arsivi bulundu (${ARCHIVE_PATH})..."
    rm -rf "${BUILD_TMP_DIR}"
    mkdir -p "${BUILD_TMP_DIR}"
    tar -xzf "${ARCHIVE_PATH}" -C "${BUILD_TMP_DIR}"
    install_from_rust_source "${BUILD_TMP_DIR}"
  elif [ -f "${BRIDGE_SRC_DIR}/Cargo.toml" ]; then
    echo "[3/5] Yerel Rust kaynagindan derleniyor..."
    install_from_rust_source "${BRIDGE_SRC_DIR}"
  else
    echo "HATA: agy-bridge kaynak arsivi bulunamadi (${SHARED_DIR}/agy-bridge-src.tgz)."
    exit 1
  fi
fi

# 4. Kolay baslatma komutu (`agy-start`) olustur ve kopruyu baslat
DEFAULT_BRIDGE_BIND="0.0.0.0"
if [ "${IS_TERMUX}" -eq 1 ]; then
  # Termux dogrudan Android ag namespace'inde calistigi icin yalnizca loopback (127.0.0.1) yeterlidir
  DEFAULT_BRIDGE_BIND="127.0.0.1"
fi
cat > "${INSTALL_DIR}/agy-start" <<EOF
#!${BASH_BIN}
export PATH="${INSTALL_DIR}:\$HOME/.local/bin:\$PATH"
[ -f "\${HOME}/.config/agy-bridge/android-env.sh" ] && source "\${HOME}/.config/agy-bridge/android-env.sh"
export AGY_BRIDGE_CONFIG="\${HOME}/.config/agy-bridge/config.json"
PORT="\${AGY_BRIDGE_PORT:-${PORT}}"
BIND="\${AGY_BRIDGE_BIND:-${DEFAULT_BRIDGE_BIND}}"
if command -v termux-wake-lock >/dev/null 2>&1; then
  termux-wake-lock >/dev/null 2>&1 || true
fi
pkill -f "agy-bridge serve" >/dev/null 2>&1 || true
sleep 0.5
if command -v setsid >/dev/null 2>&1; then
  setsid "${INSTALL_DIR}/agy-bridge" --config "\${AGY_BRIDGE_CONFIG}" --bind "\${BIND}" --port "\${PORT}" serve </dev/null > "\${HOME}/.cache/agy-bridge.log" 2>&1 &
else
  nohup "${INSTALL_DIR}/agy-bridge" --config "\${AGY_BRIDGE_CONFIG}" --bind "\${BIND}" --port "\${PORT}" serve </dev/null > "\${HOME}/.cache/agy-bridge.log" 2>&1 &
fi
sleep 1
if curl -sf "http://127.0.0.1:\${PORT}/health" >/dev/null 2>&1; then
  echo "OK: agy-bridge 127.0.0.1:\${PORT} uzerinde calisiyor!"
else
  echo "UYARI: agy-bridge baslatilamadi. Log:"
  tail -n 20 "\${HOME}/.cache/agy-bridge.log" || true
  exit 1
fi
EOF
chmod +x "${INSTALL_DIR}/agy-start"

echo "[4/5] agy-bridge arka plan servisi baslatiliyor..."
if [ "${IS_TERMUX}" -eq 0 ] && command -v systemctl >/dev/null 2>&1 && systemctl --user status >/dev/null 2>&1; then
  mkdir -p "${SYSTEMD_USER_DIR}"
  cat > "${SYSTEMD_USER_DIR}/agy-bridge.service" <<EOF
[Unit]
Description=AgyPocket Antigravity ACP WebSocket Bridge (Android AVF)
After=network-online.target

[Service]
Type=simple
ExecStart=${INSTALL_DIR}/agy-bridge --config ${AGY_BRIDGE_CONFIG} --port ${PORT} serve
Restart=always
RestartSec=2
Environment=RUST_LOG=info
EnvironmentFile=-%h/.config/agy-bridge/android-env.sh
Environment=PATH=${INSTALL_DIR}:${HOME}/.local/bin:${HOME}/.cargo/bin:/usr/local/bin:/usr/bin:/bin

[Install]
WantedBy=default.target
EOF
  systemctl --user daemon-reload
  systemctl --user enable --now agy-bridge.service
  systemctl --user restart agy-bridge.service
  echo "  -> systemd --user servisi aktif!"
else
  "${INSTALL_DIR}/agy-start"
fi

# 5. Opsiyonel: Cihaz ustu Android SDK + ARM64 aapt2 + Self-ADB kurulumu
if [ "${WITH_ANDROID_SDK}" -eq 1 ]; then
  for sdk_script in "${SHARED_DIR}/agy-android-sdk.sh" "${SCRIPT_DIR}/install-android-sdk.sh" "/sdcard/Download/agy-android-sdk.sh" "/mnt/shared/agy-android-sdk.sh"; do
    if [ -f "${sdk_script}" ]; then
      bash "${sdk_script}"
      break
    fi
  done
fi

# 6. 6-haneli eslestirme kodu + QR + URI yazdir
echo "[5/5] Eslestirme kodu hazirlaniyor..."
"${INSTALL_DIR}/agy-bridge" --config "${AGY_BRIDGE_CONFIG}" pair

echo ""
if [ "${IS_TERMUX}" -eq 1 ]; then
  echo "ONEMLI (Xiaomi / Termux):"
  echo "  1) Ilk seferde Google girisi icin simdi 'agy' yazip oturum acin (sonra Ctrl+D Ctrl+D ile cikin)."
  echo "  2) Termux bildirimindeki 'Acquire wakelock' acik kalsin; kopru kapanirsa tek komutla"
  echo "     yeniden baslatmak icin 'agy-start' yazmaniz yeterlidir."
  echo "  3) AgyPocket uygulamasinda 6-haneli kodu girin (zaten eslestiyseniz otomatik baglanir)."
else
  echo "SON 2 KISA ADIM (AVF):"
  echo "  1) Linux Terminal -> Ayarlar -> Port Control -> ${PORT} portunu ACIN."
  echo "  2) AgyPocket uygulamasina donup yukaridaki 6-HANELI KODU yazin!"
fi
