#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# 准心 PitchHit 一键验证脚本
#
# 依次执行：
#   1. Go 引擎测试（engine/pitch 15 项 + engine/bridge 契约 12 项）
#   2. Kotlin 单元测试 + 构建 debug APK
#   3. APK 完整性校验（manifest / ABI / 签名 / bridge 类 / native 库）
#
# 用法：
#   bash scripts/verify.sh            # 全量验证
#   bash scripts/verify.sh --fast     # 跳过构建（复用现有 APK）
#
# 说明：Git Bash 下 export PATH 对 go 不生效（会落到系统 go1.25.1），
#       因此这里一律使用 go.exe 的绝对路径。
# ---------------------------------------------------------------------------
set -uo pipefail

# ---- 可覆盖的路径配置 ----
GO_BIN="${GO_BIN:-D:/dev/go1.27.5.windows-amd64/go/bin/go.exe}"
GOROOT_DIR="${GOROOT_DIR:-D:/dev/go1.27.5.windows-amd64/go}"
GOPATH_DIR="${GOPATH_DIR:-D:/dev/go1.27.5.windows-amd64/gopath}"
ANDROID_HOME_DIR="${ANDROID_HOME_DIR:-D:/dev/android-sdk}"
JDK_DIR="${JDK_DIR:-D:/dev/jdk-21.0.4+7}"
GRADLE_BIN="${GRADLE_BIN:-D:/dev/gradle-8.7/bin/gradle.bat}"
BUILD_TOOLS="${BUILD_TOOLS:-$ANDROID_HOME_DIR/build-tools/34.0.0}"
PY_BIN="${PY_BIN:-C:/Users/admin/.workbuddy/binaries/python/versions/3.13.12/python.exe}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE_DIR="$ROOT/engine"
APP_DIR="$ROOT/app"
APK="$ROOT/PitchHit-debug.apk"

FAST=0
[ "${1:-}" = "--fast" ] && FAST=1

FAILED=0
step() { printf '\n\033[1;36m==> %s\033[0m\n' "$1"; }
ok()   { printf '  \033[32m[OK] %s\033[0m\n' "$1"; }
bad()  { printf '  \033[31m[FAIL] %s\033[0m\n' "$1"; FAILED=1; }

# ---------------------------------------------------------------------------
step "1/4 Go 引擎测试"
if [ -x "$GO_BIN" ] || [ -f "$GO_BIN" ]; then
  ( cd "$ENGINE_DIR" && \
    GOROOT="$GOROOT_DIR" GOPATH="$GOPATH_DIR" GOTOOLCHAIN=local \
    "$GO_BIN" test ./... -count=1 ) && ok "Go 测试全部通过" || bad "Go 测试失败"
else
  bad "找不到 go 可执行文件：$GO_BIN"
fi

# ---------------------------------------------------------------------------
if [ "$FAST" -eq 0 ]; then
  step "2/4 Kotlin 单元测试 + 构建 APK"
  ( cd "$APP_DIR" && \
    powershell -NoProfile -Command "\$env:ANDROID_HOME='$ANDROID_HOME_DIR'; \$env:ANDROID_SDK_ROOT='$ANDROID_HOME_DIR'; \$env:JAVA_HOME='$JDK_DIR'; \$env:Path='\$env:JAVA_HOME\bin;'+\$env:Path; & '$GRADLE_BIN' testDebugUnitTest assembleDebug --no-daemon" \
    ) >/tmp/pitchhit_gradle.log 2>&1
  if grep -q "BUILD SUCCESSFUL" /tmp/pitchhit_gradle.log; then
    ok "Gradle 构建成功（日志：/tmp/pitchhit_gradle.log）"
  else
    bad "Gradle 构建失败，请查看 /tmp/pitchhit_gradle.log"
    tail -20 /tmp/pitchhit_gradle.log
  fi

  # 同步 APK 到根目录
  SRC_APK="$APP_DIR/app/build/outputs/apk/debug/app-debug.apk"
  if [ -f "$SRC_APK" ]; then
    cp "$SRC_APK" "$APK" && ok "APK 已同步到 $APK"
  fi

  # Kotlin 测试结果：必须汇总全部 test suite（每个测试类一个 XML），
  # 只读第一个文件会严重低估用例数，给出虚假的覆盖度。
  RESULT_DIR="$APP_DIR/app/build/test-results/testDebugUnitTest"
  if [ -d "$RESULT_DIR" ]; then
    # 原生 Windows Python 无法解析 Git Bash 的 /d/... 路径，必须转换
    RESULT_DIR_WIN="$(cygpath -w "$RESULT_DIR" 2>/dev/null || echo "$RESULT_DIR")"
    "$PY_BIN" - "$RESULT_DIR_WIN" <<'PY'
import sys, glob, os, re
d = sys.argv[1]
files = sorted(glob.glob(os.path.join(d, "TEST-*.xml")))
total = fails = errs = skip = 0
for p in files:
    tag = re.search(r'<testsuite[^>]*>', open(p, encoding="utf-8", errors="ignore").read(4000))
    if not tag:
        continue
    tag = tag.group(0)
    def attr(name):
        m = re.search(name + r'="(\d+)"', tag)
        return int(m.group(1)) if m else 0
    t, f, e, s = attr("tests"), attr("failures"), attr("errors"), attr("skipped")
    total += t; fails += f; errs += e; skip += s
    name = os.path.basename(p)[5:-4]
    print(f"     {name}: {t} 项" + (f"（失败 {f}）" if f else "") + (f"（错误 {e}）" if e else ""))
print(f"     合计：{total} 项，失败 {fails}，错误 {errs}，跳过 {skip}")
sys.exit(0 if (fails == 0 and errs == 0 and total > 0) else 1)
PY
    if [ $? -eq 0 ]; then
      ok "Kotlin 单元测试全部通过"
    else
      bad "Kotlin 单元测试存在失败/错误，或未发现任何用例"
    fi
  else
    bad "未找到测试结果目录：$RESULT_DIR"
  fi
else
  step "2/4 构建（--fast 跳过）"
fi

# ---------------------------------------------------------------------------
step "3/4 APK 完整性校验"
if [ ! -f "$APK" ]; then
  bad "APK 不存在：$APK"
else
  echo "     大小：$(du -h "$APK" | cut -f1)"

  AAPT="$BUILD_TOOLS/aapt.exe"
  # 原生 Windows 工具（aapt/apksigner/python）无法识别 Git Bash 的 /d/... 路径，需转换
  to_win() { cygpath -w "$1" 2>/dev/null || echo "$1"; }
  APK_WIN="$(to_win "$APK")"

  BADGING=$("$AAPT" dump badging "$APK_WIN" 2>/dev/null)
  echo "$BADGING" | grep -q "package: name='com.pitchhit.app'" && ok "包名 com.pitchhit.app" || bad "包名异常"
  echo "$BADGING" | grep -q "launchable-activity: name='com.pitchhit.app.MainActivity'" && ok "入口 MainActivity" || bad "入口 Activity 异常"
  echo "$BADGING" | grep -q "uses-permission: name='android.permission.RECORD_AUDIO'" && ok "录音权限已声明" || bad "缺少录音权限"
  echo "     $(echo "$BADGING" | grep -E "^sdkVersion|^targetSdkVersion|^native-code" | tr '\n' ' ')"
  echo "$BADGING" | grep -q "native-code: 'arm64-v8a'" && ok "包含 arm64-v8a" || bad "缺少 arm64-v8a"

  # 签名
  if "$BUILD_TOOLS/apksigner.bat" verify "$APK_WIN" >/dev/null 2>&1; then
    ok "签名校验通过"
  else
    bad "签名校验失败"
  fi

  # dex 中的 bridge 类 + native 库
  if [ -f "$PY_BIN" ]; then
  "$PY_BIN" - "$APK_WIN" <<'PY'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
dex = b"".join(z.read(n) for n in z.namelist() if n.endswith(".dex"))
print("  [OK] bridge.Bridge 类已打包" if b"Lbridge/Bridge;" in dex else "  [FAIL] 缺少 bridge.Bridge 类")
print("  [OK] go.Seq 运行时就位" if b"Lgo/Seq;" in dex else "  [FAIL] 缺少 go.Seq 运行时")
libs = [n for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")]
print(f"  [OK] native 库 {len(libs)} 个（4 ABI）" if len(libs) == 4 else f"  [FAIL] native 库数量异常：{len(libs)}")
PY
  else
    echo "  [SKIP] 未找到 Python，跳过 dex 内容检查"
  fi
fi

# ---------------------------------------------------------------------------
step "4/4 结果"
if [ "$FAILED" -eq 0 ]; then
  printf '\033[1;32m全部检查通过。\033[0m\n'
else
  printf '\033[1;31m存在失败项，见上方 ✘ 标记。\033[0m\n'
fi
exit "$FAILED"
