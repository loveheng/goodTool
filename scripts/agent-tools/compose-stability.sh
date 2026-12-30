#!/usr/bin/env bash
# Compose Compiler 稳定性报告：生成（裸跑）+ 阈值断言（--json 快速预检）。
# 规则正文 = docs/project/coding-standards.md §10（S2-3 第四道机械门禁）；本脚本只镜像。
#
# toolbox-script
# format: v1
# name: compose-stability
# summary: Compose Compiler 稳定性报告生成与阈值断言（第四道机械门禁）
# trigger: manual
# platform: unix
# cat: test
# alias: cstab
# self-test: --self-test

set -eu
ROOT="${ROOT:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
BASE="$ROOT/app/build/compose-metrics"
METRICS="$BASE/metrics/debug/app-module.json"
REPORTS="$BASE/reports"
CONF="$ROOT/app/compose-stability.conf"
GRADLE="$ROOT/app/build.gradle.kts"

# S2-3 基线（2026-11-11，Kotlin 2.4.0 + StrongSkipping + stability conf，含 L3 原语层）：
#   skippableComposables=217 / knownUnstableArguments=14 / restartableComposables=335。
# 只减不增口径：skippable 不得低于基线，unstable 不得高于基线；UI 增长时按实测上调基线并留痕。
# 复核（2026-12-31 用户拍板）：走查期 UI 增长按实测上调——skippable=278 / unstable=20 / restartable=426；
#   unstable 增量来自新增 Port/ViewModel 装配注入对象（口径见 docs/project/compose-stability.md，禁止声明 stable）。
MIN_SKIPPABLE=278
MAX_UNSTABLE=20
MSG=""

usage() {
  cat <<'EOF'
用法: compose-stability.sh [选项]
  裸跑（无参数）  = 任务本体：跑 gradle 生成 Compose Compiler 报告，再按阈值断言。
  --json          = 快速预检：不重跑编译，只读已有报告并给一行 JSON 契约结论。
  --self-test     = 金丝雀自检：坏指标必须被拦、好指标必须通过。
  --help          = 本帮助。
环境变量: ROOT 指定仓库根（默认 git 顶层）。
退出码: 0=通过 1=指标越界/报告缺失 2=自身故障。
报告产物: app/build/compose-metrics/{metrics,reports}（gitignore，不入库）。
EOF
}

json_out() { # $1=status $2=severity $3=message $4=remedy
  if [ -n "${4:-}" ]; then
    printf '{"status":"%s","severity":"%s","message":"%s","remedy":"%s"}\n' "$1" "$2" "$3" "$4"
  else
    printf '{"status":"%s","severity":"%s","message":"%s"}\n' "$1" "$2" "$3"
  fi
}

# 取 JSON 中某整数指标；缺失或非数字返回空（由调用方判为自身故障）。
metric() { # $1=文件 $2=键
  sed -n "s/.*\"$2\"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p" "$1" | head -n 1
}

check_metrics() { # $1=module.json；返回 0 通过 / 1 越界 / 2 自身故障，结论写 MSG
  local f="$1" skip unstable restart
  [ -f "$f" ] || { MSG="报告缺失：$f；裸跑本工具生成"; return 2; }
  skip=$(metric "$f" skippableComposables)
  unstable=$(metric "$f" knownUnstableArguments)
  restart=$(metric "$f" restartableComposables)
  if [ -z "$skip" ] || [ -z "$unstable" ] || [ -z "$restart" ]; then
    MSG="报告字段缺失或格式异常：$f"; return 2
  fi
  if [ "$skip" -lt "$MIN_SKIPPABLE" ] || [ "$unstable" -gt "$MAX_UNSTABLE" ]; then
    MSG="Compose 稳定性退化：skippable=$skip（基线 $MIN_SKIPPABLE），unstable=$unstable（上限 $MAX_UNSTABLE），restartable=$restart"
    return 1
  fi
  MSG="Compose 稳定性达标：skippable=$skip，unstable=$unstable，restartable=$restart"
  return 0
}

generate() {
  [ -x "$ROOT/gradlew" ] || { MSG="gradlew 不可执行：$ROOT"; return 2; }
  [ -f "$CONF" ] || { MSG="稳定性声明文件缺失：$CONF"; return 2; }
  grep -q 'composeReports' "$GRADLE" || { MSG="build.gradle.kts 未配置 composeReports 报告开关"; return 2; }
  echo "==> 生成 Compose Compiler 报告（:app:compileDebugKotlin -PcomposeReports=true）"
  ( cd "$ROOT" && ./gradlew :app:compileDebugKotlin -PcomposeReports=true --rerun-tasks -q ) || {
    MSG="gradle 编译失败，报告未生成"; return 2;
  }
  [ -f "$METRICS" ] && [ -f "$REPORTS/app-composables.txt" ] && [ -f "$REPORTS/app-classes.txt" ] || {
    MSG="报告产物不齐（需 module.json / app-composables.txt / app-classes.txt）"; return 2;
  }
  return 0
}

self_test() {
  local tmp rc=0
  tmp=$(mktemp -d) || return 2
  cat > "$tmp/bad.json" <<'JSON'
{ "skippableComposables": 100, "knownUnstableArguments": 99, "restartableComposables": 334 }
JSON
  cat > "$tmp/good.json" <<'JSON'
{ "skippableComposables": 217, "knownUnstableArguments": 14, "restartableComposables": 335 }
JSON
  printf '{}\n' > "$tmp/broken.json"

  if check_metrics "$tmp/bad.json"; then
    echo "  ✗ 坏样本（skippable 退化 + unstable 超标）漏抓"; rc=1
  else
    echo "  ✓ 坏样本被拦：$MSG"
  fi
  if check_metrics "$tmp/good.json"; then
    echo "  ✓ 好样本通过：$MSG"
  else
    echo "  ✗ 好样本被误拦：$MSG"; rc=1
  fi
  local broken_rc=0
  check_metrics "$tmp/broken.json" >/dev/null 2>&1 || broken_rc=$?
  if [ "$broken_rc" -eq 2 ]; then
    echo "  ✓ 字段缺失判为自身故障"
  else
    echo "  ✗ 字段缺失未被识别"; rc=1
  fi
  rm -rf "$tmp"
  if [ "$rc" -eq 0 ]; then echo "self-test PASS: 坏指标全被拦、好指标放行"; else echo "FAIL self-test"; fi
  return "$rc"
}

case "${1-}" in
  --self-test) self_test; exit $? ;;
  --help|-h) usage; exit 0 ;;
  --json)
    check_rc=0
    check_metrics "$METRICS" || check_rc=$?
    if [ "$check_rc" -eq 0 ]; then
      json_out "OK" "info" "$MSG" ""
      exit 0
    elif [ "$check_rc" -eq 2 ]; then
      json_out "FAIL" "error" "$MSG" "裸跑 toolbox run compose-stability 生成报告"
      exit 1
    else
      json_out "FAIL" "error" "$MSG" "修不稳定参数或更新 compose-stability.conf 声明"
      exit 1
    fi
    ;;
  "")
    if generate && check_metrics "$METRICS"; then
      echo "OK: $MSG"
      exit 0
    else
      echo "FAIL: $MSG"
      echo "[remedy] 修不稳定参数（app/compose-stability.conf 声明不可变类型）或复核基线"
      exit 1
    fi
    ;;
  *) usage; exit 2 ;;
esac
