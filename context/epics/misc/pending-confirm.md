---
pending-confirm: misc
format: v1
---

# misc · 决策点台账

## C1 [2027-01-01] Baseline Profiles 接入方案与新依赖放行（启动优化体检轮）
- **背景**：启动体检轮（用户拍板方向 = Baseline Profiles，12-25 收官留下的唯一候选）。现状零基建（无 profileinstaller / 无插件 / 无 macrobenchmark 模块）。分发走 R2 自更新 sideload——无 Play Cloud Profiles 兜底，profile 必须打进 APK，且**每次自更新安装后首跑都是冷 dexopt**，profile 对首跑收益最大（核心价值主张）。
- **方案 A（默认建议）**：标准链路——新 `:baselineprofile` 测试模块（com.android.test + androidx.baselineprofile 插件）+ `:app` 挂插件 + 3 个新依赖（androidx.baselineprofile 1.5.0 / profileinstaller 1.4.1 / benchmark-macro-junit4 1.5.0，全 androidx 官方稳定件）+ StartupBenchmark（startup 型）测试面 + 生成产物入库、release 自动打包。零运行时业务代码改动，无 R1-R7 接触面。
- **方案 B（降级预案）**：手写 `app/src/main/baseline-prof.txt`——零新依赖，但规则人工维护、无测试面、覆盖不可信；仅在插件与 AGP 9.1 实证不兼容时启用，标 PATCH。
- **风险**：baselineprofile 插件 1.5.0 与 AGP 9.1 兼容性待本地实证（androidx 源码 diff 显示已分支化修复 + 1.5.0 notes 提及兼容内置测试平台，倾向已兼容）。
- **状态**：✅ 已裁决（2027-01-01 方案 A 放行，C2 随案确认）——已实施：模块/插件/依赖/GMD 全落位，生成与测试面跑通，产物入库。实证补录：兼容性过关（配置+编译+生成全绿），但插件未注册 GMD 任务 → 生成走 C2 降级路径

## C2 [2027-01-01] profile 生成设备路径（并入 C1 确认）
- **背景**：当前无真机在线；本地有 android-35/google_apis/x86_64 镜像 + emulator。
- **默认建议**：GMD（Gradle Managed Device）走本地镜像跑生成；首次需联网补装 android-35 platform 组件；失败降级手动 emulator + 连接设备模式生成。
- **状态**：✅ 已裁决——GMD 任务未注册（插件 1.5.0 × AGP 9 第二层缺口，lessons 待归并区 [baseline-profile] 有录），按预案走降级路径：手动 pixel35 模拟器 + connected 路径生成成功

## C3 [2027-01-01] ParamUpdate 字段合并助手 API 风格（G5 收敛第二步）
- **背景**：ParamReader 唯一解析实现已落地（12 文件迁移、门禁全绿）。update 型 Actor（GeoMarkerActors.markerUpdate 每字段 6~8 行"var + let + return fail"样板，16 字段实体 ≈ 100 行）的样板削减需 API 拍板。
- **方案 A（默认建议）**：异常流——`ParamUpdate` 助手（`mergedStr/mergedDbl/mergedBool` 等，缺省不动、显式提供则校验），校验失败抛 `ParamException(code, message, suggestion)`，Actor 方法体统一一层 `catch (e: ParamException)` 转 `UserCommandResult.failure`；catch 仅捕 ParamException，其他异常照常上抛（fail-closed 不吞）。字段级一行化，markerUpdate 预估 -40% 行数。
- **方案 B**：保持现有显式 `?: return fail(...)` 风格，仅把高频三行模板（`as? String ?: return fail`）收成 `optStr` 调用——零新控制流，但削减幅度有限（~20%）。
- **影响面**：仅 service 层 update 型 Actor 内部实现；errorCode 与测试断言行为不变；K6 端口冻结不涉及。
- **状态**：✅ 已裁决（2027-01-01 方案 A 放行）——已实施：ParamException/ParamUpdate（reqStr/mergedStr/mergedDbl/mergedBy）+ paramGuarded 落 `core/action/ParamReader.kt`；markerUpdate 重写为异常流（note/groupId「键存在即动、显式 null = 清除」语义保真）；ParamUpdateTest 9 例 + GeoMarkerUpdateNullClearTest 5 例钉子全绿

## C4 [2027-01-01] 超标文件拆分排期（index.md §4.2 首次如实登记的三件）
- **背景**：GeoScreen.kt 1585 / CalendarScreen.kt 944 / GeoTool.kt 851（软红线 800）。评估结论：大文件是后续 geo/日历迭代的主要阻力；超标清单 2027-01-01 已补登（只减不增纪律从此生效）。
- **默认建议**：GeoTool 拆分（W 档子操作 Marker*/Group*/Track* 10 个独立成 `GeoMarkerWriteTool.kt` 类文件）随下一次 geo 功能迭代顺带做（避免纯重构轮）；GeoScreen 按底部面板域拆分，随 UI v2 后续批次；CalendarScreen 优先级最低（结构尚可）。
- **状态**：✅ 已裁决（2027-01-01 排期生效，用户拍板用默认建议）——非独立重构轮：GeoTool → 随下次 geo 功能迭代；GeoScreen → 随 UI v2 后续批次；CalendarScreen → 最低优先。index.md §4.2 只减不增纪律随拆分逐件销账
