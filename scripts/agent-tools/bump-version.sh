#!/bin/bash
# bump-version — version.properties 版本号更新脚本（阶段 3 切换：version.properties 即唯一版本源）
#
# toolbox-script
# format: v1
# name: bump-version
# summary: 更新 version.properties 版本：bump 版本段/仅加 build 号/--set 显式；自动探测设备已装版本，降级风险时自动追平 build 号
# trigger: manual
# platform: unix
# cat: build
# alias: bump

set -euo pipefail

MODE=""        # major|minor|patch|build(仅加 build 号)
SET_SPEC=""    # 显式 x.y.z+w
DRY_RUN=0
VERSION_FILE=""  # 留空则自仓库根 version.properties 解析
PKG="com.goodhub.goodtools"   # applicationId（设备探测用）
ABI_OFFSET=0              # 整包发布：versionCode = build 号 + ABI_OFFSET（拆分包才非 0）
SKIP_DEVICE=0
GUARD=0

usage() {
  cat <<'EOF'
用法: bump-version.sh [选项]        （toolbox run bump-version [选项] 等价）
作用: 修改 <repo>/version.properties 的 versionName / versionCode
选项:
  --patch       版本段 +0.0.1（默认）
  --minor       版本段 +0.1.0
  --major       版本段 +1.0.0
  --build       版本段不动，仅 build 号 +1（补发/拆分包场景）
  --set x.y.z+w 显式指定完整版本（w 可省，省略则保留原 build 号）
  --no-device   跳过设备已装版本探测（CI/无 adb 环境）
  --guard       只读+按需守卫：仅当设备已装版本会导致降级时才抬高 build 号，否则不动文件
                （供 build-apk 等脚本构建前调用，平时 bump 用 --patch/--build/--set）
  -f <file>     指定 version.properties 路径（默认 repo 根）
  -n, --dry-run 只打印将写入的新版本，不落盘
  --json        快速预检（一行 JSON 结论，读当前版本，不修改）
  -h, --help    本帮助
说明: 裸跑（带 --patch/--minor/--major/--build/--set 之一）才修改文件；
      --json 与 --dry-run 均只读。幂等可重跑。
EOF
}

json_out() { # status severity message remedy
  if [ -n "${4:-}" ]; then
    printf '{"status":"%s","severity":"%s","message":"%s","remedy":"%s"}\n' "$1" "$2" "$3" "$4"
  else
    printf '{"status":"%s","severity":"%s","message":"%s"}\n' "$1" "$2" "$3"
  fi
}

resolve_version_file() {
  if [ -n "$VERSION_FILE" ]; then printf '%s\n' "$VERSION_FILE"; return; fi
  if [ -f "version.properties" ]; then printf '%s\n' "version.properties"; fi
}

# 读当前版本：versionName=x.y.z versionCode=w（缺字段视整体缺失）
read_version() {
  local vf
  vf="$(resolve_version_file)" || return 1
  [ -n "$vf" ] || return 1
  local name code
  name="$(grep -m1 -E '^versionName=[0-9]+\.[0-9]+\.[0-9]+' "$vf" | cut -d= -f2 || true)"
  code="$(grep -m1 -E '^versionCode=[0-9]+' "$vf" | cut -d= -f2 || true)"
  [ -n "$name" ] || return 1
  printf '%s+%s\n' "$name" "${code:-0}"
}

while [ $# -gt 0 ]; do
  case "$1" in
    --patch) MODE="patch" ;;
    --minor) MODE="minor" ;;
    --major) MODE="major" ;;
    --build) MODE="build" ;;
    --set)
      [ $# -ge 2 ] || { echo "FAIL: --set 需要 x.y.z+w 参数"; usage; exit 2; }
      SET_SPEC="$2"; shift
      ;;
    -f) [ $# -ge 2 ] || { echo "FAIL: -f 需要文件路径"; exit 2; }; VERSION_FILE="$2"; shift ;;
    --no-device) SKIP_DEVICE=1 ;;
    --guard) GUARD=1 ;;
    -n|--dry-run) DRY_RUN=1 ;;
    --json)
      CUR="$(read_version || true)"
      if [ -z "$CUR" ]; then
        json_out FAIL error "version.properties 缺失或格式非法" "确认在 repo 根运行（versionName=x.y.z versionCode=w）"
        exit 1
      fi
      json_out OK info "当前版本 $CUR，可裸跑 --patch/--minor/--major/--build/--set 更新"
      exit 0
      ;;
    -h|--help) usage; exit 0 ;;
    *) usage; exit 2 ;;
  esac
  shift
done

# ---- 校验入参与现状 ----
[ -n "$MODE" ] || [ -n "$SET_SPEC" ] || [ "$GUARD" = 1 ] || {
  # 无模式：等效只读预检——报当前版本并给用法提示（退出码 2）
  echo "FAIL: 未指定更新模式（--patch/--minor/--major/--build/--set 之一）"
  echo "[remedy] 先 toolbox run bump-version --json 读当前版本，再带模式裸跑"
  usage
  exit 2
}
VF="$(resolve_version_file)"
[ -n "$VF" ] && [ -f "$VF" ] || { echo "FAIL: version.properties 不存在（repo 根）"; exit 2; }

CUR="$(read_version)"
CUR_VER="${CUR%%+*}"
CUR_BUILD="${CUR#*+}"
IFS='.' read -r MA MI PA <<< "$CUR_VER"

# ---- 设备已装版本探测（防 INSTALL_FAILED_VERSION_DOWNGRADE）----
# 约定：装到手机的 versionCode = build 号 + ABI_OFFSET（整包=0）
DEVICE_CODE=""
if [ "$SKIP_DEVICE" = 0 ] && command -v adb >/dev/null 2>&1 && adb devices 2>/dev/null | grep -q 'device$'; then
  DEVICE_CODE="$(adb shell dumpsys package "$PKG" 2>/dev/null | grep -m1 -oE 'versionCode=[0-9]+' | cut -d= -f2 || true)"
  if [ -n "$DEVICE_CODE" ]; then
    echo "设备 $PKG 已装 versionCode: $DEVICE_CODE（约定 build 号+${ABI_OFFSET}）"
  else
    echo "设备已连接但未安装 $PKG，跳过追平"
  fi
fi

# 设备要求的最低 build 号（有偏移时）；无偏移/未装/无设备时为空
MIN_BUILD=""
if [ -n "$DEVICE_CODE" ]; then
  MIN_BUILD=$(( DEVICE_CODE - ABI_OFFSET + 1 ))
fi

# ---- 计算新版本 ----
if [ "$GUARD" = 1 ]; then
  NEW_VER="$CUR_VER"
  NEW_BUILD=$(( ${CUR_BUILD:-0} + 1 ))
elif [ -n "$SET_SPEC" ]; then
  NEW_VER="${SET_SPEC%%+*}"
  case "$SET_SPEC" in
    *+*) NEW_BUILD="${SET_SPEC#*+}" ;;
    *)   NEW_BUILD="$CUR_BUILD" ;;
  esac
else
  case "$MODE" in
    major) NEW_VER="$((MA+1)).0.0" ;;
    minor) NEW_VER="$MA.$((MI+1)).0" ;;
    patch) NEW_VER="$MA.$MI.$((PA+1))" ;;
    build) NEW_VER="$CUR_VER" ;;
  esac
  NEW_BUILD=$(( ${CUR_BUILD:-0} + 1 ))
fi

# ---- 降级防护：目标 build 号追不上设备已装版本时自动抬高 ----
if [ -n "$MIN_BUILD" ] && [ "$NEW_BUILD" -lt "$MIN_BUILD" ]; then
  OLD_NEW_BUILD="$NEW_BUILD"
  NEW_BUILD="$MIN_BUILD"
  echo "⚠ 目标 build 号 $OLD_NEW_BUILD 在设备上会装配降级（设备已装 code $DEVICE_CODE > $((NEW_BUILD + ABI_OFFSET - 1))），自动抬高 build 号至 $NEW_BUILD"
fi

# guard 且无降级风险且 build 号未变 → 不动文件，快速返回
if [ "$GUARD" = 1 ] && [ -z "$MIN_BUILD" ]; then
  echo "OK: 设备未连接/未安装，无降级风险，版本保持 $CUR"
  exit 0
fi

# guard 有设备但 build 号已 >= 底线 → 不动文件
if [ "$GUARD" = 1 ] && [ -n "$MIN_BUILD" ] && [ "${CUR_BUILD:-0}" -ge "$MIN_BUILD" ]; then
  echo "OK: 当前 build 号 $CUR_BUILD 装到设备为 $((CUR_BUILD + ABI_OFFSET)) ≥ 已装 $DEVICE_CODE，无降级风险，版本保持 $CUR"
  exit 0
fi

if ! printf '%s' "$NEW_VER" | grep -qE '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo "FAIL: 新版本段非法: '$NEW_VER'"
  exit 2
fi

echo "当前: $CUR"
echo "目标: $NEW_VER+$NEW_BUILD"

if [ "$DRY_RUN" = 1 ]; then
  echo "[dry-run] 将把 $VF 更新为 versionName=$NEW_VER versionCode=$NEW_BUILD（未动真目标）"
  exit 0
fi

# ---- 写入（sed 原位替换 versionName/versionCode 行，其余原样）----
TMP="$VF.bump-tmp"
sed -E \
  -e "s/^versionName=.*/versionName=$NEW_VER/" \
  -e "s/^versionCode=.*/versionCode=$NEW_BUILD/" \
  "$VF" > "$TMP"
mv "$TMP" "$VF"

# ---- 复核 ----
AFTER="$(read_version)"
if [ "$AFTER" != "$NEW_VER+$NEW_BUILD" ]; then
  echo "FAIL: 写入后复核不一致（期望 $NEW_VER+$NEW_BUILD，实际 $AFTER）"
  exit 2
fi
echo "OK: $VF 已更新为 versionName=$NEW_VER versionCode=$NEW_BUILD"
