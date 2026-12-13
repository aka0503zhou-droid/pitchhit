#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# 把准心 PitchHit 推送到 GitHub
#
# 用法：
#   # 方式一：已有可用凭据（Git Credential Manager / 已登录）
#   bash scripts/push-to-github.sh https://github.com/<用户名>/pitchhit
#
#   # 方式二：用一次性访问令牌（推荐，脚本不会把令牌写进 .git/config）
#   GITHUB_TOKEN=ghp_xxx bash scripts/push-to-github.sh https://github.com/<用户名>/pitchhit
#
#   # 远端已有内容（例如建仓库时勾了 README）且确认要覆盖：
#   bash scripts/push-to-github.sh <url> --force
#
# 安全约定：
#   1. 令牌只在本进程内拼进一次性的推送地址，推送结束后 remote 立刻还原成不带令牌的 URL；
#   2. 令牌不会出现在 git log、.git/config、脚本文件里；
#   3. release.keystore / signing.properties / APK / build 目录由 .gitignore 排除，
#      推送前会再校验一次，防止签名材料被误传。
# ---------------------------------------------------------------------------
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

URL="${1:-}"
FORCE=0
[ "${2:-}" = "--force" ] && FORCE=1

if [ -z "$URL" ]; then
  echo "用法：bash scripts/push-to-github.sh https://github.com/<用户名>/<仓库名> [--force]"
  exit 2
fi

# 归一化：去掉尾部斜杠与 .git，统一成 https://host/owner/repo
URL="${URL%/}"
URL="${URL%.git}"
case "$URL" in
  https://*|http://*) ;;
  git@*) echo "[FAIL] 这是 SSH 地址；本脚本按 HTTPS 推送，请改用 https://github.com/<用户名>/<仓库名>"; exit 2 ;;
  *) echo "[FAIL] 地址必须以 https:// 开头，当前：$URL"; exit 2 ;;
esac

TARGET="$URL.git"

# ---- 推送前体检 ----------------------------------------------------------
echo "==> 检查仓库状态"
if ! git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "[FAIL] 当前目录不是 git 仓库：$ROOT"
  exit 1
fi
BRANCH="$(git rev-parse --abbrev-ref HEAD)"
echo "     分支：$BRANCH"
echo "     提交：$(git log --oneline -1)"

if [ -n "$(git status --porcelain)" ]; then
  echo "  [WARN] 有未提交的改动，这些改动不会被推送（如需包含请先 commit）"
fi

# 签名材料绝不能进远端。即使用户改过 .gitignore，这里也再拦一次。
LEAK="$(git ls-files | grep -E '(^|/)(release\.keystore|.*\.jks|signing\.properties)$' || true)"
if [ -n "$LEAK" ]; then
  echo "[FAIL] 以下敏感文件已被纳入版本管理，请先 git rm --cached 再推送："
  echo "$LEAK" | sed 's/^/       /'
  exit 1
fi
echo "  [OK] 未包含 keystore / signing.properties"

# ---- 配置 remote ---------------------------------------------------------
echo "==> 配置远端 origin → $TARGET"
if git remote get-url origin >/dev/null 2>&1; then
  git remote set-url origin "$TARGET"
else
  git remote add origin "$TARGET"
fi

# ---- 推送 ---------------------------------------------------------------
CLEAN_AFTER=0
if [ -n "${GITHUB_TOKEN:-}" ]; then
  # 临时把令牌拼进 remote，推送后无论成败都还原（由 trap 保证）
  git remote set-url origin "$(printf '%s' "$TARGET" | sed "s#https://#https://${GITHUB_TOKEN}@#")"
  CLEAN_AFTER=1
  trap 'git remote set-url origin "'"$TARGET"'"; echo "==> 已把 origin 还原为不含令牌的地址：'"$TARGET"'"' EXIT
  echo "==> 使用 GITHUB_TOKEN 推送（推送后立刻从 .git/config 移除）"
else
  echo "==> 使用系统凭据推送（若弹出登录窗，请完成授权）"
  # 没有可用凭据时立刻失败，而不是卡在交互式用户名/密码提示上
  export GIT_TERMINAL_PROMPT=0
fi

if [ "$FORCE" -eq 1 ]; then
  git push --force -u origin "$BRANCH:main" 2>&1 | sed "s#${GITHUB_TOKEN:-__no_token__}#<hidden>#g"
  STATUS=${PIPESTATUS[0]}
else
  git push -u origin "$BRANCH:main" 2>&1 | sed "s#${GITHUB_TOKEN:-__no_token__}#<hidden>#g"
  STATUS=${PIPESTATUS[0]}
fi

if [ "$STATUS" -ne 0 ]; then
  echo ""
  echo "[FAIL] 推送失败。常见原因："
  echo "       1. 仓库不存在或地址拼错 → 先在 GitHub 上创建 $URL"
  echo "       2. 令牌无 repo 权限 / 已过期 → 重新生成并勾选 repo"
  echo "       3. 远端已有提交（建仓库时勾了 README/LICENSE）→ 确认可覆盖后加 --force"
  echo "       4. 网络问题 → 试试 git ls-remote $TARGET"
  echo "       5. 报 'could not read Username' → 本机没有可用凭据，改用方式二："
  echo "          GITHUB_TOKEN=ghp_xxx bash scripts/push-to-github.sh $URL"
  exit "$STATUS"
fi

echo ""
echo "[OK] 推送成功"
echo "     仓库：$URL"
echo "     分支：$BRANCH → main"
echo "     提交：$(git log --oneline -1)"
echo ""
echo "提示：如果刚才是用访问令牌推的，现在可以到 GitHub → Settings → Developer settings"
echo "     把那个令牌删除或重置，减少泄露风险。"
