---
dev-loop: memory
format: v1
epic: geo
total-merged: 2
last-merge: 2026-12-31
state: maintenance
---

# geo

- [挂载] docs/project/geo.md（个人地理标注增强设计稿；§7 决策日志已随 ::done 归档至 2026-12-31）
- [状态] 维护态（2026-12-31 ::done 结算）：v0.1.5 (59) 已发布上 R2（sha 36c54639…a876，含竞态修复重发）；发布链/真机/模拟器证据链全绿
- [架构] 坐标归一：入参默认 WGS-84，请求高德前统一 GCJ-02（SubAction 入口）；错误一律 machine-code fail-closed；定位 fail-closed 四档（NO_PERMISSION/SWITCH_OFF/NO_FIX/UNAVAILABLE）+ IP 兜底；冻结④ 9 Port
- [UI] AmapMapCanvas 高德原生画布（flutter_map 已退役）；标记类别分节+满滑即删（无确认无撤销，用户裁决）；测距 tab=管理面（SSOT 修正：浮钮不可达）；准星已退役；照片层=MediaStore+EXIF GPS（与收藏解耦）
- [磁力计] 离场释放+重进页首读竞态已修（readCompass 短轮询 ≤600ms）；真机方位角实测 196°；模拟器无 TYPE_ROTATION_VECTOR fail-closed=正确行为
- [KV] 损坏自愈 CorruptionHandler（数据清空换启动可用，geo_markers 同文件代价已记）；自愈后可写回归过
- [桥] Dialog/Popup 独立窗口语义采集落地（桥库 0.5.6/0.5.0，mViews 字段反射分层）；画布 native 层+注入手势怪癖=登记不可达面（转办 misc，需求驱动才修）
- [FGS] 夜间观察锚点 2026-12-31 09:04：真机 release 起 MCP 服务（KEY_ENABLED=1+restoreIfNeeded 链）；明晨核对 pid/isForeground/通知/拉回四项

## 断点
- [断点] 已完结：地理标注域交付完成（v0.1.5 上 R2，发布链/真机/模拟器证据链全绿）；桥不可达面已转办 misc
