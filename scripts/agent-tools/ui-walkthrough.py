#!/usr/bin/env python3
"""
toolbox-script
format: v1
name: ui-walkthrough
summary: goodTools 真机走查（调试桥协议版）：结构页/域页可达 + 地图搜索动线 + 收藏快照 + spec 断言（功能收敛/零坐标暴露）+ logcat 零残留
trigger: manual
platform: unix
self-test: --self-test
category: test
usage: ui-walkthrough.py [--device <SERIAL>] [--keyword <kw>] [--json] | --self-test | --help
"""
# 真机走查（调试桥协议版，2026-11-14 重写——旧版裸 adb 坐标/dump 链退役）：
# - 传输层 = app-debug-bridge loopback HTTP（adb forward + Bearer token 取自 logcat）；
# - UI 操作 = 语义原语（app_navigate/tap_node/set_text/ui_contains），零硬编码坐标；
# - 等待 = 步级重试（ui_contains 幂等步 maxRetries+retryBackoffMs，SDK 内置机制）；
# - 断言 = spec 验收表（docs/project/ui-paper-spec.md §5：功能收敛三入口 / 人类面零坐标）；
# - logcat 断言走 adb（进程外采集，SDK 裁定归 runner 侧）。
# 退出码契约：0=全通过；1=存在失败项；2=自身故障（设备/桥不可达、用法错误）。
# --json 语义 = 快速预检（设备+App+桥可达），不执行走查本体（薄 CLI 契约）。

import json
import re
import subprocess
import sys
import time
import urllib.request

PKG = "com.goodhub.goodtools"
HOST_PORT = 18080
COORD_RE = re.compile(r"\d{1,3}\.\d{2,}\s*,\s*\d{1,3}\.\d{2,}")
# spec §5 功能收敛：地图人类 UI = 搜索/路线/收藏/测距；天气/纠偏已 UI 退役。
ENTRY_KEEP = ["路线", "收藏", "测距"]
ENTRY_GONE = ["天气", "纠偏"]
SHELL_PAGES = ["home", "capabilities", "settings", "service"]
DOMAIN_PAGES = ["calculator", "calendar", "geo", "weather"]

results = []  # (name, status, detail)


def adb(args, timeout=30, serial=None):
    cmd = ["adb"]
    if serial:
        cmd += ["-s", serial]
    cmd += args
    p = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    return p.returncode, p.stdout, p.stderr


class BridgeError(Exception):
    pass


class Bridge:
    """app-debug-bridge loopback 客户端（token 生命周期 = App 进程）。"""

    def __init__(self, serial=None):
        self.serial = serial
        self.port = None
        self.token = None

    def _logcat(self):
        rc, out, _ = adb(["logcat", "-d"], serial=self.serial)
        return out if rc == 0 else ""

    def start(self):
        """清 logcat → 冷启 → 解析桥监听行 → adb forward。token 行被 buffer 卷走时
        冷启重取——裸 adb 时代「token 行丢失=人工重来」的脆弱性在此收敛。"""
        adb(["logcat", "-c"], serial=self.serial)
        adb(["shell", "am", "force-stop", PKG], serial=self.serial)
        time.sleep(1)
        adb(["shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1"],
            serial=self.serial)
        for _ in range(30):
            line = self._listen_line()
            if line:
                break
            time.sleep(0.5)
        if not line:
            raise BridgeError("15s 内未拿到 debug-bridge 监听行（App 未启动或 logcat 异常）")
        m = re.search(r"127\.0\.0\.1:(\d+) token=([A-Za-z0-9_\-]+)", line)
        if not m:
            raise BridgeError(f"监听行无法解析: {line[:120]}")
        self.port, self.token = int(m.group(1)), m.group(2)
        rc, _, err = adb(["forward", f"tcp:{HOST_PORT}", f"tcp:{self.port}"], serial=self.serial)
        if rc != 0:
            raise BridgeError(f"adb forward 失败: {err.strip()}")

    def _listen_line(self):
        for ln in self._logcat().splitlines():
            if "[debug-bridge] listening" in ln:
                return ln
        return None

    def _req(self, path, body=None, timeout=15):
        url = f"http://127.0.0.1:{HOST_PORT}{path}"
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(
            url, data=data,
            headers={"Authorization": f"Bearer {self.token}",
                     "Content-Type": "application/json"},
            method="POST" if body is not None else "GET")
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode())

    def action(self, action_id, args):
        """POST /debug/action 单动作通道（键名 = action，非 actionId）。
        与 /debug/runs 的关键区别：单动作不触发 run 级夹具（beforeRun 导航回
        home），App 状态跨调用保持——runner 侧轮询等待的前提。"""
        d = self._req("/debug/action", {"action": action_id, "args": args})
        return d.get("ok", False), d.get("result", {}), d.get("error", "")

    def wait_text(self, text, timeout=60, interval=1.5):
        """runner 侧轮询：目标文本出现在 ui-tree 即返回（SDK 裁定：断言判定/
        等待归外部 Runner——步级 maxRetries 实测对 ui_contains 不生效，
        attempts 恒 1，2026-11-14 冷启三连测）。"""
        deadline = time.time() + timeout
        while time.time() < deadline:
            if any(text in str(n.get("text", "")) for n in self.ui_tree()):
                return True
            time.sleep(interval)
        return False

    def wait_text_gone(self, text, timeout=15, interval=1.0):
        deadline = time.time() + timeout
        while time.time() < deadline:
            if not any(text in str(n.get("text", "")) for n in self.ui_tree()):
                return True
            time.sleep(interval)
        return False

    def tree_texts(self):
        return [str(n.get("text", "")).strip() for n in self.ui_tree()
                if str(n.get("text", "")).strip()]

    def run_plan(self, title, steps, timeout=90):
        """POST /debug/runs 并轮询到终态。返回 (status, traces)。
        注意：每次 run 前 SDK 夹具先导航回 home——计划必须自带 app_navigate 起始步。"""
        d = self._req("/debug/runs", {"title": title, "steps": steps})
        if not d.get("ok"):
            raise BridgeError(f"runs 提交失败: {d}")
        run_id = d["runId"]
        deadline = time.time() + timeout
        while time.time() < deadline:
            r = self._req(f"/debug/runs/{run_id}")
            status = r.get("status")
            # 终态 = COMPLETED/FAILED/CANCELLED；PENDING/RUNNING 是中间态（轮询间隔 0.4s
            # 会命中 RUNNING，当终态返回即全 ✗ 无明细——2026-11-14 首跑踩坑）。
            if status in ("COMPLETED", "FAILED", "CANCELLED"):
                return status, r.get("traces", [])
            time.sleep(0.4)
        return "TIMEOUT", []

    def ui_tree(self):
        d = self._req("/debug/ui-tree", timeout=20)
        nodes = d.get("nodes") if isinstance(d, dict) else d
        return nodes or []

    @staticmethod
    def trace_error(traces):
        for t in traces:
            if not t.get("success"):
                return f"{t.get('actionId')}: {t.get('error')}"
        return ""


def step(title):
    print(f"\n── {title} " + "─" * max(0, 40 - len(title)))


def check(name, cond, detail="", soft=False):
    status = "PASS" if cond else ("WARN" if soft else "FAIL")
    results.append((name, status, detail))
    mark = {"PASS": "✓", "FAIL": "✗", "WARN": "!"}[status]
    print(f"  {mark} {name}" + (f" — {detail}" if detail else ""))
    return cond


def nav_step(page):
    return {"actionId": "app_navigate", "args": {"path": page},
            "expect": {"expectedNode": page}}


def do_search(bridge, keyword):
    """地图搜索动线（单动作通道 + runner 侧等待）：导航→输入→等结果。
    单动作不触发 run 夹具导航回 home，状态跨调用保持，轮询才成立。
    搜索框常驻底部超折叠细栏（2026-11-15 底栏裁决，无隐藏态默认），
    直点 testTag 即可：聚焦触发 onFocusChanged 升展开档。"""
    ok, _, err = bridge.action("app_navigate", {"path": "geo"})
    if not ok:
        return False, f"导航 geo 失败: {err}"
    time.sleep(0.5)
    ok, _, err = bridge.action("tap_node", {"testTag": "geo_search_field"})
    if not ok:
        return False, f"聚焦搜索框失败: {err}"
    ok, res, err = bridge.action("set_text", {"testTag": "geo_search_field", "value": keyword})
    if not ok:
        return False, f"输入搜索词失败: {err}"
    if not bridge.wait_text("到这里", timeout=60):
        return False, "60s 内搜索结果未渲染（主操作行「到这里」缺席）"
    return True, "输入停顿自动出结果 + 主操作行渲染"


def do_favorite_snapshot(bridge, keyword):
    """收藏快照动线（B 方案）：搜索结果行「收藏」按钮 → 收藏 tab 来源行。
    index 定位器消歧：树序 [0]=图标行「收藏」入口、[1]=首条结果行「收藏」按钮
    （响应回显 matchCount/matchIndex，越界即 err 可诊断）。"""
    ok, detail = do_search(bridge, keyword)
    if not ok:
        return False, detail
    ok, res, err = bridge.action("tap_node", {"text": "收藏", "index": 1})
    if not ok:
        return False, f"点击结果行收藏按钮失败: {err}" \
            f"（matchCount={res.get('node', {}).get('matchCount')}）"
    if not bridge.wait_text("来自：搜索", timeout=10):
        return False, "收藏 tab 来源行「来自：搜索」未出现"
    # 保存 → 列表行平铺断言（收藏列表行与搜索结果行同构：MoreVert 退役）→ 两段删除自清理。
    ok, _, err = bridge.action("tap_node", {"text": "添加收藏"})
    if not ok:
        return False, f"添加收藏点击失败: {err}"
    time.sleep(1)  # 等列表行渲染（无文本锚点可等：收藏名=地点名，动态不可断言）
    texts = bridge.tree_texts()
    joined = "|".join(texts)
    for btn in ("起点", "终点", "删除"):
        if btn not in joined:
            return False, f"收藏列表行平铺按钮缺「{btn}」（当前文本: {texts[:16]}）"
    if "更多操作" in joined or any("更多操作" in str(n.get("contentDesc", "") or "")
                                  for n in bridge.ui_tree()):
        return False, "收藏列表行 MoreVert 残留（平铺未落地）"
    # 自清理：两段删除（删除 → 确认删除？）。自下而上删净所有同名条目——
    # 历史 bug：只删首条（index 0）导致每轮净增一条测试收藏残留（2026-11-14 实测）。
    for _ in range(5):
        node_count = 0
        for n in bridge.ui_tree():
            if str(n.get("text", "")).strip() == "删除":
                node_count += 1
        if node_count == 0:
            break
        for idx in range(node_count - 1, -1, -1):
            ok, _, err = bridge.action("tap_node", {"text": "删除", "index": idx})
            if not ok:
                return False, f"清理删除点击失败: {err}"
            if not bridge.wait_text("确认删除？", timeout=5, interval=0.5):
                return False, "两段删除确认态未出现"
            ok, _, err = bridge.action("tap_node", {"text": "确认删除？"})
            if not ok:
                return False, f"确认删除点击失败: {err}"
            if not bridge.wait_text_gone("确认删除？", timeout=5, interval=0.5):
                return False, "确认删除后未回到列表态"
    return True, "来源行可见 + 列表行平铺（起点/终点/删除直读、无 MoreVert）+ 自清理删净"


def run_walkthrough(bridge, keyword):
    step("页面可达（结构页 + 域页）")
    for page in SHELL_PAGES + DOMAIN_PAGES:
        status, traces = bridge.run_plan(f"nav-{page}", [nav_step(page)], timeout=30)
        check(f"可达 {page}", status == "COMPLETED",
              Bridge.trace_error(traces) if status != "COMPLETED" else "")

    step("地图搜索动线（自动搜索 + 结果渲染）")
    ok, detail = do_search(bridge, keyword)
    check("搜索动线端到端", ok, detail)

    step("spec 断言（功能收敛 + 零坐标暴露）")
    if ok:
        # run 结束后 App 停在 geo 结果态（夹具只在下次 run 前导航 home），活树可直接扫描。
        texts = [str(n.get("text", "")) for n in bridge.ui_tree()]
        joined = "\n".join(texts)
        for entry in ENTRY_KEEP:
            check(f"次级入口在 {entry}", entry in joined, "spec §5 功能收敛")
        for entry in ENTRY_GONE:
            check(f"次级入口退 {entry}", entry not in joined, "spec §5 功能收敛（UI 退役）")
        coord_hits = [t for t in texts if COORD_RE.search(t)]
        check("人类面零坐标暴露", not coord_hits,
              f"命中: {coord_hits[:2]}" if coord_hits else "名称/地址/距离即人类可读定位")

    step("收藏快照动线（搜索结果行收藏 → 来源行）")
    ok, detail = do_favorite_snapshot(bridge, keyword)
    check("收藏快照动线", ok, detail)

    step("logcat 零残留（合规/错误码）")
    _, log, _ = adb(["logcat", "-d"], timeout=30, serial=bridge.serial)
    for pat in ("AMapException", "ERR_GEO"):
        hits = [ln for ln in log.splitlines() if pat in ln]
        check(f"logcat 无 {pat}", not hits, f"首行: {hits[0][:100]}" if hits else "")


def build_summary():
    fails = sum(1 for _, s, _ in results if s == "FAIL")
    warns = sum(1 for _, s, _ in results if s == "WARN")
    return {
        "status": "FAIL" if fails else "OK",
        "severity": "error" if fails else "warn" if warns else "info",
        "message": f"走查 {len(results)} 项：通过 {len(results) - fails - warns}，"
                   f"失败 {fails}，软警告 {warns}",
        **({"remedy": "对照失败项检查 docs/project/ui-paper-spec.md 对应条款与 "
                      "app/src/main 对应页面；桥不可达先查 adb 设备与 App 是否运行"}
           if fails else {}),
    }


def preflight(serial):
    """--json 快速预检：设备 → App 已装 → 桥可达。不执行走查本体。"""
    rc, out, _ = adb(["devices"], serial=serial)
    devs = [ln.split()[0] for ln in out.splitlines()[1:] if "device" in ln]
    if not devs:
        return {"status": "FAIL", "severity": "error",
                "message": "无 adb 设备", "remedy": "连接真机并 adb devices 确认"}
    rc, out, _ = adb(["shell", "pm", "list", "packages", PKG], serial=serial)
    if PKG not in out:
        return {"status": "FAIL", "severity": "error",
                "message": "App 未安装", "remedy": "./gradlew :app:installDebug"}
    b = Bridge(serial)
    try:
        b.start()
    except BridgeError as e:
        return {"status": "FAIL", "severity": "error",
                "message": f"桥不可达: {e}", "remedy": "adb logcat -d | grep debug-bridge 查装配日志"}
    return {"status": "OK", "severity": "info",
            "message": f"预检通过：设备 {devs[0]} + App + 桥 port={b.port}"}


def self_test():
    """金丝雀：内嵌已知坏样本，证明断言能抓到坏。"""
    bad = "34.736098, 113.533542"
    good = "郑州国际友谊园 · 金水区"
    assert COORD_RE.search(bad), "canary: 坐标正则未抓到坏样本"
    assert not COORD_RE.search(good), "canary: 坐标正则误伤好样本"
    results.clear()
    check("自测-断言通道", check("自测-恒真", True) is True)
    results.clear()
    check("自测-恒假", False)
    assert build_summary()["status"] == "FAIL", "canary: 恒假样本未被判 FAIL"
    print("self-test: 金丝雀全过（坐标正则抓坏/放行 + 断言通道判对/判错）")
    return 0


def usage():
    print(__doc__)
    print("说明: 裸跑执行走查本体（真机必须连接）；--json 仅快速预检（薄 CLI 契约）；"
          "--self-test 离线金丝雀，无需设备。")


def main(argv):
    args = argv[1:]
    if "--help" in args or "-h" in args:
        usage()
        return 0
    if "--self-test" in args:
        return self_test()
    serial = None
    keyword = "gongyuan"
    i = 0
    while i < len(args):
        if args[i] == "--device" and i + 1 < len(args):
            serial = args[i + 1]; i += 2
        elif args[i] == "--keyword" and i + 1 < len(args):
            keyword = args[i + 1]; i += 2
        elif args[i] == "--json":
            print(json.dumps(preflight(serial), ensure_ascii=False))
            return 0 if "OK" in preflight(serial)["status"] else 1
        else:
            usage()
            return 2
    if "--json" not in args:
        b = Bridge(serial)
        try:
            b.start()
        except BridgeError as e:
            print(f"✗ {e}")
            print("[remedy] 连接真机、adb devices 确认设备、./gradlew :app:installDebug 装 debug 包")
            return 2
        run_walkthrough(b, keyword)
        s = build_summary()
        print(f"\n================ 走查结果 ================")
        print(f"  {s['message']}")
        return 1 if s["status"] == "FAIL" else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
