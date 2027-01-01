---
dev-loop: lessons
format: v1
epic: global
total-merged: 10
last-merge: 2027-01-01
---

# lessons

按模块归类的避坑规则正文（正文行禁用 `- [` 开头——该前缀专属底部追加区）

## calendar（日历域 · 2026-10-20 归并自 P2-①~⑧，2026-10-27 续归 ui-console 流水）

**ICS 时间解析禁 `DateTime(...).toUtc()`** — 现象: 展开的日历实例整体漂一天（`02:00Z` 变前一天 18:00）| 根因: `toUtc()` 把 ICS 墙钟按**本机时区**偏移，而 ICS 的 `Z` 表示真 UTC、`TZID`/浮点为名义 UTC | 处置: 用 `DateTime.utc(...)` 直接构造，不经 `toUtc()` 转换 | 回归: `test/ics_parser_test.dart`

**Actor 失败信封必须走 `structuredError` 构造** — 现象: 业务失败返回散文而非 JSON 信封，`suggestion` 等自愈字段全丢 | 根因: `_raw` 构造的 `errorCode` 为 null，`withPrefix` 注入的 `[前缀: UNKNOWN]` 文本把整个 JSON 信封**替换**掉 | 处置: 失败信封一律用 `structuredError` 构造 | 回归: `test/calendar_actors_test.dart`

**跨度算法用逐月推进而非月份相减借位** — 现象: `1/31 → 3/1` 算出负数天内差（-2 天）| 根因: 借位法借的是 end **所在上月**的天数 | 处置: 从 start 逐整月推进（先年后月）至再进一月即超过 end，残余即天数 | 回归: `test/system_pim_tool_test.dart`

**RRULE 的 BYMONTHDAY 必须按 FREQ 分流** — 现象: DAILY 规则每月只触发一天 | 根因: 月日过滤被无差别套用到所有 FREQ | 处置: 仅 MONTHLY/YEARLY 应用 BYMONTHDAY、WEEKLY 应用 BYDAY；无 31 日的月份按 RFC **不触发**（不 clamp 伪造日期）| 回归: `test/ics_parser_test.dart`

**第三方农历库约定读源码钉死，禁凭记忆** — 现象: 闰月 / 角标 / 节气三项同时错 | 根因: 假设库 API——闰月用**负月份数**、`getMonthInChinese()` 返回不带「月」字、节气表 key 仅跨年表头是拼音 | 处置: 读源码取真值后归一（`Lunar.fromYmd(y,-6,d)`；角标自加「月」；节气 key 统一）| 回归: `test/lunar_math_test.dart`

**Dart null-aware 元素对 false 仍出字段** — 现象: `?'approximate'` 想「仅 true 时出参」却把 false 也输出了 | 根因: null-aware 只省 `null`、不省 `false` | 处置: 形参改可空 + 值域归 `null` 后再走 null-aware（`use_null_aware_elements` 与 `invalid_null_aware_operator` 两条 lint 互相打架，须靠可空形参化解）| 回归: `test/marker_math_test.dart`

**合并层禁直接 `addAll` 源返回的不可变列表** — 现象: `UnmodifiableListError` | 根因: 源 Provider 返回 `UnmodifiableListView` | 处置: 复制后再合并 | 回归: `test/composite_calendar_provider_test.dart`

**固定表头形态下数据页必须纯无头，禁用叠加元素模拟钉死** — 现象: 月视图固定表头首版做成「全局固定表头 + 页内对齐表头」（两表头叠 4px），静止时视觉双表头、落定帧实锤重复 | 根因: 同构表头「滚到重合」方案在任何非滚动时刻都会露出第二条表头 | 处置: 直接删页内表头（`MonthGrid.showHeader=false` 已有开关）；真机验收固定类 UI 要同时看**滚动中间帧与落定帧**（中间帧对、落定帧错正是叠加方案的破绽）| 回归: test/calendar_strip_midstate_test.dart（固定表头单表头口径 3 断言）

**跳变类问题先分层取证（动画层 vs 数据路径）** — 现象: 翻页落定后页面跳一下；宿主机逐帧连续性/方向单调性取证均 0px（动画层无缝）| 根因: 跳变不在动画层而在数据路径——翻页后 `_loadOverview` 异步更新，①新月份 warnings 有无使告警行出现/消失 → 条带高度变 → 网格重排；②页面实例缓存键不含数据版本，密度更新后滞留旧空密度（事件点不显示）且伴随重排 | 处置: ①告警行改 `Visibility(maintainSize:true)` 恒占位（月/年两处）②`_loadOverview` 逐槽位 `_densityMapsEqual` 侦测数据版本，变化即清页面实例缓存；空 feed 测试环境天然复现不了告警/密度路径，须真机双帧 sha256 取证 | 回归: test/calendar_strip_midstate_test.dart + 真机落定双帧 sha256 一致

**滑动条相邻页禁被 Stack 默认裁剪，空白区须可起拖** — 现象: 真机拖拽中途相邻月整片空白（当前月上移、下月区域纯背景色），且空白网格区起点拖不动 | 根因: 双因——Stack 默认 `Clip.hardEdge` 把 Positioned 在 Stack 边界外的相邻页整页裁掉，两月同屏中间态画不出来；GestureDetector 默认 `deferToChild`，空白网格区（格间隙）起点子链零命中则整条不响应 | 处置: 月/年滑动条 Stack 显式 `clipBehavior=Clip.none`（视口裁剪交外层 ClipRect）+ GD `behavior=HitTestBehavior.opaque`（整条可起拖）| 回归: test/calendar_strip_midstate_test.dart（实例身份刚性平移+中间态+落定断言）+ 真机中途截图两月同屏成立

**阈值常量语义不得与字面系数叠乘** — 现象: 快甩进年视图门槛公式写成 `3 * _pageHeight * _kYearFlickPages`（3×3=9 整屏），注释语义 3 整屏与公式系数叠乘，入口成死功能 | 根因: 常量本身已含「整屏倍数」语义，公式里又写了字面 3 | 处置: 公式只保留单一常量锚点（`_kYearFlickPages * _pageHeight`）| 回归: 真机快甩 3 整屏须进年视图（该入口随年视图撤除已退役，规则仍成立）

**驱动 px 量级值的 AnimationController 一律 unbounded，可被挤压的 flex 区禁放固定尺寸子件** — 现象: 点全屏 FAB 后面板塌成细条、满屏黄黑溢出条纹（测试 272 异常）| 根因: Flutter 双机制——AnimationController 默认 lowerBound/upperBound=0..1，animateWith 弹簧值在 px 量级（数百）被钳到 1，必须 `AnimationController.unbounded`；RenderFlex 固定子件在 flex 兄弟被挤到 0 高时必溢出（fixed 子件不随 flex 收缩），极端挤压布局需 LayoutBuilder 阈值让位 + FittedBox(scaleDown) 兜底，且挤压目标档位应留非退化余量（呼吸条）| 处置: 驱动 px 量级值的 AnimationController 一律 unbounded；可被挤压到 0 的 flex 区域内禁放固定尺寸子件（LayoutBuilder 阈值隐藏或 FittedBox）；挤压式全屏档留 ≥48px 呼吸条 | 回归: test/calendar_fab_fullscreen_test.dart

**initState 禁读 inherited widget，入场过渡起点置完成态** — 现象: 进日历页整屏空白，测试报 dependOnInheritedWidgetOfExactType<MediaQuery>() called before initState() completed（14 例挂）| 根因: Flutter 机制双坑——AnimationController 默认 value=0，驱动 FadeTransition 时起点全透明（首帧渲染透明→视觉空白）；State 的 late final 字段初始化器读 MediaQuery/inherited widget，首触若发生在 initState 内即在 initState 期间建立依赖（框架断言禁止）| 处置: initState 里把过渡动画置完成态（value=1.0），入场过渡只在切模式时 forward(from:0) 重播；动画控制器时长写死常量，reduced-motion 等 MediaQuery 依赖判断收敛到 build 期调用点；机械规则=initState/字段初始化器禁读 MediaQuery/Theme 等 inherited widget | 回归: test/calendar_strip_midstate_test.dart 全组

**日历长条带甩动卡顿：月网格组合期现算且无会话缓存** — 现象: LazyColumn 长条带甩动 janky 78-80%、帧中位 32-150ms（dumpsys gfxinfo）| 根因: 组合期 remember(y,m){port.monthGrid} 在 UI 线程现算 42 格农历/节气/节假日，且 remember 随条目出屏销毁——每次进屏重算、无会话级缓存；YearBand 每年条目 12 张迷你网格放大成本 | 处置: VM 持月网格缓存（miss 同步兜底 + loadGrids 后台预热窗口），组合期只读缓存；UI 卡顿取证用 gfxinfo reset+甩动+jank% 前后对比 | 回归: 模拟器日历甩动 gfxinfo jank%<20% 基线（2026-12-21 实测 13.4%）(Ref: misc)

## dart（语言与门禁 · 2026-10-20 归并自 ui-console）

**空值感知元素修饰的是「值」不是「键」** — 现象: 想让 map 某项在值为 null 时整项省略，写成 `?'key': value` 被 lint 双向打架（`use_null_aware_elements` 与 `invalid_null_aware_operator` 同时报）| 根因: `?key: value` 是**键**空感知，而键是字面量永不为 null，故该写法无意义 | 处置: 正确写法是 `'key': ?value`（值空则整项省略）| 回归: `test/ui_console_test.dart`

**机械门禁「真的活着」要用反向探针验证** — 现象: arch-guard 的 R1/R2/R3/R5 作用域是 `lib/ui`，而该目录长期不存在 → 扫描**无对象**却一直报「全部通过」，绿灯是假的 | 根因: 空目录下 grep 必然零命中，门禁从未被真实触发过 | 处置: 建层后必须做**反向探针**：临时注入违规代码（`jsonDecode` / `Platform.isAndroid`）→ 期望逐条报出行号拦截 → 删除探针 → 复跑确认全绿 | 回归: `toolbox run arch-guard`（已验证 R2/R3 命中）

**机械门禁须在真实工具链上编译实证，SDK 类型收敛会打断陈旧写法** — 现象: Flutter 3.47 起 `ListView.scrollCacheExtent` 收敛为 `ScrollCacheExtent` 类，历史 double 直接赋值不编译（`argument_type_not_assignable`），构建门禁（analyze 0 issue）在打包时拦下 | 根因: SDK API 形状随版本收敛，凭记忆写的旧参数类型未跟工具链对齐 | 处置: 迁移到 `ScrollCacheExtent.pixels(...)`（rendering 库导出，`show` 限定引入）；交付线恒为 analyze 0 issue，编译错误不出现在打包阶段 | 回归: `toolbox run build-apk`（内置 analyze 门槛）

## 构建（Android 工具链 · 2026-10-20 归并自 ui-console，2026-10-24/27 续归）

**AGP 8+ 的 AIDL 编译器默认关闭** — 现象: `McpBinderService.kt` 的 `import com.zzh.goodhub.mcp.*` 全部 `Unresolved reference 'zzh'`（8 处），但仓内 `.aidl` 源**确实存在** | 根因: 自 AGP 8 起 AIDL 编译**不再默认开启**，未写 `buildFeatures { aidl = true }` 则 `.aidl` 不生成类——**文件在 ≠ 会被编译** | 处置: `android/app/build.gradle.kts` 增 `buildFeatures { aidl = true }` | 回归: `toolbox run build-apk`

> **2026-10-20 补充（坑已在本仓消失，教训保留）**：自拷 AIDL 随插件接入 SDK 拆仓一并删除，契约类改由 `com.zzh.goodhub.mcp:goodhub-mcp-contract` 坐标提供。本坑在本仓不再复现。教训仍成立：**AGP 8+ 的 `.aidl` 文件不 opt-in `aidl = true` 就不生成类**。

**SDK 升版 ≠ 本机消费路径自动跟进** — 现象: `goodhub-mcp-plugin-core` 升到 0.2.0 后 `:app:dependencies` 报 FAILED | 根因: 本仓消费路径是 `mavenLocal()` + SDK 仓 `dist/maven-repo`，两者都只在上次 publish/dist 时落件——**SDK 仓打 tag 不会回写到本机**；GitHub Packages 匿名拉为 401 | 处置: 在 goodhub-mcp-sdk 仓跑 `scripts/dist.sh` 产出离线分发件（免认证），再复验依赖解析与编译 | 回归: **今后每次 SDK 升版，先跑一次 dist.sh 再打包** (Ref: mcp-sdk-version-drift)

**后台 entrypoint 必须被某个编译根 import，否则 headless 引擎查库落空** — 现象: Binder headless 引擎报 Dart entrypoint 超时（ready 5s 未达）| 根因: 真相不是慢而是 `Dart_LookupLibrary not found`——后台 entrypoint 文件无人 import，kernel_blob 根本不含该库 | 处置: 后台 entrypoint（`mcp_binder_entrypoint.dart`）在 main.dart 编译根 import（`// ignore: unused_import` 亦可见）| 回归: U15 真机 goodhub 挂载 GoodTools 后 tools/list 非空 (Ref: binder-entrypoint-kernel)

**老插件落后工具链三代时，打补丁只是延迟付重写的账** — 现象: `flutter build apk` 报 `Could not find method jcenter()`（:amap_flutter_map）等 6 处不兼容 | 根因: amap 3.0.0 落后 Flutter/AGP/Gradle 三代——jcenter 在 Gradle 9 已删、无 namespace、compileSdk 29 过低、弃用 API 全爆，真根因在老插件 | 处置: **2026-10-23 根治**——amap 随 flutter_map 结构性替换整体退役（decisions.md 2026-10-22），pub-cache 补丁债清零，本坑不再复现 | 回归: toolbox run build-apk 全绿 (Ref: geo)

**原生插件选型看「近 6 个月有发版」维护信号，引入当日构建实证** — 现象: 无（预防性实证）| 根因: 引入原生类第三方插件前无法预判其 AGP/Gradle 兼容性 | 处置: 2026-10-22 引入 geolocator 14.1.2 后立即跑 `flutter build apk --debug` 实证——42s 零补丁通过 | 回归: **引入后当日构建实证，不留到出包日才爆雷** (Ref: geo)

**release 包启动 NoSuchMethodError 先查联邦插件 R8/JNI 雷** — 现象: release 包启动卡装配失败页 `PlatformException NoSuchMethodError SharedPreferencesApiRegistrar.getAll(...Lkotlin/coroutines/Continuation;)`，debug/profile 正常 | 根因: shared_preferences_android 2.5.0 起 Pigeon JNI 直调按名查找 kotlin.coroutines.Continuation 等六类，release R8 混淆改类名致 JNI 描述符失配（flutter/flutter#194649），2.5.0/2.5.1 无 consumer-rules，2.5.2 起自带修复；clean 重建无用因错在 R8 与源码组合 | 处置: release 冷启 NoSuchMethodError 先 `grep Continuation pubspec.lock` 查联邦插件版本，升级到修复版（≥2.5.2）并 `flutter clean` 重生成 GeneratedPluginRegistrant | 回归: release 包冷启 logcat grep NoSuchMethodError=0 (Ref: shared-prefs-r8-jni)

## weather（天气域 · 2026-10-24 归并）

**403 Security Restriction 是独立真因，须从笼统鉴权失败拆出** — 现象: 真机配置 Key+Host 后仍报「鉴权失败403」| 根因: 和风控制台安全限制（IP 白名单/访问限制）返回 403 JSON:API title=Security Restriction——Key/Host 本身有效；`_isHostProblem` 只认 Invalid Host/服务不可访问，落入笼统鉴权失败文案 | 处置: `lib/service/weather.dart` 新增 `_isSecurityRestriction` 优先识别，文案改「和风安全限制拦截」并指向控制台安全设置 | 回归: test/qweather_provider_test.dart『403 Security Restriction → 安全限制文案』 (Ref: weather)

**和风公共域名全线停用，错误体必须读出再翻译** — 现象: 和风请求 403（响应体 `{"error":{"title":"Invalid Host"}}`）或 404 空体；应用侧只显示笼统「鉴权失败」/「查无此城」| 根因: ① 公共域名自 2024 起全线停用，必须账号专属 Host；② 和风把真实原因放在**错误体**里（JSON:API `error.title/detail`），4xx 直接 `drain` 丢体 → 用户拿不到可自愈真因；③ 用户粘贴控制台 URL 会拼出畸形 URI | 处置: 公共域名不再兜底；错误体读出再翻译并新增 `ERR_WEATHER_HOST_INVALID`；HTTP 200 + `error` 段也拦截（消除假成功）；Host 值归一化；Key 缺失优先于 Host 缺失上报 | 回归: test/qweather_provider_test.dart 7 例 (Ref: weather)

## geo（地理域 · 2026-10-24 归并）

**定位源任何异常 fail-closed 返 null，UI 状态收尾不押「端口不抛」** — 现象: 进地图页停在硬编码起点（相机不动）且顶部胶囊「定位中…」永久不结束，无异常栈 | 根因: geolocator 在系统定位开关关闭时抛 `LocationServiceDisabledException`、权限流程异常抛 `PermissionDeniedException`——旧实现只 catch `TimeoutException`，异常冒泡出端口后 UI 侧 `await` 抛出、`setState` 不执行，失败态永不落地 | 处置: 定位源任何失败一律 catch 并 fail-closed 返 null（打 `[LOC]` 日志留原因，不静默吞）；UI 侧再兜一层 try/catch（纵深防御）；分档回退 高精度→低精度→上次已知位置（仅采信新鲜读数） | 回归: test/system_location_sensor_test.dart 13 例 (Ref: geo)

**面板类升档禁单挂焦点事件，须有用户意图同义的旁路信号兜底** — 现象: BACK 收键盘/降档后再点搜索字段，键盘能弹、面板纹丝不动（用户感知「不搜索就开不了搜索下功能」）| 根因: 升档入口唯一挂 onFocusChanged(isFocused)——降档不清焦点（仅 HIDDEN 清），字段已持焦点时再点无焦点事件，升档通道死锁 | 处置: 补 IME 可见性驱动升档（折叠档+键盘弹起=自动升展开档，snapshotFlow 组合期读值 + LaunchedEffect(imeVisible)），键盘弹起=要输入的旁路信号 | 回归: 真机 geo 面板「BACK 降档后重点字段再点必升档」动线 (Ref: misc)

**第三方 SDK 离线 AAR 的 jni/ abi 面须与目标设备核对** — 现象: 模拟器（x86_64）升级高德 11.3.300 合并 AAR 后地图页纯黑（中央区 RGB=(0,0,0)），冷启非地图页正常；logcat 循环 UnsatisfiedLinkError（GLMapEngine.nativeMainThreadTrigger / AMapNativeGlOverlayLayer.nativeDestroy）| 根因: 官网 11.3.300 离线 AAR 的 jni/ 只带 arm64-v8a + armeabi-v7a，无 x86_64——APK lib/x86_64 缺 libAMapSDK_MAP so，模拟器 GL native 层缺失致渲染黑屏（9.8.3 旧离线件带 x86_64 所以此前正常）；真机 arm64 不受影响 | 处置: 接受模拟器地图黑图为已知限制（语义树冒烟不受影响，仅底图渲染不可见）；SDK 命名陷阱同录：OfflineMapProvince.getCompleteCode() 大写 C、OfflineMapCity.getcompleteCode() 小写 c，两类不一致须分别显式调用 | 回归: 真机 PLQ110 底图渲染非纯黑 + 冻结④ 8 Port 门禁 (Ref: misc)

## ui（用户层 · 2026-10-24 归并自 ui-console/calculator，2026-10-27 续归）

**push 路由须有 Material/Scaffold 祖先（Flutter 3.47+ 路由不再代包）** — 现象: 页面 push 后整页红屏 No Material widget found | 根因: Flutter 3.47 起 `MaterialRouteTransitionMixin.buildPage` 只包 Semantics 不再包 Material，无 Scaffold 的页面直接 push 缺 Material 祖先 | 处置: capabilities_page.dart 域卡 push 处 `Scaffold(body: pages[domain])` 收口 | 回归: U15 真机点击四域卡进子页 (Ref: push-route-no-material)

**release 包 InkWell 失效须查 Material 祖先** — 现象: release 真机点域卡无反应、无水纹 | 根因: InkWell 要求 Material 祖先做 hit-test，SectionCard 是纯 Container+BoxDecoration，release 包 assert 剥离后静默失效 | 处置: capabilities_page.dart _DomainCard 给 InkWell 包 MaterialType.transparency | 回归: U15 真机点击四域卡进子页（待补 widget 测试钉子）(Ref: hub-inkwell-material)

**maxLines:1 的 TextField 被框架强插 singleLineFormatter，粘贴拦截须走入口层** — 现象: Flutter TextField(maxLines:1) 粘贴多行文本换行被静默剥掉，TextInputFormatter 的 formatEditUpdate 收不到含换行的值，粘贴裂变拦截全链失效 | 根因: EditableText 构造器在 maxLines==1 时无条件把 `FilteringTextInputFormatter.singleLineFormatter` 前插到用户格式器之前（editable_text.dart），框架级过滤先于一切用户代码 | 处置: 放弃 formatter 路线，改在粘贴动作入口拦截——contextMenuBuilder 替换粘贴按钮，先 Clipboard.getData 判多行走裂变事务、单行放行 state.pasteText；控制器监听层兜底程序化直写 | 回归: test/block_canvas_test.dart 粘贴入口拦截+直写兜底两用例 (Ref: calculator)

**横向滚动视口禁给 infinity 内容宽** — 现象: 进入计算器页整页空白，日志 BoxConstraints forces an infinite width（RenderCustomPaint, w=Infinity）| 根因: 横向 SingleChildScrollView 的内容 SizedBox 在未落笔时给 double.infinity 宽——横向滚动视口禁无限宽约束，performLayout 断言炸掉整帧 | 处置: 内容宽度用 LayoutBuilder 取视口 maxWidth 做有限初值；凡横向书写带/画布类组件禁给 infinity 内容宽 | 回归: test/calculator_page_test.dart（页首帧可构建 widget 测试）(Ref: ui-console)

**AppBar 标题槽位禁放裸 InkWell，关键导航点击用 GestureDetector(opaque)** — 现象: AppBar 标题槽位（centerTitle 的 title widget）内 InkWell onTap 真机（PLQ110/ColorOS）点不响应，同 AppBar 的 TextButton 正常；widget 测试 tester.tap 一切正常 | 根因: InkWell 的 tap 竞技场在 AppBar 标题槽位真机环境不稳（Impeller/平台手势细节，宿主机无法复现），命中域也偏窄（仅文本+padding）| 处置: 标题类点击直接用 GestureDetector(behavior: HitTestBehavior.opaque)——不依赖 Material 水纹、命中域整个 Padding 区域；不要在 AppBar title 槽放裸 InkWell 承载关键导航 | 回归: test/calendar_year_view_test.dart（点标题进/出年视图两用例）+ 真机点标题切换实测 (Ref: ui-console)

**同一状态量只许一个单位域，跨域换算必须显式归一** — 现象: BottomSheetPanel nestedScroll 桥接真机全路径无效，插桩见 h(0..2 档位分数) 与 collapsedPx(196 像素) 直接比较、snapTo 冲至 Constraints FATAL（height 263567）| 根因: 档位分数域与像素域混用——heightAnim.value 是档位分数（0=折叠/1=展开/2=全屏），桥接按 px 常量运算，比较恒假（降档失效）或 room 无界（升档爆炸）| 处置: 桥接整体改分数域，px 增量经 range 归一（consumedPx/range），吸档目标用分数（AppComponents.kt nestedConnection）| 回归: 真机 geo 面板 P2 三手势（内容上滑吸全屏/下滑降档/拖拽升全屏）(Ref: misc)

**FocusRequester 仅注册未 attach 时 requestFocus 必崩** — 现象: 真机使用计算器即闪退，dropbox data_app_crash 五连崩 FocusRequester is not initialized | 根因: 焦点落点机制在 UI 改版后成死代码——列表行改只读后 FocusRequester 仅注册未 attach，屏级 LaunchedEffect 对其 requestFocus 必抛 IllegalStateException | 处置: 删除未挂载的 requester 注册与屏级代请求；requestFocus 只写在拥有该 requester 的组合作用域内（该组合应用后 effect 才运行，天然已挂载）| 回归: 真机计算器裂变/插入/建块流 pid 存活 + logcat FATAL=0 (Ref: misc)

## kotlin（Dart→Kotlin 移植与 :core 构建 · 2026-11-10 归并自 native-migration）

**自定义异常非空消息须独立字段承载，禁依赖 Throwable.message** — 现象: WeatherFail 继承 Exception 后 e.message 为 String? 平台类型，构造非空 WeatherError 编译报 mismatch；对全文件批量替换 e.message→e.detail 又误命中普通 Exception catch | 根因: JVM Throwable.getMessage() 返回 String?，自定义异常非空消息需独立字段承载；文本批量替换不区分 receiver 类型 | 处置: 异常加独立非空 val detail 承载消息；批量替换前先限定目标类型。移植纪律——异常消息非空透传禁用 Throwable.message（入非空形参须 `e.message ?: ""`）| 回归: 移植纪律条款 (Ref: native-migration)

**独立 native Gradle 工程构建三坑** — 现象: 独立 `native/` Gradle 工程 `:core` 构建连环失败——① `:core:compileClasspath` 报 "Cannot resolve kotlin-stdlib ... no repositories are defined"；② `:core:compileTestKotlin` 报 "No matching variant of junit-jupiter ... consumer needed a platform"；③ 移植代码 `x.abs()` 报 Unresolved reference（且把 `:core` 放进 Flutter `android/` 根时 `absoluteValue` 亦 unresolved）| 根因: ① `settings.gradle.kts` 的 `pluginManagement.repositories` 只解析【插件】，依赖解析须根 `build.gradle.kts` 的 `allprojects { repositories { google(); mavenCentral() } }`；② JUnit 5 的 BOM 是 `org.junit:junit-bom`，`org.junit.jupiter:junit-jupiter` 是【聚合库】非 BOM，`platform()` 误用聚合库即 variant 不匹配；③ Dart 成员方法 `x.abs()` 在 Kotlin 无对应，须 `kotlin.math.abs(x)`（顶层函数，与 sin/cos/sqrt 同包）；`:core` 放进 Flutter 根会因 AGP built-in-Kotlin 干扰纯 jvm 模块 stdlib，故移植落点须独立零 Flutter 工程 | 处置: 独立 native 工程根 build.gradle.kts 必写 `allprojects { repositories }`；JUnit 5 用 `platform("org.junit:junit-bom:x")` + `testImplementation("org.junit.jupiter:junit-jupiter")`；Dart→Kotlin 数学一律 `kotlin.math.*` 顶层函数；`:core` 独立成工程，禁进 Flutter 根 | 回归: `native/gradlew :core:test` 11 例全绿 (Ref: native-migration)

**Dart→Kotlin 数学 API 形状差异** — 现象: Dart→Kotlin 移植报编译错——`i.isEven` Unresolved、`kotlin.math.log(...)` Unresolved、`x.abs()` 成员调用无对应 | 根因: Kotlin 与 Dart 的数值标准库 API 形状不同——Kotlin 无数值奇偶扩展、自然对数函数名是 `ln`（`log2`/`log10` 另计）、取绝对值/三角/对数都是 `kotlin.math` 顶层函数而非成员 | 处置: Dart→Kotlin 数学移植一律查 `kotlin.math` 顶层函数（`abs/sin/cos/tan/ln/sqrt/pi`，pi 常量名 `PI`）；奇偶用 `x % 2 == 0`；Dart record `(a,b)` → Kotlin `Pair`（`.first/.second`）；`Uri.https(host,path,map)` → `URLEncoder.encode` 手动拼 query（测试侧 `URLDecoder.decode` 反解）；Dart `int/int` 整除 → Kotlin `int/int` 亦整除（勿误用 `Math.round`）| 回归: `native/gradlew :core:test` 24 例全绿 (Ref: native-migration)

**kotlin.math 扩展函数与 smart-cast 移植坑** — 现象: 模块 #3（表达式内核）移植编译错——`kotlin.math.pow(a,b)`/`sign(a)` 全限定 2 参调用 Unresolved；`a.round()` Unresolved；`e.abs()`（Int 成员）Unresolved；`import kotlin.math.e`/`pi` Unresolved；`bd.toIntExact()` Unresolved；`r.error!!.x` 首处 `!!` 被报「多余」，删光后反而全报 "needs !!" | 根因: ① `kotlin.math.pow/sign` 是**扩展函数**（`Double.pow(other)`/`Double.sign`），须 receiver 形式 + import；② kotlin.math 无 `Double.round()`，仅 `roundToInt/roundToLong/roundToDouble`，「取整回 double」用 `kotlin.math.round(a).toDouble()`；③ 本环境（Kotlin 2.4.0/AGP 9.1）Int 的 `abs()` 成员不解析，用 `kotlin.math.abs(e)` 裸调用；④ `kotlin.math.e/pi` 顶层 import 不解析，用十进制字符串字面量；⑤ `BigDecimal.toIntExact()` 不存在→`intValueExact()`；⑥ Kotlin smart-cast：**首个 `x!!`**（x 为 val 属性）把同作用域后续访问传播为非空，但 JUnit 断言（无 contract）**不**触发 smart-cast | 处置: 错误断言统一 `val err = r.error!!` 局部非空变量再引用 `err.*`（一处 `!!`、0 警告）| 回归: `native/gradlew :core:test` 130 例全绿 0 警告 (Ref: native-migration)

**Kotlin 标识符/正则/时区 API 移植坑** — 现象: 模块 #4（日历内核）移植连环错——`"$lunarYear年"` 报 Unresolved reference 'lunarYear年'；反引号测试名含 `00:00`/`3/9` 报 "Name contains illegal characters"；`assertThrows(X::class.java){}` 参数类型不匹配；`assertEquals(a,b,reason = d)` 报 "Named arguments are prohibited for non-Kotlin functions"；正则捕获组漏抄运行期 `groupValues[1]` IndexOutOfBoundsException；`ZoneRules.isDaylightSavings(localDate)` 参数不匹配；`kotlin.math.floorDiv(a,b)` 全限定 2 参 Unresolved | 根因: ① **中文（CJK）字符是 Kotlin 合法标识符字符**，字符串模板 `$var` 后紧跟中文会被并入变量名，须 `${var}年`；② 反引号标识符放行全角中文标点，但**半角 `:` `/` 等仍非法**；③ `org.junit.jupiter.api.assertThrows` 是 Kotlin reified 扩展（无 Class 形参），Class 式调用须 `import org.junit.jupiter.api.Assertions.assertThrows`；④ Java 方法不接受 Kotlin 命名参数，JUnit message 用第 3 位置参；⑤ 正则捕获组属行为契约须逐字移植，编译期不报错、运行期才炸；⑥ `isDaylightSavings` 收 `Instant` 非 `LocalDate`；DST 敏感缩写须 `TimeZone.getDisplayName(dst, SHORT, locale)`（`ZoneId.getDisplayName` 是静态通用名，永远 EST 不随 DST 变）；⑦ `kotlin.math.floorDiv` 是扩展函数，用 `java.lang.Math.floorDiv`（Dart `~/`/`%` 的 floor/欧几里得语义一律对齐 `Math.floorDiv/floorMod`）| 处置: 同根因逐条对应写法 | 回归: `native/gradlew :core:test` 175 例全绿 0 警告 (Ref: native-migration)

**gson 归一数值形状与出参键集契约** — 现象: 模块 #8（4 域领域网关）测试移植反复踩同类坑 11 例挂——`assertTrue(cond, reason = ...)` 报 "Named arguments are prohibited"（lessons 已记仍复犯）；反引号测试名再踩半角 `.` `/`；gson 归一后 Int 走 JSON 变 Long，`assertEquals(1.0, j["count"])` 全线类型不匹配；DateMath.holidaysIn 曾简化为返回 typed HolidayEntry 全字段，出参多带 type/description 与 Dart 契约不符 | 根因: ① Java 静态 API 的 message 永远用**位置参**；② 测试名含数值/URL 须转写；③ gson 归一规则：**整数 → Long、带小数/指数 → Double**；④ 出参 map 键集是契约，typed data class 直序列化 ≠ Dart 的手挑字段 | 处置: 写移植测试前先全局 grep `reason = ` 清零；测试名含数值/URL 先转写（点→空格、斜杠→「X 月 X 日」）；JSON 数值断言一律显式 `L`/`.0`；**凡 Dart `{'date':..,'name':..}` 手挑出参必须照抄键集** | 回归: `native/gradlew :core:test` 364 例全绿 0 警告 (Ref: native-migration)

**Kotlin 语法三小坑：嵌套块注释 / to 与 Elvis 优先级 / linkedMapOf 推断** — 现象: 模块 #7（MCP 内核）移植三坑——KDoc 写 `` `docs/product/*.md` `` 后整文件报 "Missing '}'"（报错行号远离开启点）；`"instructions" to a ?: b` 报 "Argument type mismatch: actual type is 'Serializable'"；`linkedMapOf(...)` vararg 推断偶发失败 | 根因: ① **Kotlin 块注释可嵌套**——注释文本里的 `/*`（如通配符 `*.md`）会真开一个嵌套块，须配对 `*/` 才闭合；② 中缀 `to` 优先级**高于** Elvis `?:`，`"k" to a ?: b` 解析为 `("k" to a) ?: b`；③ 多对 `linkedMapOf(...)` 的 vararg Pair 类型推断可失败 | 处置: 注释内不要写 `/*` 字面量；含 elvis 的 pair 值必须加括号 `"k" to (a ?: b)`；保险写法显式 `linkedMapOf<String, Any?>(...)` | 回归: `native/gradlew :core:test` 218 例全绿 0 警告 (Ref: native-migration)

**纯 JVM 模块 HTTP 传输层禁押 JDK 专有 API 与第三方内嵌 server** — 现象: 纯 JVM 模块的 HTTP 传输层三连败——① com.sun.net.httpserver（JDK 内置）真机 NoClassDefFoundError 闪退；② NanoHTTPD 2.3.1 hostname 被引擎忽略、必然绑全接口（*：port），违反「仅绑回环」拍板；③ smart-http 1.1.21 在 Android 监听存在但 accept 永不派发（无声挂起），另 h2c Upgrade 请求触发内部 NPE | 根因: ①「JVM 测试全绿」掩盖 Android 运行时 API 差异——com.sun.* 与 NIO AIO（AsynchronousChannelGroup）在 ART 均不可用；② 第三方内嵌 server 的平台兼容性与绑定面未经真机实证，README 承诺不可信；③ JDK HttpClient 默认发 h2c Upgrade，smart-http 标记 HTTP_2 类型但实现烂尾 | 处置: HTTP 传输层定版自研 mini HTTP（java.net ServerSocket 阻塞 BIO、仅绑回环、零依赖，HTTP/1.1 + Content-Length + keep-alive + Expect:100-continue）；测试客户端强制 HTTP/1.1 | 回归: 真机走查 #4 全链（bind ::ffff:127.0.0.1 + 401/200/202/错误模型化）(Ref: native-migration)

## ui-rewrite（R8/Release 变体  2026-11-11 归并）

**纯 JVM 单测全绿掩盖 Android 运行期缺失 API（java.net.http）** — 现象: R8 minifyReleaseWithR8 报 Missing class java.net.http.*，天气/高德/ICS/自更新出网四处全部走 SimpleHttp 的 JDK HttpClient | 根因: java.net.http 只存在桌面 JDK，Android ART 无此包；纯 JVM 单测全绿掩盖运行期 NoClassDefFoundError（与 com.sun.net.httpserver 同类） | 处置: SimpleHttp 与 UpdateService.downloadApk 统一改 HttpURLConnection（手动 gzip 解压、禁自动重定向、读 4xx 错误体），超时统一抛本仓 HttpTimeoutException | 回归: 出网四域单测全绿 + assembleRelease 含 R8 全绿 + 真机 G0 门复验出网四处 (Ref: ui-rewrite)

**debugImplementation 依赖禁被主源码直接 import（Release 变体从未编译过）** — 现象: :app:assembleRelease 报 Unresolved reference 'appdebugbridge'（5 处 import / 6 处符号） | 根因: app-debug-bridge 是 debugImplementation 依赖，主源码 GoodToolsApp.kt 直接 import 其类，release sourceSet 编译期无该类；日常只跑 Debug 包与 :core:test 掩盖了 Release 变体从未编译通过 | 处置: 桥接实现拆到 app/src/debug 与 app/src/release 两个 sourceSet（release 空实现），主源码只调 DebugBridgeInstaller.install，零引用桥接类 | 回归: ./gradlew :app:assembleRelease 全绿（pre-commit-gate 增 Release 编译门禁后纳入） (Ref: ui-rewrite)

**grep|while 子 shell 吞计数 → 机械护栏假绿（违例打印了却 exit 0）** — 现象: arch-guard.sh K2/K3 违例逐行打印到 stderr 却仍输出 OK 且 exit 0（护栏假绿） | 根因: `grep ... | while read` 的 while 跑在管道子 shell，`report()` 里的 `VIOLATIONS++` 不会回写父 shell，末尾 `[ "$VIOLATIONS" -gt 0 ]` 恒为 0；金丝雀只校验"打印了 K<n> 明细"、未校验退出码，故自测同样漏过 | 处置: 所有检测循环改进程替换 `done < <(grep ...)` 让 while 留在主 shell（K1–K5 统一）；注释行（`//`、`/*`、`*` 开头）在 check_line 豁免，K3 正则加词边界排除 `BackHandler(`；基线路径在 `cd "$ROOT"` 之前解析为 `$SELF_DIR` 绝对路径，修 `--root` 跨目录调用的 exit 2 | 回归: `toolbox run arch-guard --self-test` + 隔离坏样本目录跑 `--all --json` 断言 exit 1、好样本 exit 0；规则正文 coding-standards.md §10.2 明写"检测循环禁走 grep|while 管道" (Ref: ui-rewrite)

**Kotlin 2.4 Compose Gradle 插件稳定性配置 API 换复数形式** — 现象: `stabilityConfigurationFile.set(...)` / `enableStrongSkippingMode.set(true)` 报 deprecated script compilation error，`stabilityConfigurationFiles.add(file(...))` 报 None of the following candidates applicable | 根因: Kotlin 2.4 Compose Gradle 插件用复数 `ListProperty<RegularFile>` 取代单文件 API，Strong Skipping 已默认开启；`add()` 只收 `RegularFile`/`Provider<out RegularFile>`，`project.file()` 返回普通 `File` 类型不匹配 | 处置: 改 `stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))`；报告开关用 `-PcomposeReports=true` 包住 `metricsDestination`/`reportsDestination`，默认关闭不拖慢编译 | 回归: `toolbox run compose-stability`（裸跑生成 + 阈值断言）与 `--self-test`；口径见 docs/project/compose-stability.md (Ref: ui-rewrite)

## baseline-profile（Baseline Profiles 工具链 × AGP 9 · 2027-01-01 归并）

**androidx.baselineprofile 1.5.0 × AGP 9.1 接入四坑** — 现象: com.android.test 模块配置报 `Unresolved reference 'managedDevices'`，改 `testOptions.managedDevices` 后 `'devices'` 仍 Unresolved；StartupBenchmark 编译报 `CompilationMode.BaselineProfile` 与 `device`/`waitForIdle` Unresolved（而 `pressHome` 正常）；`generateBaselineProfile` 报 `No connected devices`（GMD 任务未注册）| 根因: ① AGP 9 移除旧 GMD DSL 位，新家 = `testOptions.managedDevices.localDevices`；② benchmark 1.5.0 移除 `CompilationMode.BaselineProfile` 嵌套类（BaselineProfile 编译模式 = `Partial(baselineProfileMode=...)`）；③ `MacrobenchmarkScope` 的 UiDevice 面上移父类 `androidx.test.uiautomator.UiAutomatorTestScope`，且 benchmark-macro POM 对 uiautomator 非 compile scope 传递——编译期父类缺失致继承成员全 Unresolved，须显式 `implementation("androidx.test.uiautomator:uiautomator:2.3.0")`；④ 插件 1.5.0 未向 AGP 9 内置测试平台注册 GMD 生成任务 | 处置: GMD DSL 落 localDevices；Partial 构造替代嵌套类；显式补 uiautomator 编译依赖；生成走手动模拟器（`emulator -avd pixel35 -no-window` + connected 路径）| 回归: `baselineprofile/build.gradle.kts` 四处注释 + AGP 9 系接 baselineprofile 插件按此排雷 (Ref: misc)

## 待归并（inbox）

（空——2027-01-01 归并进 baseline-profile 节）

