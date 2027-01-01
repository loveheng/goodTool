---
dev-loop: devlog
format: v1
epic: misc
total-merged: 4
last-merge: 2027-01-01
---
- [2027-01-01] [变更]: 债 D7 清扫（ai-sideeffect-guard §4 基线评估）：7 处 DEGRADE 逐处核读定性「有意降级·低危」零高危零瞒报（草稿保存可见提示 / fg_unavailable fail-open / 和风缓存回放×3 / ICS 空表+Composite 回落）；补齐全部标记日期指纹（git -S 查引入日期 11-10/11-11/12-30）；登记 .degrade-whitelist 7 条（行内容单面正则——dscan is_whitelisted 为「路径或命中行」单面 search，双面形态两边都不中）。附带修复全局池 dscan 盲区：degrade-scan.py LANG_EXT 缺 kt（全 Kotlin 仓标记层/形状层空转）——补 "kt": "kt" 仅开标记层（形状层 catch-family 对 android.util.Log.w 会误报「仅日志吞」，待专项补 Kotlin 形状正则再放开），self-test 过
- [2027-01-01] [验证]: dscan --self-test OK；dscan 复跑 = 7 处标记全命中 → 白名单抑制 7 → exit 0（「未发现静默降级，抑制 7 处已知项」）；:app:compileDebugKotlin :core:compileKotlin 全绿（注释行修改零破坏）
