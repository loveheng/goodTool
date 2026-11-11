# 黄金向量集（S1-4）

> 规格出处：native-migration-review §D7 / playbook §4 语义评审闸门；契约面 = `docs/project/contract-freeze.md`。期望值由**人工构造并签字**，AI 只提边界候选——对拍证明「Kotlin 实现 vs 人工期望值」一致，不证明一致地正确。

## 目录

- `vectors/<tool>.json` —— 向量文件（按工具域分文件）。
- `REVIEW.md` —— 语义评审台账（唯一签字记录处）。

## 向量文件格式（JSON 数组）

```json
[
  {
    "id": "math-calc-01",
    "action": "calc_eval",
    "params": {"expr": "0.1 + 0.2"},
    "expect": {"success": true, "numericValue": 0.3},
    "status": "pending",
    "note": "Decimal 主链路精确性（人工候选）"
  }
]
```

- `expect` 为**子集匹配**：期望键的值与实际结果逐键相等（数值容差 1e-6）；结果多出的键不参与比对。
- 错误向量：`expect.success=false` + `expect.codeContains="UNEXPECTED_TOKEN"`（code 为 `category.action: CODE` 前缀格式）。
- `status` 三态：`pending`（候选，未跑）/ `signed`（人工签字，对拍强制）/ `rejected`（评审否决，不跑）。

## 闸门协议

1. AI 提边界向量候选（`status: pending`）→ 2. 人工在 REVIEW.md 逐条判「合法 / 拒绝 / 忽略」并签字 → 3. 签字后置 `signed`，GoldenVectorTest 对拍强制（对不上即红灯）→ 4. 拒绝码集合变更走契约评审（contract-freeze.md）。

## harness

`core/src/test/kotlin/.../golden/GoldenVectorTest.kt`：只对拍 `signed` 向量；文件中零 signed 向量时报 `FAIL 自身故障`（防向量文件沦为摆设）。
