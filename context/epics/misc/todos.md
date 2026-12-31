---

# misc · 域内待办
- [ ] [2026-12-31] (测试) (层:L3) (重:轻) [geo::done 转办] 调试桥自动化不可达面（需求驱动才修，无排期）：①画布 native 层语义投影——marker/POI 图标为高德 native GL 渲染不在 Compose 树，桥按名点标需 goodTools 侧做 marker 语义投影（真实工程量）；②注入手势怪癖——input swipe 不触发 Compose drag（满滑删除/徒手画线不响应），部分 FAB 桥 tap 语义消费无效果；整改方向=桥侧 dispatchTouchEvent 速度剖面注入（中等复杂度）(src: ai, geo::done 转办)
