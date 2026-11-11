#!/bin/bash
# pre-commit-gate — 提交前门禁：按改动范围分派 docs-lint（docs/）与 gradle 门禁（仓根原生工程）。
# 阶段 3 切换：Flutter（lib/ + arch-guard）已退役，Kotlin 侧门禁 = gradle 编译与单测。
#
# toolbox-script
# format: v1
# name: pre-commit-gate
# summary: 提交前门禁：按改动范围分派 docs-lint（docs/）与 gradle 门禁（app/core/版本源），任一 FAIL 拒绝提交
# trigger: pre-commit
# after: docs-lint
# cat: test
# alias: pcg
# platform: unix
# self-test: --self-test

set -u
ROOT=''; DOC_TOUCHED=0; NATIVE_TOUCHED=0; KT_TOUCHED=0; SELF_TEST=0; JSON_ONLY=0

usage() {
  cat <<'EOF'
用法: pre-commit-gate.sh [选项]      （toolbox run pre-commit-gate [选项] 等价）
  提交前门禁：git 取暂存区改动，涉及 docs/ 跑 docs-lint，涉及 .kt 跑 arch-guard
  （K1-K6 正则护栏），涉及原生工程（app/ core/ gradle 文件与版本源）跑 gradle
  编译与内核单测；任一 FAIL → exit 1 拒绝提交（规则本身在各自工具内，本脚本只做分派与聚合）。
选项:
  --root <目录>  指定仓库根（默认 git 顶层 / 当前目录）
  --json         只输出一行 JSON 结论（供 AI/钩子判定，不打印明细）
  --self-test    金丝雀自测：证明能抓到坏样本（gradlew 桩，离线可跑）
  -h | --help    显示本帮助
退出码: 0=通过 1=检查未通过 2=自身故障
EOF
  exit 0
}

json_out() { # $1=status $2=severity $3=message $4=remedy(可空)；只打印，退出码由调用方 return
  if [ -n "${4:-}" ]; then
    printf '{"status":"%s","severity":"%s","message":"%s","remedy":"%s"}\n' "$1" "$2" "$3" "$4"
  else
    printf '{"status":"%s","severity":"%s","message":"%s"}\n' "$1" "$2" "$3"
  fi
}

# --json 硬契约：stdout 必须只有一行 JSON——进度/跳过提示一律改走 stderr。
log() {
  if [ "$JSON_ONLY" -eq 1 ]; then echo "$@" >&2; else echo "$@"; fi
}

detect_touched() {
  # 暂存区有内容按暂存区，否则按工作区相对 HEAD（覆盖 git add -A 前的 pre-commit 直跑）
  # 原生工程 = 仓根 app/ core/ gradle 文件与版本源（阶段 3：native/ 子目录布局已退役）。
  local paths="app core version.properties settings.gradle.kts build.gradle.kts gradle gradlew gradle.properties"
  if git -C "$ROOT" diff --cached --quiet 2>/dev/null; then
    DOC_TOUCHED=$(git -C "$ROOT" diff --name-only HEAD -- docs | wc -l)
    NATIVE_TOUCHED=$(git -C "$ROOT" diff --name-only HEAD -- $paths | wc -l)
    KT_TOUCHED=$(git -C "$ROOT" diff --name-only HEAD -- '*.kt' | wc -l)
  else
    DOC_TOUCHED=$(git -C "$ROOT" diff --cached --name-only -- docs | wc -l)
    NATIVE_TOUCHED=$(git -C "$ROOT" diff --cached --name-only -- $paths | wc -l)
    KT_TOUCHED=$(git -C "$ROOT" diff --cached --name-only -- '*.kt' | wc -l)
  fi
  return 0
}

run() {
  command -v git >/dev/null 2>&1 || { echo "FAIL 自身故障: git 不可用"; return 2; }
  [ -d "$ROOT/.git" ] || { echo "FAIL 自身故障: $ROOT 不是 git 仓库"; return 2; }
  detect_touched
  local rc=0 agg=0
  if [ "$KT_TOUCHED" -gt 0 ] && [ -f "$ROOT/scripts/agent-tools/arch-guard.sh" ]; then
    log "==> pre-commit-gate: .kt 有改动，跑 arch-guard（K1-K6 正则护栏）"
    if [ "$JSON_ONLY" -eq 1 ]; then
      bash "$ROOT/scripts/agent-tools/arch-guard.sh" --root "$ROOT" --json >&2 || { rc=1; agg=$((agg+1)); }
    else
      bash "$ROOT/scripts/agent-tools/arch-guard.sh" --root "$ROOT" || { rc=1; agg=$((agg+1)); }
    fi
  fi
  if [ "$DOC_TOUCHED" -gt 0 ]; then
    log "==> pre-commit-gate: docs/ 有改动，跑 docs-lint（全局池）"
    if command -v toolbox >/dev/null 2>&1; then
      ( cd "$ROOT" && toolbox run docs-lint ) >/dev/null 2>&1 || { rc=1; agg=$((agg+1)); }
    else
      log "⚠ toolbox 不可用，docs-lint 跳过（fail-open）"
    fi
  fi
  if [ "$NATIVE_TOUCHED" -gt 0 ]; then
    log "==> pre-commit-gate: 原生工程有改动，跑 gradle 门禁（:app:compileDebugKotlin :core:test）"
    if [ -x "$ROOT/gradlew" ] && { [ -n "${ANDROID_HOME:-}" ] || [ -d "${HOME:-}/android-sdk" ] || grep -q '^sdk.dir=' "$ROOT/local.properties" 2>/dev/null; }; then
      if [ "$JSON_ONLY" -eq 1 ]; then
        # --json 硬契约：stdout 只留一行 JSON，gradle 进度全部让道 stderr。
        ( cd "$ROOT" && ./gradlew :app:compileDebugKotlin :core:test --console=plain >&2 ) || { rc=1; agg=$((agg+1)); }
      else
        ( cd "$ROOT" && ./gradlew :app:compileDebugKotlin :core:test --console=plain ) || { rc=1; agg=$((agg+1)); }
      fi
    else
      log "⚠ gradlew 或 Android SDK 不可用，gradle 门禁跳过（fail-open）"
    fi
  fi
  if [ "$rc" -eq 0 ]; then
    if [ "$JSON_ONLY" -eq 1 ]; then
      json_out "OK" "info" "pre-commit门禁通过" ""
      return 0
    fi
    echo "OK: pre-commit 门禁通过（docs 改动=$DOC_TOUCHED native 改动=$NATIVE_TOUCHED）"
    return 0
  fi
  if [ "$JSON_ONLY" -eq 1 ]; then
    json_out "FAIL" "error" "pre-commit门禁: $agg 项未过（docs=$DOC_TOUCHED native=$NATIVE_TOUCHED）" "裸跑对应工具看明细"
    return 1
  fi
  echo "FAIL: $agg 项门禁未过，禁止提交"
  echo "[remedy] 裸跑对应工具看逐条明细"
  return 1
}

self_test() {
  # 金丝雀：用 gradlew 桩（exit 1 / exit 0）验证分派与聚合，无需真 gradle 离线可跑。
  local tmp bad_rc good_rc
  tmp=$(mktemp -d) || return 2
  (
    cd "$tmp" && git init -q .
    git -c user.email=t@t -c user.name=t commit -qm init --allow-empty
    printf '#!/bin/sh\nexit 1\n' > gradlew && chmod +x gradlew
    echo 'broken' > app-placeholder.txt
    mkdir -p app && echo 'x' > app/staged.kt
    git add -A
  )
  sh "$0" --root "$tmp" >/dev/null 2>&1
  bad_rc=$?
  ( cd "$tmp" && printf '#!/bin/sh\nexit 0\n' > gradlew && chmod +x gradlew && git add -A )
  sh "$0" --root "$tmp" >/dev/null 2>&1
  good_rc=$?
  rm -rf "$tmp"
  if [ "$bad_rc" -eq 1 ] && [ "$good_rc" -eq 0 ]; then
    echo "self-test PASS: 坏样本被拦(exit 1)、净样本放行(exit 0)"
    return 0
  fi
  echo "FAIL self-test: bad_rc=$bad_rc good_rc=$good_rc（预期 1/0）"
  return 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --root) ROOT="${2:-}"; shift 2 ;;
    --json) JSON_ONLY=1; shift ;;
    --self-test) SELF_TEST=1; break ;;
    -h|--help) usage ;;
    *) echo "未知参数: $1"; usage ;;
  esac
done

ROOT="${ROOT:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
if [ "$SELF_TEST" -eq 1 ]; then self_test; exit $?; fi
run
exit $?
