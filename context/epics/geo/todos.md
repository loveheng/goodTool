---
memo: todos
format: v3
epic: geo
---

# geo · 域内待办
- [ ] [2026-12-30] (测试) (层:L3) (重:中) 调试桥语义盲区（2026-12-30 三轮复验，模拟器+真机 PLQ110）：①语义可达正控全过——FAB label/搜索框 testTag/结果卡/收藏按钮/状态胶囊/管理卡本体/编辑标记/已删除标记胶囊（12-30 早间「管理卡零语义、无删除动作」结论系 0 标记态误判，真机有卡后语义+编辑+删除闭环全通）；②Compose Dialog 弹窗层盲区已修（2026-12-31 桥侧整改落地：采集器补 Dialog/Popup 独立窗口枚举——直呼 stub + mViews 字段反射分层 [getViews 方法在本镜像已删]，模拟器图层弹窗语义复验 ok:True count:4；桥库 0.5.6/0.5.0 mavenLocal 重发布+goodTools 引脚已抬）；画布 native 层（marker/POI 图标）仍为已知不可达面；③注入 swipe 不触发 Compose drag（满滑删除/徒手画线），桥 tap 对部分 FAB 消费无效果（怪癖待桥侧跟进）——自动化不可达面待真机人工 (src: ai)
