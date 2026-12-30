---
memo: todos
format: v3
epic: ui-rewrite
---

# ui-rewrite · 域内待办
- [ ] [2026-12-30] (修复) (层:L4) (重:轻) binder 断连透出（剩余半条）：fg_unavailable 已随 2026-12-30 实现透出 lastError（调试页状态行可见）；binder 断连无现成状态源（McpBinderService 仅 onDestroy，无 onBind/onUnbind 状态广播），需新增 Binder 状态端口后依附调试页动工 (src: ai) (src: ai)
- [ ] [2026-12-30] (风险) (层:L2) (重:中) S2-1 UNCERTAIN 模拟器已验 3/6（2026-12-30：LbsPort 搜索 Beijing 命中 5 POI、LocationSensor geo fix 注入后已定位、SettingsKv 冷启持久化；桥锚点密度可数 geo 12/settings 11 节点）——剩余真机项：AmapMapCanvas 渲染/相机/手势手感、AndroidLocationSensor.compass 方位角、AndroidSettingsKv IO 失败路径 (src: ai) (src: ai)
