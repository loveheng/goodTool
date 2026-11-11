#!/bin/bash
# arch-guard — Kotlin 正则护栏 K1–K6（规则正文 = docs/project/coding-standards.md §3.4，本脚本只镜像不立法）。
#
# toolbox-script
# format: v1
# name: arch-guard
# summary: K1 UI不触KV/传输 K2 禁裸dp/sp K3 禁裸Thread/GlobalScope/Handler K4 Composable不持Context K5 只读状态外露 K6 端口签名不变；逐条报 文件:行号
# trigger: pre-commit
# after: pre-commit-gate
# cat: test
# alias: ag
# platform: unix
# self-test: --self-test

set -u
ROOT=''; ALL=0; JSON_ONLY=0; SELF_TEST=0
SELF_BASELINE=''
# 基线路径在 cd "$ROOT" 之前解析成绝对路径，避免 --root 跨目录调用时相对路径失效。
SELF_DIR="$(cd "$(dirname "$0")" && pwd)"
VIOLATIONS=0

usage() {
  cat <<'EOF'
用法: arch-guard.sh [选项]      （toolbox run arch-guard [选项] 等价）
  Kotlin 正则护栏 K1–K6（docs/project/coding-standards.md §3.4）：
  K1 UI 不触达 KV/传输｜K2 禁裸 dp/sp 魔数｜K3 禁裸 Thread/GlobalScope/Handler
  K4 Composable 不持 Context｜K5 只读状态外露｜K6 端口签名不变（基线 diff）
  默认只扫 git 改动 .kt（暂存区优先，否则工作区 vs HEAD）；行内 `// arch-guard: allow K<n> <理由>` 逐行抑制。
选项:
  --root <目录>  指定仓库根（默认 git 顶层 / 当前目录）
  --all          全仓扫描（含存量债：K2 存量裸 dp/sp 会报，仅供盘点）
  --json         只输出一行 JSON 结论（stdout 硬契约，明细走 stderr）
  --self-test    金丝雀自测：K1–K6 各注入坏样本，证明能抓到坏（离线）
  -h | --help    显示本帮助
退出码: 0=通过 1=护栏未通过 2=自身故障
EOF
  exit 0
}

json_out() { printf '{"status":"%s","severity":"%s","message":"%s","remedy":"%s"}\n' "$1" "$2" "$3" "$4"; }
log() { if [ "$JSON_ONLY" -eq 1 ]; then echo "$@" >&2; else echo "$@"; fi; }
report() { VIOLATIONS=$((VIOLATIONS+1)); }
allowed() { printf '%s' "$1" | grep -q 'arch-guard: allow K'"$2"; }

changed_kt() {
  if git -C "$ROOT" diff --cached --quiet 2>/dev/null; then
    git -C "$ROOT" diff --name-only HEAD -- '*.kt' 2>/dev/null
  else
    git -C "$ROOT" diff --cached --name-only -- '*.kt' 2>/dev/null
  fi
}

check_line() { # $1=规则号 $2=文件(展示) $3=行号 $4=行内容
  # 注释行不参与护栏判定（K3 注释里提到 Handler( 曾误报）。
  local trimmed
  trimmed=$(printf '%s' "$4" | sed 's/^[[:space:]]*//')
  case "$trimmed" in '//'*|'/*'*|'*'*) return 0 ;; esac
  if ! allowed "$4" "$1"; then
    log "K$1 $2:$3: $trimmed"
    report
  fi
}

run_guard() {
  cd "$ROOT" || { log "FAIL 自身故障: 进不去 $ROOT"; return 2; }
  local baseline="${SELF_BASELINE:-$SELF_DIR/port-signatures.txt}"
  [ -f "$baseline" ] || { log "FAIL 自身故障: K6 基线缺失 $baseline"; return 2; }

  local files=()
  if [ "$ALL" -eq 1 ]; then
    mapfile -t files < <(find app/src core/src -name '*.kt' 2>/dev/null)
  else
    mapfile -t files < <(changed_kt)
  fi

  local f
  for f in "${files[@]}"; do
    [ -f "$f" ] || continue
    # K6 端口签名对账（整文件）
    case "$f" in */core/ports/*.kt)
      local cur base
      cur=$(grep -E '^[[:space:]]*(suspend )?fun [a-zA-Z]' "$f" | sed 's/[[:space:]]*\/\/.*//;s/[[:space:]]\+/ /g;s/^[[:space:]]*//;s/[[:space:]]*$//')
      base=$(awk -v sec="## $(basename "$f")" '
        $0 ~ sec {insec=1; next}
        insec && /^## / {insec=0}
        insec {gsub(/^[[:space:]]+|[[:space:]]+$/, ""); if (length($0)>0) print}
      ' "$baseline")
      local d
      d=$(diff <(printf '%s\n' "$cur") <(printf '%s\n' "$base") | grep -c '^[<>]')
      if [ "$d" -gt 0 ]; then
        log "K6 $f: 端口签名与冻结基线不一致（diff $d 行，再生须人工确认）"
        diff <(printf '%s\n' "$cur") <(printf '%s\n' "$base") | grep '^[<>]' | while read -r line; do log "K6   $line"; done
        report
      fi
      continue
    ;; esac

    # K1 UI 不触达 KV/传输（app 层，排除装配/适配层四文件）
    case "$f" in app/src/main/*)
      case "$(basename "$f")" in
        GoodToolsRuntime.kt|GoodToolsApp.kt|AndroidSettingsKv.kt|KeystoreSecretStore.kt) : ;;
        *)
          # 进程替换而非管道：while 留在主 shell，VIOLATIONS 计数才不会丢。
          while IFS=: read -r ln rest; do
            check_line 1 "$f" "$ln" "$rest"
          done < <(grep -nE '\b(SettingsKv|SecretStore|SimpleHttp|HttpTransport)\b' "$f")
      esac ;;
    esac
    # K2 禁裸 dp/sp（app Compose 面，令牌文件豁免）
    case "$f" in app/src/main/*)
      case "$(basename "$f")" in
        AppTheme.kt|Color.kt|Type.kt|Shape.kt) : ;;
        *)
          while IFS=: read -r ln rest; do
            check_line 2 "$f" "$ln" "$rest"
          done < <(grep -nE '\b[0-9]+(\.[0-9]+)?\.(dp|sp)\b' "$f")
      esac ;;
    esac
    # K3 禁裸 Thread/GlobalScope/Handler（全 .kt）；BackHandler 是 Compose API，不算裸 Handler。
    while IFS=: read -r ln rest; do
      check_line 3 "$f" "$ln" "$rest"
    done < <(grep -nE '(^|[^A-Za-z0-9_])(Thread\(|GlobalScope|Handler\()' "$f")
    # K4 Composable 不持 Context（@Composable 后首个 fun 签名行含 Context/Activity）
    if grep -q '@Composable' "$f"; then
      while IFS=$'\t' read -r ln rest; do
        check_line 4 "$f" "$ln" "$rest"
      done < <(awk '
        /@Composable/ { composable=1; next }
        composable==1 && /fun / {
          if ($0 ~ /(^|[^A-Za-z0-9_])(Context|Activity)([^A-Za-z0-9_]|$)/) print FNR "\t" $0
          composable=0
        }
        composable==1 && /^[[:space:]]*$/ { composable=0 }
      ' "$f")
    fi
    # K5 只读状态外露（非 private 的 MutableStateFlow 属性）
    while IFS=: read -r ln rest; do
      check_line 5 "$f" "$ln" "$rest"
    done < <(grep -nE '^[[:space:]]*(public |internal )?(val|var) [a-zA-Z0-9_]+.*MutableStateFlow' "$f" | grep -v 'private')
  done

  [ "$VIOLATIONS" -gt 0 ] && return 1
  return 0
}

self_test() {
  local tmp rc fail=0 k
  tmp=$(mktemp -d) || return 2
  mkdir -p "$tmp/app/src/main/kotlin" "$tmp/core/src/main/kotlin/com/x/core/ports"
  printf 'import com.x.mcp.SettingsKv\nval kv: SettingsKv? = null\n' > "$tmp/app/src/main/kotlin/K1Bad.kt"
  printf 'val pad = 16.dp\n' > "$tmp/app/src/main/kotlin/K2Bad.kt"
  printf 'val t = Thread(Runnable { })\n' > "$tmp/core/src/main/kotlin/K3Bad.kt"
  printf 'val h = Handler(Looper.getMainLooper())\n' > "$tmp/app/src/main/kotlin/K3HandlerBad.kt"
  printf '@Composable\nfun Bad(c: Context) { }\n' > "$tmp/app/src/main/kotlin/K4Bad.kt"
  printf 'val state = MutableStateFlow(0)\n' > "$tmp/core/src/main/kotlin/K5Bad.kt"
  printf 'class P { fun eval(x: Int): Int = x }\n' > "$tmp/core/src/main/kotlin/com/x/core/ports/CalcPort.kt"
  printf '## CalcPort.kt\n fun eval(expression: String): String = ""\n' > "$tmp/baseline.txt"
  printf 'val ok = MaterialTheme.dimens.pad\n' > "$tmp/app/src/main/kotlin/Good.kt"

  ROOT="$tmp"; SELF_BASELINE="$tmp/baseline.txt"; ALL=1; JSON_ONLY=1
  run_guard >/dev/null 2>"$tmp/stderr"; rc=$?
  for k in 1 2 3 4 5 6; do
    if grep -q "^K$k " "$tmp/stderr"; then
      log "  K$k: 坏样本被拦 ✓"
    else
      log "  K$k: 坏样本漏抓 ✗"; fail=1
    fi
  done
  rm -rf "$tmp"
  if [ "$fail" -eq 0 ]; then log "self-test PASS: K1–K6 坏样本全被拦"; return 0; fi
  log "FAIL self-test: 存在漏抓规则"
  return 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --root) ROOT="${2:-}"; shift 2 ;;
    --all) ALL=1; shift ;;
    --json) JSON_ONLY=1; shift ;;
    --self-test) SELF_TEST=1; break ;;
    -h|--help) usage ;;
    *) echo "未知参数: $1" >&2; usage ;;
  esac
done

ROOT="${ROOT:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}"
if [ "$SELF_TEST" -eq 1 ]; then self_test; exit $?; fi

rc=0
if [ "$JSON_ONLY" -eq 1 ]; then
  run_guard; rc=$?
else
  run_guard; rc=$?
fi
if [ "$rc" -eq 2 ]; then
  [ "$JSON_ONLY" -eq 1 ] && json_out "ERROR" "fatal" "arch-guard 自身故障" "裸跑看明细"
  exit 2
fi
if [ "$rc" -ne 0 ] || [ "$VIOLATIONS" -gt 0 ]; then
  [ "$JSON_ONLY" -eq 1 ] && json_out "FAIL" "error" "K1-K6 护栏未通过（见 stderr 明细）" "逐条修或行内 // arch-guard: allow K<n> <理由>"
  [ "$JSON_ONLY" -eq 0 ] && { echo "FAIL: K1-K6 护栏未通过（$VIOLATIONS 条）"; echo "[remedy] 逐条修或行内 // arch-guard: allow K<n> <理由>"; }
  exit 1
fi
[ "$JSON_ONLY" -eq 1 ] && json_out "OK" "info" "K1-K6 护栏通过" ""
[ "$JSON_ONLY" -eq 0 ] && echo "OK: K1-K6 护栏通过"
exit 0
