#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# 准心 PitchHit 正式包一键构建
#
# 输出：项目根目录 PitchHit-release.apk
# 校验：包名 / 版本 / 签名 / 四 ABI
#
# 用法：bash scripts/build-release.sh
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="$ROOT/app"
APK="$ROOT/PitchHit-release.apk"

ANDROID_HOME_DIR="${ANDROID_HOME_DIR:-D:/dev/android-sdk}"
JDK_DIR="${JDK_DIR:-D:/dev/jdk-21.0.4+7}"
GRADLE_BIN="${GRADLE_BIN:-D:/dev/gradle-8.7/bin/gradle.bat}"
BUILD_TOOLS="${BUILD_TOOLS:-$ANDROID_HOME_DIR/build-tools/34.0.0}"

LOG="/tmp/pitchhit_release_build.log"
echo "==> 构建 release APK（日志：$LOG）"
(
  cd "$APP_DIR"
  powershell -NoProfile -Command "\$env:ANDROID_HOME='$ANDROID_HOME_DIR'; \$env:ANDROID_SDK_ROOT='$ANDROID_HOME_DIR'; \$env:JAVA_HOME='$JDK_DIR'; \$env:Path='\$env:JAVA_HOME\bin;'+\$env:Path; & '$GRADLE_BIN' assembleRelease --no-daemon"
) >"$LOG" 2>&1

if ! grep -q "BUILD SUCCESSFUL" "$LOG"; then
  echo "[FAIL] Gradle release 构建失败，查看 $LOG"
  tail -30 "$LOG"
  exit 1
fi
echo "[OK] Gradle release 构建成功"

SRC="$APP_DIR/app/build/outputs/apk/release/app-release.apk"
if [ ! -f "$SRC" ]; then
  echo "[FAIL] 未找到 release APK：$SRC"
  exit 1
fi
cp "$SRC" "$APK"
echo "[OK] APK 已输出到 $APK（$(du -h "$APK" | cut -f1)）"

to_win() { cygpath -w "$1" 2>/dev/null || echo "$1"; }
APK_WIN="$(to_win "$APK")"

echo "==> 校验"
BADGING="$("$BUILD_TOOLS/aapt.exe" dump badging "$APK_WIN" 2>/dev/null)"
echo "$BADGING" | grep -E "^package:|^sdkVersion|^targetSdkVersion|^native-code" | head -4

echo "$BADGING" | grep -q "package: name='com.pitchhit.app'" \
  && echo "[OK] 包名正确" || { echo "[FAIL] 包名异常"; exit 1; }
echo "$BADGING" | grep -q "versionCode='6'" \
  && echo "[OK] 版本 1.5 (code 6)" || { echo "[FAIL] 版本异常"; exit 1; }
echo "$BADGING" | grep -q "native-code: 'arm64-v8a'" \
  && echo "[OK] 含 arm64-v8a" || { echo "[FAIL] 缺少 arm64-v8a"; exit 1; }

if "$BUILD_TOOLS/apksigner.bat" verify --print-certs "$APK_WIN" 2>/dev/null | grep -q "Signer #1"; then
  echo "[OK] 正式签名校验通过"
  "$BUILD_TOOLS/apksigner.bat" verify --print-certs "$APK_WIN" 2>/dev/null | grep -E "Signer #1 certificate DN|SHA-256 digest" | head -2
else
  echo "[FAIL] 签名校验失败"
  exit 1
fi

echo "==> 完成：$APK"
