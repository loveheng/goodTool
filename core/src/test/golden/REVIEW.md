# 语义评审台账（S1-4）

> 闸门协议见 [README.md](README.md)。每条向量：AI 提候选 → 人工判「合法 / 拒绝 / 忽略」并签字 → `vectors/*.json` 中置 `signed`。签字 = 确认**期望值语义正确**（非确认实现正确）。

## 待签字批次 #1（math_utility 试点，2026-11-11 AI 提名）

| id | action | 候选语义 | 期望值要点 | 人工裁决 |
|---|---|---|---|---|
| math-calc-01 | calc_eval | Decimal 主链路精确性 | 0.1+0.2 → numericValue 0.3（非浮点尾差） | ✅ 合法（签字 2026-11-11，整批） |
| math-calc-02 | calc_eval | 内联单位换算 | 320 km/h to m/s → 88.8889（±1e-3） | ✅ 合法（签字 2026-11-11，整批） |
| math-calc-03 | calc_eval | precision 控制小数位 | 100/3 precision=2 → result "33.33" | ✅ 合法（签字 2026-11-11，整批） |
| math-calc-r1 | calc_eval | 语法错误拒绝码 | success=false，code 含 UNEXPECTED_TOKEN | ✅ 合法（签字 2026-11-11，整批） |
| math-calc-r2 | calc_eval | 缺必填拒绝码 | success=false，code 含 MISSING_ARGUMENT | ✅ 合法（签字 2026-11-11，整批） |
| math-calc-r3 | calc_eval | 除零拒绝码 | success=false，code 含 DIVISION_BY_ZERO | ✅ 合法（签字 2026-11-11，整批） |
| math-unit-01 | unit_convert | 基础换算 | 1 km to m → 1000.0 | ✅ 合法（签字 2026-11-11，整批） |
| math-unit-r1 | unit_convert | 未知单位拒绝码 | code 含 UNKNOWN_UNIT | ✅ 合法（签字 2026-11-11，整批） |
| math-unit-r2 | unit_convert | 维度不匹配拒绝 | code 含 INVALID_ARGUMENT | ✅ 合法（签字 2026-11-11，整批） |
| math-list-01 | unit_list | 全维度清单 | success=true 且 dimensions 11 类 | ✅ 合法（签字 2026-11-11，整批） |
| math-list-02 | unit_list | 带 dimension 展开元数据 | dimension=speed → baseUnit m/s | ✅ 合法（签字 2026-11-11，整批） |
| math-stats-01 | list_stats | 基础统计 | [1,2,3,4] mean → 2.5 | ✅ 合法（签字 2026-11-11，整批） |
| math-stats-02 | list_stats | 高精度 Decimal 比较 | max([3, 0.999999999999999999, 1]) → "3" index 0 | ✅ 合法（签字 2026-11-11，整批） |
| math-stats-r1 | list_stats | 空列表拒绝 | success=false，code 含 MISSING_ARGUMENT（非空数组要求） | ✅ 合法（签字 2026-11-11，整批） |
| math-stats-r2 | list_stats | op 非法拒绝 | success=false，code 含 INVALID_ARGUMENT | ✅ 合法（签字 2026-11-11，整批） |

> 裁决口径：**合法** = 期望值语义与产品文档一致，签后置 signed；**拒绝** = 语义错误，改候选或废弃（status→rejected）；**忽略** = 本批不评（留 pending，不阻其余签字）。
