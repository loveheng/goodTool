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
