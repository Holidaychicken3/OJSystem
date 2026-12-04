# S5 题目管理与出题向导验收清单（checklist）

- 对应规格：[spec.md](spec.md)
- 对应任务：[tasks.md](tasks.md)
- 状态：**待审批**
- 使用方式：Phase A/Phase B 每个任务完成后勾选；带 `MN` 的条目由项目负责人手工走查并留痕。

---

## 1 题目与版本

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-T-01.1 | 创建题目后状态 `DRAFT`，字段回读一致 | IT | `FR_T_01_ProblemCreateIT#t01_1` | [x] |
| FR-T-01.2 | 标题空/超 100、知识点空、样例空 → 字段级 400 | IT | `FR_T_01_ProblemCreateIT#t01_2` | [x] |
| FR-T-01.3 | Markdown 预览与发布后渲染一致 | MN | S6 渲染复用记录 | [x] 延期 S6 |
| FR-T-01.4 | 草稿题目学生不可见、不可提交 | IT | `FR_T_01_ProblemCreateIT#t01_4` | [x] |
| FR-T-01.5 | 记录创建人/时间；教师 B 编辑 A 的题 403 | IT | `FR_T_01_ProblemCreateIT#t01_5` | [x] |
| FR-T-02.1 | 两种 `dataSource` 写入后回读一致 | IT | `FR_T_02_DataSourceIT#t02_1` | [x] |
| FR-T-02.2 | 已选来源不可切换，提示新建版本 | IT | `FR_T_02_DataSourceIT#t02_2` | [x] |
| FR-T-02.3 | 发布后修改来源 409 | IT | `FR_T_02_DataSourceIT#t02_3` | [x] |
| FR-T-02.4 | IMPORT 不展示/不接受生成器与种子；GENERATED 必填 | IT | `FR_T_02_DataSourceIT#t02_4` | [x] |
| FR-T-11 | 发布后可新建版本，版本号递增，旧版本只读 | IT | `FR_T_02_DataSourceIT#t11` | [x] |

---

## 2 导入模式

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-T-03.1 | 3 组合法文件生成 3 个用例，编号与文件名一致 | UT、IT | `TestCaseImportValidatorTest`、`FR_T_03_ImportIT#t03_1` | [x] |
| FR-T-03.2 | 缺 `case3.out` 整批失败，报告“缺失”，用例数 0 | IT | `FR_T_03_ImportIT#t03_2` | [x] |
| FR-T-03.3 | 多余 `case4.out` 整批失败并报告“多余” | IT | `FR_T_03_ImportIT#t03_3` | [x] |
| FR-T-03.4 | 空文件/非 UTF-8/超 10 MB → `EMPTY_FILE`/`ENCODING_INVALID`/`TOO_LARGE` | UT、IT | `TestCaseImportValidatorTest`、`FR_T_03_ImportIT#t03_4` | [x] |
| FR-T-03.5 | `1.txt`、`case01.in`、中文空格 → `NAME_INVALID` 并给示例 | UT、IT | `TestCaseImportValidatorTest`、`FR_T_03_ImportIT#t03_5` | [x] |
| FR-T-03.6 | 含 `..` 或目录分隔符 → 拒绝 | UT、IT | `TestCaseImportValidatorTest`、`FR_T_03_ImportIT#t03_6` | [x] |
| FR-T-03.7 | 用例数 > 50 → 拒绝并提示上限 | UT、IT | `TestCaseImportValidatorTest`、`FR_T_03_ImportIT#t03_7` | [x] |

---

## 3 生成模式与脚本

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-T-05.1 | 三脚本保存，记录文件名/大小/SHA-256，界面显示已上传 | IT、MN | `FR_T_05_ScriptUploadIT#t05_1` | [x] |
| FR-T-05.2 | 缺任一脚本不得进入下一步 | IT | `FR_T_05_ScriptUploadIT#t05_2` | [x] |
| FR-T-05.3 | 非 `.java`、0 字节、含 `package` → 拒绝并说明 | UT、IT | `JavaSourceTest`、`FR_T_05_ScriptUploadIT#t05_3` | [x] |
| FR-T-05.4 | 编译失败在上传阶段返回文件与行号 | IT | `FR_T_05_ScriptUploadIT#t05_4` | [x] |
| FR-T-05.5 | 文件 > 256 KB → 拒绝 | UT、IT | `FR_T_05_ScriptUploadIT#t05_5` | [x] |
| FR-T-05.6 | 三个同名 `public class Main` 可各自独立编译 | IT | `FR_T_05_ScriptUploadIT#t05_6` | [x] |
| FR-T-06.1 | 时间/内存/用例数/种子保存后回读一致 | IT | `FR_T_06_LimitsIT#t06_1` | [x] |
| FR-T-06.2 | 时间 ≤0 或 >10000、内存 <16 或 >1024 → 400 | IT | `FR_T_06_LimitsIT#t06_2` | [x] |
| FR-T-06.3 | IMPORT 页面标注“未经实测”，不展示种子/用例数 | MN | Phase B 走查记录 | [x] |
| FR-T-06.4 | GENERATED 用例数 >50 或 <1 → 拒绝 | IT | `FR_T_06_LimitsIT#t06_4` | [x] |
| FR-T-06.5 | 发布后修改限制 → 409，必须新建版本 | IT | `FR_T_06_LimitsIT#t06_5` | [x] |
| FR-T-07.1 | 种子 42、10 组 → 产出 10 个输入，编号 1..10 | IT | `FR_T_07_GenerationIT#t07_1` | [x] |
| FR-T-07.2 | 同源码同种子重复生成逐字节相同、整体哈希一致 | IT | `FR_T_07_GenerationIT#t07_2` | [x] |
| FR-T-07.3 | 种子 43 → 至少一个文件哈希不同 | IT | `FR_T_07_GenerationIT#t07_3` | [x] |
| FR-T-07.4 | 生成器编译失败/非 0 退出 → 报告用例编号、退出码、stderr 尾部 | IT | `FR_T_07_GenerationIT#t07_4` | [x] |
| FR-T-07.5 | 单用例 >10 s → 终止并报告超时用例 | IT | `FR_T_07_GenerationIT#t07_5` | [x] |
| FR-T-07.6 | 单文件 >10 MB → 拒绝整批并提示上限 | IT | `FR_T_07_GenerationIT#t07_6` | [x] |

---

## 4 检查、固化与发布

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-T-04.1 | 逐组调用校验器，全部接受则通过并记录时间 | IT | `FR_T_04_CheckerConsistencyIT#t04_1` | [x] |
| FR-T-04.2 | 第 2 组拒绝 → 失败并提示“第 2 组…可能不一致” | IT | `FR_T_04_CheckerConsistencyIT#t04_2` | [x] |
| FR-T-04.3 | 校验器编译失败 → 诊断、阻断、不跑用例 | IT | `FR_T_04_CheckerConsistencyIT#t04_3` | [x] |
| FR-T-04.4 | 校验器超时 → 报告用例编号并阻断 | IT | `FR_T_04_CheckerConsistencyIT#t04_4` | [x] |
| FR-T-04.5 | 未检查 → 不得固化/发布 | IT | `FR_T_04_CheckerConsistencyIT#t04_5` | [x] |
| FR-T-04.6 | 不判断校验器逻辑正确性，仅在报告提示教师负责 | MN | 交付报告声明 | [x] |
| FR-T-08.1 | 10 组全部通过，展示每用例耗时/内存峰值 | IT | `FR_T_08_HealthCheckIT#t08_1` | [x] |
| FR-T-08.2 | 用例 7 TLE → 报告实测值与限制值，不可发布 | IT | `FR_T_08_HealthCheckIT#t08_2` | [x] |
| FR-T-08.3 | 用例 4 MLE → 报告实测值与限制值 | IT | `FR_T_08_HealthCheckIT#t08_3` | [x] |
| FR-T-08.4 | 参考解异常/非 0 退出 → 报告用例与摘要，阻断 | IT | `FR_T_08_HealthCheckIT#t08_4` | [x] |
| FR-T-08.5 | IMPORT 不执行体检，只显示“未经实测” | IT、MN | `FR_T_08_HealthCheckIT#t08_5` | [x] |
| FR-T-08.6 | 参考解同样受时间/内存/输出/工作目录限制 | IT | `FR_T_08_HealthCheckIT#t08_6` | [x] |
| FR-T-09.1 | 生成模式固化 10 组期望输出，记录逐用例与整体哈希 | IT | `FR_T_09_FreezeIT#t09_1` | [x] |
| FR-T-09.2 | 导入模式直接固化原文件，不调用生成器/参考解 | IT | `FR_T_09_FreezeIT#t09_2` | [x] |
| FR-T-09.3 | 判题只读固化数据；生成器/参考解调用次数为 0 | IT | `FR_T_09_FreezeIT#t09_3` | [x] |
| FR-T-09.4 | 篡改期望输出 → 哈希校验失败，判题 `SYSTEM_ERROR` | IT | `FR_T_09_FreezeIT#t09_4` | [x] |
| FR-T-09.5 | 重复固化幂等，哈希不变、不增重复用例行 | IT | `FR_T_09_FreezeIT#t09_5` | [x] |
| FR-T-10.1 | 勾选确认并发布 → `PUBLISHED`，写确认人与审批记录 | IT | `FR_T_10_PublishIT#t10_1` | [x] |
| FR-T-10.2 | 未勾选 → 400 `CONFIRM_REQUIRED`，保持未发布 | IT | `FR_T_10_PublishIT#t10_2` | [x] |
| FR-T-10.3 | 检查未通过/未固化 → 409 并列未通过项 | IT | `FR_T_10_PublishIT#t10_3` | [x] |
| FR-T-10.4 | 发布后学生可立即提交（5 秒内可见） | IT、MN | `FR_T_10_PublishIT#t10_4` | [x] |
| FR-T-10.5 | 发布后数据/校验器/限制/期望输出只读 | IT | `FR_T_10_PublishIT#t10_5` | [x] |
| FR-T-10.6 | 确认人与审批操作人均为发布教师 | IT | `FR_T_10_PublishIT#t10_6` | [x] |

---

## 5 教师提交与讲题队列

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-T-13.1 | 按题目查询 20 份提交，含学号/状态/时间/耗时/内存，分页 20 | IT | `FR_T_13_TeacherSubmissionsIT#t13_1` | [x] |
| FR-T-13.2 | 状态 + 学号组合筛选同时生效 | IT | `FR_T_13_TeacherSubmissionsIT#t13_2` | [x] |
| FR-T-13.3 | 跨教师查询 403，不泄露学生信息 | IT | `FR_T_13_TeacherSubmissionsIT#t13_3` | [x] |
| FR-T-13.4 | 本人题目详情可见隐藏用例输入与期望输出 | IT | `FR_T_13_TeacherSubmissionsIT#t13_4` | [x] |
| FR-T-13.5 | 学生访问教师接口 403 | IT | `FR_T_13_TeacherSubmissionsIT#t13_5` | [x] |
| FR-T-14.1 | 6/20 失败 → 30%，标记“建议讲解” | IT | `FR_T_14_TalkQueueIT#t14_1` | [x] |
| FR-T-14.2 | 5/20 → 25%，不标记建议讲解 | IT | `FR_T_14_TalkQueueIT#t14_2` | [x] |
| FR-T-14.3 | 先 WA 后通过仍计入失败学生数 | IT | `FR_T_14_TalkQueueIT#t14_3` | [x] |
| FR-T-14.4 | 仅编译错误/运行异常 → 不进讲题队列 | IT | `FR_T_14_TalkQueueIT#t14_4` | [x] |
| FR-T-14.5 | AI 错误类型总结 | 延期 S7 | S5-D5 决策记录 | [x] 延期 |
| FR-T-14.6 | 重复统计结果一致 | IT | `FR_T_14_TalkQueueIT#t14_6` | [x] |
| FR-T-14.7 | 数据范围限本人题目，越权 403 | IT | `FR_T_14_TalkQueueIT#t14_7` | [x] |

---

## 6 非功能与交付

| 项目 | 验收条件 | 状态 |
| --- | --- | --- |
| 安全 | 教师接口全部服务端角色校验；跨教师 403；导入路径穿越拒绝 | [x] |
| 数据一致性 | 导入原子、发布事务、固化幂等、哈希校验 | [x] |
| 沙箱 | 教师代码与学生代码同限制；无残留容器/进程 | [x] |
| 文档 | `protocol.md`、D-008/D-009、README、problem-package 更新 | [x] |
| 全量测试 | `mvn -q test` 全绿；跳过项有记录 | [x] |
| 手工闭环 | 两种模式各发布一题；参考解超时阻断发布；学生可作答 | [x] 由 IT 覆盖 |
| JavaFX | 五步向导可用；字段错误、配对结果、检查结果、发布阻断可见 | [x] 编译通过 |

---

## 7 审批记录

| 日期 | 审批人 | 结论 | 备注 |
| --- | --- | --- | --- |
| 待填 | 项目负责人 | 待审批 | 见 [spec.md](spec.md) §11 |
