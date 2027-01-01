---
dev-loop: memory
format: v1
epic: ui-rewrite
kind: temp
total-merged: 2
last-merge: 2026-11-14
---

# ui-rewrite（临时）

- [挂载] docs/project/ui-rewrite.md（UI v2 评估 SSOT：四根因/分页体检/四步方案/决策日志）

## 设计与评估
- UI v2 设计稿落盘（ui-rewrite.md §4）：旧版盘点 × 原生四根因交叉重设计——全局六不变式 + 七页逐页；设计裁决点三项（L3 裁剪/删块统一两拍/调试入口只留长按）随开工轮确认。
- 迁移标准外评收敛：Flutter→原生通用转换标准对本仓适配度低，可捞两条（SavedStateHandle→ui-rewrite.md G1；排印基线对齐→ui-console.md §6）。
- 迁移后验收评估与试点 playbook 落盘：docs/project/native-migration-review.md + native-migration-playbook.md；范围收敛为 S0-S3 WBS 14 任务。[SSOT修正] 旧 <评估含跨仓试点对比与就绪度> ➔ 新 <只评估本仓 + 阶段化 WBS>（Ref: ui-rewrite.md §5 决策日志）。

## 技术裁决
- Ref: ui-rewrite.md §5 决策日志（MAD 四裁决、B2 档位、日历滚动模型/天气添加城市分离/搜索面板去组件化/缩放通道收敛/IME 口径/调试桥 0.5.0 演进，2026-11-14 归并）。

## 代码增量（2026-11-11）
- R2 自更新通道移植：:core/core/update 三件 + :app UpdateInstaller（PackageInstaller）+ 权限/BuildConfig 注入链 + Runtime 装配；测试 14 例。
- :core 增量端口：CalendarSnapshotPort.feedlist()/monthOverview() +8 例测试；SettingsActors/GeoLastLocationActor 已注册核实。
- DataStore 接管 AndroidSettingsKv（MAD 裁决③）：SettingsKv 端口签名不动，runBlocking(IO) 适配，首读一次性迁移防重放；同步端口 IO 纪律落 coding-standards §3.1。
- S0 代码层完成：R8+keep 四条、debug 桥 sourceSet 拆分、FGS specialUse+POST_NOTIFICATIONS、release-r2.sh 签名守卫；:app:assembleRelease 全绿（G0 未过不发布）。

## S1/S2 代码层（完成）
- S1 六项：契约冻结 contract-freeze.md + ContractFreezeTest 7 例；K1-K6 正则护栏（arch-guard.sh）；T1-T4 类型护栏（TypeGuardTest）；黄金向量集 core/src/test/golden/（math_utility 15 条签字对拍）；S1-6 legacy-reference tag（2d93c04）。
- S2-2 地基：VM+SavedStateHandle 承载层样板（CalculatorViewModel 首造，Settings/Calendar/Geo 复用，VM 单测 16 例）；协程替裸 Handler（6 屏，K3 锁回归）；UiFeedback/UiPermission 统一组件。Weather/Status/Capabilities 评估无需 VM 化。
- S2-3：Compose 稳定性基建（compose-stability.conf + compose-stability.sh，基线 217/14/335）+ 设计系统三层（L1 令牌/L2 主题/L3 AppPrimitives，58 处裸 dp/sp 收编）+ coding-standards §10 四道机械门禁。
- S2-1 真机走查（UI Automator，19 项 17✓/2 软警告）等效达成 G2；S3-1 结算：review §12.4 标记清账 + 成本实测账；review/playbook/ui-rewrite 转 active。

## 对账与走查修复（2026-11-12/13）
- 人机交互评估修复（13 实机截图驱动）：H1 天气反馈横幅提页面层 / H2 年档选中分色+三方一致 / H3 地图定位 10s 看门狗；M3-M8 各页排布与图标语义修正；M1/M2 核实为误报（撤销/确认已存在）。
- 五页 parity 对账清账：地图（引擎保留+仪器件+呼吸光圈+无障碍）/日历（整月吸附+捏合+滑出动画+触觉）/计算器（沉降/裂变核实已实现，长按菜单保留）/设置（ICS 订阅补迁）/共享层（触觉现状登记+tappable 关闭）——pending-confirm 清零，parity §11 真机走查清单建立。
- 真机走查产出两实修：呼吸光圈动画循环时序 bug（四连拍 MD5 实锤）+ 地图页漏 imePadding。
- 手测反馈四轮打磨（日历为主）：滚动跳变（分隔签恒占位）/捏合并行互斥/甩出升档移除/滑删阈值提高；月界苹果式完整 6 行网格+邻月补位格空白+分段标题数字纵滚（titleContent 槽，年/月字符静态）。
- 走查自动化基建：ui_walkthrough.py 收编 adb 链（wait_until/goto_domain/dismiss_keyboard/set_alphabet_keyboard 等原语，仅失败留证）；debug-regression 项目工具登记；app-debug-bridge 0.4.7→0.5.0（视觉回归/降级收紧/自愈锚点/采集器下沉 artifact，宿主新端口未接线行为不变）；0.5.0 真机四项全绿 + scenario/replay 双绿。
- IME 口径定版（e2e 机型）：manifest adjustResize + 根布局 imePadding 缺一不可；表单 IME 问题走键盘流（imeAction 链）而非几何避让（Ref: ui-rewrite.md §5）。

## 尾巴收口与结算（2026-12-30~2027-01-01）
- DEGRADE [fg_unavailable] 透出落地：McpController.enable 补 lastError+notifyListeners，调试页状态行可见（v2 §4.6）；滚动接力链经对账已实现清除；测试加固经对账事实收敛（VM/端口测试 6 文件 36 例 > 30 例）。
- binder 断连半条已随 BinderStatusPort 落地清除（:core 端口 + StatusScreen 消费 + GoodToolsRuntime 装配单点）。
- UNCERTAIN 4 处删标结算（AmapLbsPort 搜索/AmapMapCanvas 渲染手势/GoodToolsApp 桥锚点/CalendarScreen 滚动接力链）——实证 = 2026-12-30 模拟器+真机双平台复验五项 ✓ + 真机四轮打磨；白名单失效行（GeoTool.kt 文案）清理，uscan stale_whitelist=0。
- 2027-01-01 用户授权按序收尾，临时 epic 归档终态；:app:compileDebugKotlin + :core:test + :app:testDebugUnitTest 全绿。

## 断点
- [断点] 已完结：UI v2 迁移评估与实施随 native-migration 收官；UNCERTAIN 全量结算删标、binder 断连半条随 BinderStatusPort 落地清除；2027-01-01 归档终态。
- S2-2 页级 VM 化完成（2026-11-11）：三屏复用样板，VM 单测 16 例，门禁全绿（详情 Ref: devlog 2026-11-11 归并批次）。
- S1 六项完成（S1-5 基线采集器需真机跳过待补验，G0 真机门同）。G0/G1 未过前不发布 Release。
