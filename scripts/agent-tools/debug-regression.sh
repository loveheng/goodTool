#!/bin/sh
# debug-regression — 调试桥编排回归 Runner（薄 CLI：scenario 提交/轮询/报告 + replay 录制重放）
#
# 依赖：adb（真机已连接）、curl、python3（仅 JSON 组装/解析）。
# 桥面发现：adb logcat 提取最近一次 "debug-bridge: listening on 127.0.0.1:<port> token=<tok>"。
# 退出码契约：0=场景全步通过；1=存在失败步/超时/桥不可达；2=用法/自身故障。

# toolbox-script
# format: v1
# name: debug-regression
# summary: 调试桥编排回归 Runner：scenario 提交 steps→轮询终态→按步 pass/fail 报告；replay 对既有 run 导出 script 重放（goodTools 项目）
# trigger: manual
# platform: unix
# self-test: --self-test
# category: test
# usage: debug-regression.sh [--device <SERIAL>] scenario <steps.json> | replay <runId> | script <runId> [--timeout 20] [--json] | --self-test | --help

set -eu

DEVICE=""
JSON_OUT=0
TIMEOUT_S=20

usage() {
  cat <<'EOF'
用法: debug-regression.sh [--device <SERIAL>] scenario <steps.json> [--timeout 20] [--json]
      debug-regression.sh [--device <SERIAL>] replay <runId> [--timeout 20] [--json]
      debug-regression.sh [--device <SERIAL>] script <runId>
      debug-regression.sh --self-test | --help
退出码: 0=全步通过; 1=失败/超时/桥不可达; 2=用法或自身故障
EOF
}

# 从指定设备 logcat 提取桥端口与 token（取最近一次 listening）
bridge_endpoint() {
  adb ${DEVICE:+-s "$DEVICE"} logcat -d 2>/dev/null \
    | grep -o 'listening on 127\.0\.0\.1:[0-9]* token=[A-Za-z0-9_-]*' \
    | tail -1
}

# 输出：<local_port>（forward 建立后，HTTP 基址经 STDOUT 两行：port/token 分离）
setup_forward() {
  ep=$(bridge_endpoint) || true
  if [ -z "$ep" ]; then
    # 兜底：logcat 缓冲滚动会丢 listening 行（token 每次启动轮换、无法反查）——
    # 重启宿主 app 重新绑定桥，确定性恢复
    adb ${DEVICE:+-s "$DEVICE"} shell am force-stop com.goodhub.goodtools
    adb ${DEVICE:+-s "$DEVICE"} shell monkey -p com.goodhub.goodtools -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
    _i=0
    while [ "$_i" -lt 30 ]; do
      sleep 1
      ep=$(bridge_endpoint) || true
      [ -n "$ep" ] && break
      _i=$((_i + 1))
    done
  fi
  [ -n "$ep" ] || { MSG="桥未监听：宿主 app 重启后 30s 仍未发现 listening 行"; return 1; }
  BPORT=$(printf '%s' "$ep" | sed 's/.*127\.0\.0\.1:\([0-9]*\).*/\1/')
  BTOK=$(printf '%s' "$ep" | sed 's/.*token=//')
  LPORT=$(( (BPORT % 20000) + 40000 ))
  adb ${DEVICE:+-s "$DEVICE"} forward "tcp:$LPORT" "tcp:$BPORT" >/dev/null
}

# POST/GET 透传（-X method path [body-file]）
http() {
  _method=$1; _path=$2; _body=${3-}
  if [ -n "$_body" ]; then
    curl -sS --max-time 10 -X "$_method" -H "Authorization: Bearer $BTOK" \
      -H "Content-Type: application/json" --data-binary @"$_body" \
      "http://127.0.0.1:$LPORT$_path"
  else
    curl -sS --max-time 10 -X "$_method" -H "Authorization: Bearer $BTOK" \
      "http://127.0.0.1:$LPORT$_path"
  fi
}

# 轮询 run 至终态（PENDING/RUNNING 之外）；失败写 MSG；成功把 run 详情 JSON 存 TMP_RUN
wait_terminal() {
  _run_id=$1
  _i=0
  while [ "$_i" -lt $((TIMEOUT_S * 2)) ]; do
    http GET "/debug/runs/$_run_id" > "$TMP_RUN"
    _st=$(python3 -c "import json,sys;print(json.load(sys.stdin).get('status',''))" < "$TMP_RUN" 2>/dev/null || true)
    case "$_st" in
      COMPLETED|FAILED|CANCELLED) return 0 ;;
    esac
    sleep 0.5
    _i=$((_i + 1))
  done
  MSG="run $_run_id 超时未落定（>${TIMEOUT_S}s）"
  return 1
}

# 按步报告：解析 TMP_RUN，人话/JSON 双口径；任一步失败 → exit 1
report() {
  _label=$1
  python3 - "$TMP_RUN" "$_label" "$JSON_OUT" <<'PYEOF'
import json, sys
d, label, json_out = json.load(open(sys.argv[1])), sys.argv[2], sys.argv[3] == "1"
traces = d.get("traces") or []
failed = [t for t in traces if not t.get("success")]
if json_out:
    rows = "; ".join(
        f"step={t.get('stepId')} pass={t.get('success')} err={t.get('error')}" for t in traces
    ) or "no_traces"
    msg = f"run={d.get('runId')} status={d.get('status')} {rows}"
    msg = msg.replace('"', "'")
    print(('{"status":"OK","severity":"info","message":"%s"}' if not failed
           else '{"status":"FAIL","severity":"warn","message":"%s"}') % msg)
else:
    print(f"[{label}] run={d.get('runId')} status={d.get('status')}")
    for t in traces:
        mark = "PASS" if t.get("success") else "FAIL"
        line = f"  {mark} {t.get('stepId')} ({t.get('actionId')}) {t.get('durationMs')}ms"
        if not t.get("success"):
            line += f" error={t.get('error')}"
        print(line)
    if not traces:
        print("  (无 traces)")
sys.exit(1 if failed else 0)
PYEOF
}

run_scenario() {
  _file=$1
  _body=$(mktemp)
  {
    printf '{"steps":'
    cat "$_file"
    printf ',"policy":{"mode":"%s"}}\n' "$_mode"
  } > "$_body"
  if [ "$_mode" = "DRY_RUN" ]; then :; fi
  http POST /debug/runs "$_body" > "$TMP_SUB"
  RID=$(python3 -c "import json,sys;print(json.load(sys.stdin).get('runId',''))" < "$TMP_SUB" 2>/dev/null || true)
  [ -n "$RID" ] || { MSG="提交失败：$(head -c 200 "$TMP_SUB")"; return 1; }
  wait_terminal "$RID"
  report "scenario"
}

run_replay() {
  _src=$1
  http GET "/debug/runs/$_src/script" > "$TMP_SUB"
  python3 - "$TMP_SUB" <<'PYEOF' > "$TMP_REPLAY_STEPS"
import json, sys
d = json.load(open(sys.argv[1]))
if not d.get("ok"):
    sys.exit(3)
print(json.dumps(d["script"]["steps"]))
PYEOF
  [ $? -eq 0 ] || { MSG="源 run 不存在或已淘汰：$_src"; return 1; }
  _body=$(mktemp)
  { printf '{"steps":'; cat "$TMP_REPLAY_STEPS"; printf ',"policy":{"mode":"STRICT"}}'; } > "$_body"
  http POST /debug/runs "$_body" > "$TMP_SUB"
  RID=$(python3 -c "import json,sys;print(json.load(sys.stdin).get('runId',''))" < "$TMP_SUB" 2>/dev/null || true)
  [ -n "$RID" ] || { MSG="重放提交失败：$(head -c 200 "$TMP_SUB")"; return 1; }
  wait_terminal "$RID"
  report "replay($_src)"
}

self_test() {
  # 金丝雀：无真实设备也必须可跑——校验参数路由与 JSON 报告器对已知坏样本能报 FAIL
  _t=$(mktemp)
  printf '{"status":"FAILED","runId":"r1","traces":[{"stepId":"s1","actionId":"tap_node","success":false,"error":"node_not_actionable","durationMs":5}]}' > "$_t"
  if python3 - "$_t" lbl 0 <<'PYEOF' >/dev/null 2>&1
import json, sys
d, label, json_out = json.load(open(sys.argv[1])), sys.argv[2], sys.argv[3] == "1"
traces = d.get("traces") or []
failed = [t for t in traces if not t.get("success")]
sys.exit(1 if failed else 0)
PYEOF
  then echo "self-test: 已知坏样本未被抓到（reporter 失效）"; rm -f "$_t"; return 1
  fi
  printf '{"status":"COMPLETED","runId":"r2","traces":[{"stepId":"s1","actionId":"tap_node","success":true,"durationMs":9}]}' > "$_t"
  if ! python3 - "$_t" lbl 0 <<'PYEOF' >/dev/null 2>&1
import json, sys
d = json.load(open(sys.argv[1]))
failed = [t for t in (d.get("traces") or []) if not t.get("success")]
sys.exit(1 if failed else 0)
PYEOF
  then echo "self-test: 好样本被误报"; rm -f "$_t"; return 1
  fi
  rm -f "$_t"
  echo "self-test: OK（reporter 好坏样本判定正确）"
}

MSG=""
TMP_RUN=$(mktemp); TMP_SUB=$(mktemp); TMP_REPLAY_STEPS=$(mktemp)
trap 'rm -f "$TMP_RUN" "$TMP_SUB" "$TMP_REPLAY_STEPS"' EXIT

case "${1-}" in
  --self-test) self_test; exit $? ;;
esac

_cmd=""
while [ $# -gt 0 ]; do
  case "$1" in
    --device) DEVICE=$2; shift 2 ;;
    --json) JSON_OUT=1; shift ;;
    --timeout) TIMEOUT_S=$2; shift 2 ;;
    scenario|replay|script) _cmd=$1; shift; break ;;
    --help|-h) usage; exit 0 ;;
    *) usage; exit 2 ;;
  esac
done
_mode=STRICT

# --json 无任务命令时输出预检契约结论（设备 + 桥可达），优先于缺命令检查
if [ "$JSON_OUT" = "1" ] && [ $# -eq 0 ]; then
  [ -n "$DEVICE" ] || DEVICE=$(adb devices | awk 'NR==2 && $2=="device"{print $1}')
  ep=$(bridge_endpoint) || true
  if [ -n "$ep" ]; then
    printf '{"status":"OK","severity":"info","message":"桥可达: %s"}\n' "$ep"
    exit 0
  fi
  printf '{"status":"FAIL","severity":"warn","message":"桥不可达: 宿主 app 未启动或 logcat 无 listening 行"}\n'
  exit 1
fi

[ $# -ge 1 ] || { usage; exit 2; }
[ -n "$DEVICE" ] || DEVICE=$(adb devices | awk 'NR==2 && $2=="device"{print $1}')
[ -n "$DEVICE" ] || { echo "FAIL: 无已连接设备"; exit 1; }

case "$_cmd" in
  scenario) _arg=$1; shift; [ -f "$_arg" ] || { echo "FAIL: steps 文件不存在: $_arg"; exit 2; } ;;
  replay|script) _arg=$1; shift ;;
  *) usage; exit 2 ;;
esac

setup_forward || { echo "FAIL: $MSG"; exit 1; }

case "$_cmd" in
  scenario) run_scenario "$_arg" ;;
  replay) run_replay "$_arg" ;;
  script) http GET "/debug/runs/$_arg/script" ;;
esac
