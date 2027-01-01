---
memo: todos
format: v3
epic: misc
---

# misc · 域内待办
- [ ] [2026-12-31] (测试) (候) (层:L3) (重:轻) [geo::done 转办] 调试桥自动化不可达面（并入自 geo 调试桥语义盲区条；需求驱动才修，无排期）：语义可达正控全过 + Dialog/Popup 独立窗口语义采集已于 12-31 桥侧整改落地（桥库 0.5.6/0.5.0，mViews 字段反射分层）；剩余不可达面=①画布 native 层 marker/POI 语义投影（高德 native GL 不在 Compose 树，需 goodTools 侧做投影，真实工程量）②注入手势怪癖（input swipe 不触发 Compose drag——满滑删除/徒手画线不响应，部分 FAB 桥 tap 语义消费无效果；整改方向=桥侧 dispatchTouchEvent 速度剖面注入） (src: ai, geo::done 转办)
