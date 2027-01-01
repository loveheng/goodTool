---
dev-loop: devlog
format: v1
epic: misc
total-merged: 4
last-merge: 2027-01-01
---
- [2027-01-01] [变更]: 债 D7 清扫（ai-sideeffect-guard §4 基线评估）：7 处 DEGRADE 逐处核读定性「有意降级·低危」零高危零瞒报（草稿保存可见提示 / fg_unavailable fail-open / 和风缓存回放×3 / ICS 空表+Composite 回落）；补齐全部标记日期指纹（git -S 查引入日期 11-10/11-11/12-30）；登记 .degrade-whitelist 7 条（行内容单面正则——dscan is_whitelisted 为「路径或命中行」单面 search，双面形态两边都不中）。附带修复全局池 dscan 盲区：degrade-scan.py LANG_EXT 缺 kt（全 Kotlin 仓标记层/形状层空转）——补 "kt": "kt" 仅开标记层（形状层 catch-family 对 android.util.Log.w 会误报「仅日志吞」，待专项补 Kotlin 形状正则再放开），self-test 过
- [2027-01-01] [验证]: dscan --self-test OK；dscan 复跑 = 7 处标记全命中 → 白名单抑制 7 → exit 0（「未发现静默降级，抑制 7 处已知项」）；:app:compileDebugKotlin :core:compileKotlin 全绿（注释行修改零破坏）
- [2027-01-01] [变更]: G5 参数解析收敛：5 份平行宽容解析实现（CategoryToolFace.parseDouble/parseInt/parseBool、GeoTool.num、GeoFavoriteActors.asDouble、WeatherCityActors.asDouble）收编为 core/action/ParamReader.kt 唯一实现 + optStr；12 文件调用点迁移（含 GeoMarkerTool 消除 tools→service 反向依赖）；String 解析统一 trim（宽松超集）；新增 ParamReaderTest 5 例契约钉子
- [2027-01-01] [验证]: ./gradlew :core:test :app:testDebugUnitTest → BUILD SUCCESSFUL 全绿（首跑 1 例失败系新测试钉子笔误 parseInt trim 断言反写，修正重跑通过）
- [2027-01-01] [变更]: C3 方案 A 落地（用户拍板默认建议）：ParamException/ParamUpdate（reqStr/mergedStr/mergedDbl/mergedBy）+ paramGuarded 落 ParamReader.kt；GeoMarkerActors.markerUpdate 重写为异常流——字段合并样板 var+let+return fail 收敛为助手一行化，note/groupId「键存在即动、显式 null=清除」与 rating「显式 null 不动」语义保真钉死（GeoMarkerUpdateNullClearTest）；C4 排期生效登记 pending-confirm
- [2027-01-01] [验证]: ./gradlew :core:test :app:testDebugUnitTest → BUILD SUCCESSFUL 全绿（新增 ParamUpdateTest 9 例 + GeoMarkerUpdateNullClearTest 5 例；首跑编译错系 JUnit assertThrows 非 reified 误用，改 Jupiter Kotlin 扩展后过）
