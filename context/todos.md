---
memo: todos
format: v2
---

# 待办列表

## misc
- [x] [2026-12-25] (依赖) (层:L1) (重:中) 16KB 页对齐适配已完成：升级高德官网三件套合并 AAR 11.3.300（arm64 so 全 16KB 对齐，含 map+search+location 类），search 9.7.1 依赖移除（类并入合并包）；AAR 装于 mavenLocal com/amap/api/3dmap/11.3.300。待办：高德 Maven Central 若发布官方 11.x aar 可回迁标准依赖；v7a so 仍 4KB（不影响 arm64 真机） (src: ai)
- [ ] [2026-11-10] (风险) 开场钩子 env-doctor 非 0：JAVA_HOME 指向 JDK21、GraalVM 无 native-image、docker 守护不可达；Kotlin/Gradle 构建前确认 JAVA_HOME，docker 仅在需要时启动 (src: ai, toolbox run-hooks bootstrap)


