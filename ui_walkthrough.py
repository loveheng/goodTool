#!/usr/bin/env python3
# goodTools UI 走查测试（设备端 UI Automator，经 adb 驱动真实界面）。
# 不使用 MCP 服务：直接驱动 App 原生 Compose UI，做渲染/导航/输入/交互断言 + 截图。
import subprocess, time, re, os, xml.etree.ElementTree as ET

DEVID = "3B161700Y0600000"
PKG = "com.goodhub.goodtools"
ACT = "com.goodhub.goodtools.MainActivity"
SHOTS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ui-shots")
os.makedirs(SHOTS, exist_ok=True)

results = []  # (name, status, detail)


def adb(args, timeout=60):
    return subprocess.run(["adb", "-s", DEVID] + args, capture_output=True, text=True, timeout=timeout)


def launch():
    # 清空持久状态（钉选/设置），保证首页默认=日历，走查可复现。
    adb(["shell", "pm", "clear", PKG])
    time.sleep(1.0)
    # 预授权运行时权限：POST_NOTIFICATIONS 系统弹窗会盖住整页（上次 17 项全挂的根因）。
    for perm in ("android.permission.POST_NOTIFICATIONS",
                 "android.permission.READ_CALENDAR",
                 "android.permission.ACCESS_FINE_LOCATION",
                 "android.permission.ACCESS_COARSE_LOCATION"):
        adb(["shell", "pm", "grant", PKG, perm])
    adb(["shell", "am", "start", "-n", f"{PKG}/{ACT}",
         "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER"])
    # 等待首页就绪（冷启动 + 清数据后 DataStore 重建较慢）；兜底点掉残余系统弹窗。
    for _ in range(20):
        if has("导航", desc=True) or has("今天") or has("能力"):
            break
        if tap("允许", contains=False):  # 系统权限弹窗（如预授权遗漏）
            continue
        time.sleep(1.0)
    time.sleep(0.5)


def dump():
    for _ in range(3):
        r = adb(["shell", "uiautomator", "dump", "/sdcard/ui.xml"])
        if r.returncode == 0:
            adb(["pull", "/sdcard/ui.xml", "/tmp/ui.xml"])
            try:
                return ET.parse("/tmp/ui.xml").getroot()
            except Exception:
                pass
        time.sleep(0.6)
    return None


def allnodes(root):
    out = []
    st = [root]
    while st:
        n = st.pop()
        out.append(n)
        st.extend(list(n))
    return out


def find(root, text, contains=True, desc=False):
    if root is None:
        return None
    for n in allnodes(root):
        t = n.get("content-desc") if desc else n.get("text")
        if t and (text in t if contains else text == t):
            return n
    return None


def bounds(n):
    b = n.get("bounds")
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", b or "")
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap(text, contains=True, desc=False, long=False):
    root = dump()
    n = find(root, text, contains, desc)
    if n is None:
        print(f"  [tap] 未找到: {text}")
        return False
    xy = bounds(n)
    if xy is None:
        return False
    x, y = xy
    if long:
        adb(["shell", "input", "swipe", str(x), str(y), str(x), str(y), "900"])
    else:
        adb(["shell", "input", "tap", str(x), str(y)])
    time.sleep(1.3)
    return True


def tap_desc(d):
    return tap(d, desc=True)


def has(text, contains=True, desc=False):
    return find(dump(), text, contains, desc) is not None


def wait_has(text, seconds=6, contains=True, desc=False):
    for _ in range(seconds):
        if has(text, contains, desc):
            return True
        time.sleep(1.0)
    return has(text, contains, desc)


def press_back():
    if not tap_desc("返回"):
        adb(["shell", "input", "keyevent", "4"])
    time.sleep(1.2)


def back_key():
    """裸返回键（不走 press_back 的「点页头返回钮」优先逻辑）。
    用于触发页内 BackHandler（如收起搜索展开区）——详情页页头的「返回」是
    退出页的按钮，误点会把整页退出（走查实证：能力页误拍）。"""
    adb(["shell", "input", "keyevent", "4"])
    time.sleep(1.2)


def input_text(s):
    adb(["shell", "input", "text", s])
    time.sleep(1.0)


def tap_xy(x, y):
    adb(["shell", "input", "tap", str(x), str(y)])
    time.sleep(1.2)


def node_center(text, contains=True, desc=False):
    n = find(dump(), text, contains, desc)
    if n is None:
        return None
    return bounds(n)


# ---------- 交互原语（收编会话中反复手写的 adb 链，新增能力只加这里） ----------

def wait_until(pred, seconds=6, interval=1.0):
    """通用轮询等待：pred() 返回真值即 True（wait_has 的谓词版）。"""
    for _ in range(seconds):
        if pred():
            return True
        time.sleep(interval)
    return bool(pred())


def has_any(*texts):
    root = dump()
    return any(find(root, t) for t in texts)


def goto_domain(domain):
    """任意页 → 抽屉 → 能力 → 指定域详情页。"""
    if not tap_desc("导航"):
        return False
    time.sleep(0.6)
    tap("能力")  # 抽屉内条目；能力页上可能命中页头标题（no-op，抽屉仍开，不影响后续）
    return tap(domain)


def dismiss_keyboard():
    adb(["shell", "input", "keyevent", "111"])  # ESC 收起键盘
    time.sleep(0.8)


def tap_xy(x, y, long=False):
    if long:
        adb(["shell", "input", "swipe", str(x), str(y), str(x), str(y), "900"])
    else:
        adb(["shell", "input", "tap", str(x), str(y)])
    time.sleep(1.2)


def set_alphabet_keyboard():
    """Gboard 切纯字母 QWERTY（长按空格 → 更改键盘 → 点 Alphabet 菜单项）。
    IME 窗口节点不进 uiautomator dump（实证：23 节点全为 App 页面），只能走
    本机验证过的 Gboard 布局坐标（3B161700Y0600000，2026-11-12 实证）；
    已是字母模式时点同一菜单项为幂等 no-op。
    背景：adb input text 的字母会被拼音 IME 当组词吞掉；数字不受影响。"""
    tap_xy(705, 2580, long=True)  # 长按空格条
    time.sleep(1.0)
    tap_xy(523, 1547)  # 「Alphabet QWERTY」菜单项
    time.sleep(0.8)
    return True


def search_city(keyword):
    """天气搜索全链路：聚焦搜索框（自动置顶展开）→ 切字母键盘 → 输入 → 提交。
    返回提交后结果区是否出现（搜索结果/查无此城/错误任一，网络依赖时软校验）。"""
    if not tap("搜索城市"):
        return False
    time.sleep(1.2)
    set_alphabet_keyboard()
    input_text(keyword)
    if not tap_desc("搜索"):  # 搜索框内发送钮（IME 搜索键在九键/滑行键盘不可用）
        return False
    return wait_until(lambda: has_any("搜索结果", "查无此城", "ERR_"), 8)


def shot(name):
    p = os.path.join(SHOTS, f"{name}.png")
    adb(["shell", "screencap", "-p", "/sdcard/shot.png"])
    adb(["pull", "/sdcard/shot.png", p])
    print(f"  [截图] {p}")


def check(name, cond, detail="", soft=False):
    if cond:
        status = "PASS"
    elif soft:
        status = "WARN"
    else:
        status = "FAIL"
        shot(f"FAIL_{name}")  # 失败自动留证；正常步骤不再逐屏截图（只留不得不留的）
    print(f"  [{status}] {name}" + (f" — {detail}" if detail else ""))
    results.append((name, status, detail))
    return cond


def step(title):
    print(f"\n=== {title} ===")


def main():
    print("启动应用（冷启）…")
    launch()

    # 1. 首页 = 默认钉选日历
    step("首页 / 默认日历")
    check("首页渲染(日历今天按钮)", wait_has("今天", 6), "默认钉选域=calendar")

    # 2. 抽屉 → 能力
    step("抽屉导航 → 能力页")
    tap_desc("导航")
    time.sleep(0.6)
    tap("能力")
    check("能力页标题", has("能力"))
    check("能力条目-计算器", has("计算器"))
    check("能力条目-日历", has("日历"))
    check("能力条目-地图", has("地图"))
    check("能力条目-天气", has("天气"))

    # 3. 计算器：渲染 + 计算
    step("计算器 渲染 + 计算")
    tap("计算器")
    check("计算器标题", has("草稿计算台"))
    tap("// 新行")
    input_text("7")
    check("计算结果 = 7", has("= 7"), "引擎求值+结果渲染")
    check("读数区-有效行", has("有效行"))

    # 4. 日历详情 + 选日期
    step("日历 详情 + 选日期")
    press_back()
    tap("日历")
    check("日历详情-今天按钮", has("今天"))
    day = None
    root = dump()
    if root is not None:
        for n in allnodes(root):
            t = n.get("text") or ""
            if re.fullmatch(r"\d{1,2}", t):
                day = bounds(n)
                break
    if day:
        tap_xy(*day)
        time.sleep(0.8)
        check("选日期-日程面板(农历角标)", has("农历 / 节气角标："), "点日格→底部面板")
    else:
        check("选日期-找到日格", False, "未找到数字日格节点")

    # 5. 地图详情 + 我的位置
    step("地图 详情 + 我的位置")
    press_back()
    tap("地图")
    check("地图标题", has("地图"))
    tap_desc("我的位置")
    time.sleep(1.0)
    locate_ok = has("起点已设为我的位置") or has("定位权限未授予")
    check("我的位置-定位流程触发", locate_ok, "依赖定位权限（软）", soft=True)

    # 6. 天气详情 + 搜索链路（聚焦置顶展开 + 键盘流提交）+ 加城市
    step("天气 搜索链路 + 加城市")
    press_back()
    check("天气导航", goto_domain("天气"), "抽屉 → 能力 → 天气")
    check("天气标题", has("天气"))
    # 搜索链路：聚焦即置顶展开 → 字母键盘 → 输入 → 提交 → 结果区出现（网络依赖，软）
    check("搜索-聚焦展开", tap("搜索城市"), "聚焦即切换展开态（搜索框置顶）")
    time.sleep(1.2)
    set_alphabet_keyboard()
    input_text("zhengzhou")
    sent = tap_desc("搜索")  # 搜索框内发送钮（IME 搜索键在九键/滑行键盘不可用）
    check("搜索-结果区出现", sent
          and wait_until(lambda: has_any("搜索结果", "查无此城", "ERR_"), 15),
          "网络依赖（软）；本机冷启首搜实测最慢约 60s（网络慢），软警告 ≠ 回归；"
          "热启时约 6s 即返回（2026-11-12 实测）", soft=True)
    dismiss_keyboard()
    back_key()  # 收起搜索区（裸返回键走 BackHandler；页头「返回」钮是退页按钮，勿用 press_back）
    time.sleep(0.8)
    tap("坐标添加")  # 页头「坐标添加」独立入口（打开全屏 Dialog 页面，功能分离口径）
    time.sleep(0.8)
    check("加城市-表单展开(按坐标添加)", has("按坐标添加"))
    check("加城市-字段渲染(城市名称)", has("城市名称"), "首字段可见")
    # 添加按钮在底部抽屉折叠高度之下，尝试点击并做软校验（离线确定性校验）
    tap("添加城市")
    time.sleep(0.8)
    check("加城市-空表单校验", has("请填写名称与合法经纬度"), "离线确定性校验（软）", soft=True)

    # 7. 钉选切换（pinned 为单值，星标不切换；本运行末尾由 pm clear 复位）
    step("能力页 钉选切换")
    press_back()  # 关闭坐标添加 Dialog（功能分离后表单在独立页面）
    press_back()  # 退出天气详情页回能力页
    tap_desc("钉到首页")
    time.sleep(2.0)
    check("钉选生效-首页快捷", has("首页快捷"), "计算器已钉到首页")

    # 8. 设置页
    step("设置页 渲染")
    tap_desc("导航")
    time.sleep(0.6)
    tap("设置")
    check("设置标题", has("设置"))

    # 汇总
    print("\n================ 走查结果 ================")
    fails = warns = 0
    for name, status, detail in results:
        mark = {"PASS": "✓", "FAIL": "✗", "WARN": "!"}[status]
        if status == "FAIL":
            fails += 1
        elif status == "WARN":
            warns += 1
        print(f"  {mark} {name}" + (f" — {detail}" if detail else ""))
    print(f"\n总计 {len(results)} 项，通过 {len(results)-fails-warns}，失败 {fails}，软警告 {warns}")
    print(f"截图目录: {SHOTS}")
    return 1 if fails else 0


if __name__ == "__main__":
    raise SystemExit(main())