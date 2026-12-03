#!/usr/bin/env bash
set -euo pipefail

# Pinned upstream PojavLauncher (GPL-3.0) commit and ZalithLauncher2 MobileGlues (LGPL-2.1) AAR
POJAV_COMMIT="b12ad048157b3aa255d078c235dd4571e1900309"
POJAV_TARBALL_URL="https://github.com/PojavLauncherTeam/PojavLauncher/archive/${POJAV_COMMIT}.tar.gz"
MOBILEGLUES_AAR_URL="https://github.com/ZalithLauncher/ZalithLauncher2/raw/main/ZalithLauncher/libs/MobileGlues-release.aar"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
JNILIBS_DIR="${ROOT_DIR}/android/app/src/main/jniLibs/arm64-v8a"
ASSETS_DIR="${ROOT_DIR}/android/app/src/main/assets"
TMP_WORK="$(mktemp -d)"
trap 'rm -rf "$TMP_WORK"' EXIT

mkdir -p "$JNILIBS_DIR" "$ASSETS_DIR"

echo "[1/3] Fetching PojavLauncher (${POJAV_COMMIT}) arm64-v8a jniLibs and components..."
curl -fsSL "$POJAV_TARBALL_URL" -o "${TMP_WORK}/pojav.tar.gz"
tar -xzf "${TMP_WORK}/pojav.tar.gz" -C "${TMP_WORK}" \
  "PojavLauncher-${POJAV_COMMIT}/app_pojavlauncher/src/main/jniLibs/arm64-v8a" \
  "PojavLauncher-${POJAV_COMMIT}/app_pojavlauncher/src/main/assets/components" \
  "PojavLauncher-${POJAV_COMMIT}/app_pojavlauncher/src/main/assets/resolv.conf"

POJAV_SRC="${TMP_WORK}/PojavLauncher-${POJAV_COMMIT}/app_pojavlauncher/src/main"
cp -f "${POJAV_SRC}/jniLibs/arm64-v8a/"*.so "${JNILIBS_DIR}/"
rm -rf "${ASSETS_DIR}/components"
cp -r "${POJAV_SRC}/assets/components" "${ASSETS_DIR}/components"
cp -f "${POJAV_SRC}/assets/resolv.conf" "${ASSETS_DIR}/resolv.conf"

echo "[2/3] Fetching MobileGlues arm64-v8a renderer (libmobileglues.so)..."
curl -fsSL "$MOBILEGLUES_AAR_URL" -o "${TMP_WORK}/mobileglues.aar"
unzip -o -j "${TMP_WORK}/mobileglues.aar" "jni/arm64-v8a/libmobileglues.so" -d "${JNILIBS_DIR}"
mkdir -p "${ASSETS_DIR}/licenses"
unzip -o -j "${TMP_WORK}/mobileglues.aar" "assets/licenses/*" -d "${ASSETS_DIR}/licenses" || true

echo "[3/3] Verifying bundled native libraries & assets..."
for req in \
  "${JNILIBS_DIR}/libOSMesa.so" \
  "${JNILIBS_DIR}/libgl4es_114.so" \
  "${JNILIBS_DIR}/libvulkan_freedreno.so" \
  "${JNILIBS_DIR}/libmobileglues.so" \
  "${JNILIBS_DIR}/libopenal.so" \
  "${JNILIBS_DIR}/libfreetype.so" \
  "${ASSETS_DIR}/components/lwjgl3/lwjgl-glfw-classes.jar" \
  "${ASSETS_DIR}/components/caciocavallo17" \
  "${ASSETS_DIR}/resolv.conf"; do
  if [ ! -e "$req" ]; then
    echo "ERROR: missing required runtime artifact: $req" >&2
    exit 1
  fi
done

ls -lh "${JNILIBS_DIR}"
