# S7 AI 分析验收清单（checklist）

- 对应规格：[spec.md](spec.md)
- 对应任务：[tasks.md](tasks.md)
- 状态：**已实施（代码/单测/IT 完成），待实机走查与 EV/PERF**
- 使用方式：每个任务完成后勾选；EV、PERF、E2E/MN 由项目负责人执行并留痕。

---

## 1 按需触发（FR-A-01）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-01.1 | 未点击时 30 秒内任务数 0、模型调用 0 | IT | `FR_A_01_OnDemandIT#a01_1` | [ ] |
| FR-A-01.2 | 点击创建 1 条任务，记录提交、哈希、时间、`PENDING` | IT | `FR_A_01_OnDemandIT#a01_2` | [ ] |
| FR-A-01.3 | 2 秒内 5 次请求只创建 1 条任务、最多 1 次模型调用 | IT | `FR_A_01_OnDemandIT#a01_3` | [ ] |
| FR-A-01.4 | `ACCEPTED` 返回 409 `ANALYSIS_NOT_APPLICABLE` | IT | `FR_A_01_OnDemandIT#a01_4` | [ ] |
| FR-A-01.5 | 请求他人提交返回 404，不创建任务 | IT | `FR_A_01_OnDemandIT#a01_5` | [ ] |

---

## 2 异步执行（FR-A-02）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-02.1 | 模型延迟 20 秒时判题耗时偏差 ≤ 1 秒 | PERF | `FR_A_02_AsyncIT#a02_1` + 环境记录 | [ ] |
| FR-A-02.2 | 分析积压 5 个时，题目/提交接口 ≤ 1 秒 | IT、PERF | `FR_A_02_AsyncIT#a02_2` | [ ] |
| FR-A-02.3 | 状态依次 `PENDING→RUNNING→SUCCEEDED/FAILED/TIMEOUT` 且可查询 | IT | `FR_A_02_AsyncIT#a02_3` | [ ] |
| FR-A-02.4 | 分析队列与判题队列独立，停止一方不影响另一方 | IT | `FR_A_02_AsyncIT#a02_4` | [ ] |

---

## 3 结果缓存（FR-A-03）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-03.1 | 成功后再次请求 `cached=true`，模型调用差为 0 | IT | `FR_A_03_CacheIT#a03_1` | [ ] |
| FR-A-03.2 | 同提交但哈希变化 → 未命中并覆盖为新键 | IT | `FR_A_03_CacheIT#a03_2` | [ ] |
| FR-A-03.3 | 不同提交同代码 → 按提交+哈希不命中 | IT | `FR_A_03_CacheIT#a03_3` | [ ] |
| FR-A-03.4 | 结果含生成时间、模型标识、`parseStatus` | IT | `FR_A_03_CacheIT#a03_4` | [ ] |
| FR-A-03.5 | 缓存写入失败仍返回结果并记录错误日志 | IT | `FR_A_03_CacheIT#a03_5` | [ ] |

---

## 4 缺陷分析（FR-A-04）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-04.1 | 每个缺陷四项非空，行号在源码范围内 | IT | `FR_A_04_ContentIT#a04_1` | [ ] |
| FR-A-04.2 | 类型取值属于固定枚举 | IT | `FR_A_04_ContentIT#a04_2` | [ ] |
| FR-A-04.3 | 30 条样本定位准确率 ≥ 70%、误报率 ≤ 20% | EV | 负责人标注 + 统计脚本 | [ ] |
| FR-A-04.4 | 不含完整正确解法，片段 ≤ 5 行（抽查） | MN | 走查记录 | [ ] |
| FR-A-04.5 | 不含隐藏用例输入/期望输出；输出命中则丢弃 | IT、MN | `LeakGuardTest` + 走查 | [ ] |

---

## 5 结构化输出（FR-A-05）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-05.1 | 合法 JSON 解析为结构化并分节展示 | IT、MN | `FR_A_05_StructuredIT#a05_1` | [ ] |
| FR-A-05.2 | 非 JSON 回退纯文本，`parseStatus=FAILED`，提示仅供参考 | IT、MN | `FR_A_05_StructuredIT#a05_2` | [ ] |
| FR-A-05.3 | 缺 `defects` 或字段类型错误按失败处理 | IT | `FR_A_05_StructuredIT#a05_3` | [ ] |
| FR-A-05.4 | `defects=[]` 展示“未发现明确缺陷” | IT、MN | `FR_A_05_StructuredIT#a05_4` | [ ] |
| FR-A-05.5 | 100 次样本解析成功率 ≥ 98% | EV | 统计脚本 | [ ] |
| FR-A-05.6 | 单字段 > 2000 字符截断并记录原长度 | IT | `FR_A_05_StructuredIT#a05_6` | [ ] |

---

## 6 超时与降级（FR-A-06）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-A-06.1 | 60 秒无响应 → `TIMEOUT`，提示可稍后重试，判题结果仍可用 | IT、MN | `FR_A_06_TimeoutIT#a06_1` | [ ] |
| FR-A-06.2 | 5xx/拒绝连接 → `FAILED`，提示暂不可用，自动重试 ≤ 1 | IT | `FR_A_06_TimeoutIT#a06_2` | [ ] |
| FR-A-06.3 | 模型不可用时判题与统计正常 | IT | `FR_A_06_TimeoutIT#a06_3` | [ ] |
| FR-A-06.4 | 失败日志含提交、错误码、耗时，不含姓名与学号 | IT、CFG | `FR_A_06_TimeoutIT#a06_4` | [ ] |
| FR-A-06.5 | 超时上限可配置，默认 60 秒 | CFG | `AiConfig` + 环境变量核查 | [ ] |
| FR-A-06.6 | 可手动重试，自动重试 ≤ 1，无后台无限重试 | IT | `FR_A_06_TimeoutIT#a06_6` | [ ] |

---

## 7 学生入口（FR-S-07.3..07.5）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-S-07.3 | 点击只发 1 次请求，按钮加载并禁用，完成后展示结构化结果 | E2E、MN | 走查记录 | [ ] |
| FR-S-07.4 | 模型不可用时提示“AI 分析暂不可用，可稍后重试”，判题区正常 | MN | 走查记录 | [ ] |
| FR-S-07.5 | 再次展开复用结果，不重复请求 | MN | 走查记录 | [ ] |
| FR-S-07.1 | 失败结果展示入口、默认收起、加载页面无请求（回归） | MN、IT | S6 记录 + 回归 | [ ] |
| FR-S-07.2 | `ACCEPTED` 不显示入口（回归） | MN | 回归 | [ ] |
| FR-S-07.6 | 不展示“有用/无用” | MN | 回归 | [ ] |

---

## 8 教师 AI 错误类型总结（FR-L-06）

| 编号 | 验收条件 | 验证方式 | 测试/记录 | 状态 |
| --- | --- | --- | --- | --- |
| FR-L-06.1 | 未点击时模型调用 0，队列只显示失败率与人数 | IT | `FR_L_06_TeacherSummaryIT#l06_1` | [ ] |
| FR-L-06.2 | 点击后只处理该版本 WA/TLE/MLE，逐条输出标签、说明、证据行号 | IT | `FR_L_06_TeacherSummaryIT#l06_2` | [ ] |
| FR-L-06.3 | 不含完整解法与隐藏用例数据 | IT、MN | `FR_L_06_TeacherSummaryIT#l06_3` + 抽查 | [ ] |
| FR-L-06.4 | 以版本+提交+哈希缓存，再次点击不重复调用 | IT | `FR_L_06_TeacherSummaryIT#l06_4` | [ ] |
| FR-L-06.5 | 部分失败展示已完成部分，失败标记 `FAILED`，重试只处理失败项 | IT | `FR_L_06_TeacherSummaryIT#l06_5` | [ ] |
| FR-L-06.6 | 模型上下文不含姓名、学号、班级、邮箱 | IT、CFG | 请求体断言 + 日志核查 | [ ] |
| FR-L-06.7 | 标签不改变失败率与队列归属 | IT | `FR_L_06_TeacherSummaryIT#l06_7` | [ ] |
| FR-L-06.8 | 学生调用 403；仅本人题目教师可用 | IT | `FR_L_06_TeacherSummaryIT#l06_8` | [ ] |
| FR-L-06.9 | 30 条样本类型一致率 ≥ 70%、误报率 ≤ 20% | EV | 负责人标注 + 脚本 | [ ] |

---

## 9 非功能与交付

| 项目 | 验收条件 | 状态 |
| --- | --- | --- |
| 安全 | 学生/教师角色与归属校验；隐藏用例不进入提示词；输出泄露丢弃 | [ ] |
| 数据模型 | 无 DDL；复用 `ai_analysis`，唯一键保证幂等 | [ ] |
| 依赖 | 不新增第三方依赖 | [ ] |
| 配置 | 9 个 `OJS_AI_*` 配置可读取，密钥不落库/不写日志 | [ ] |
| 文档 | `protocol.md` §10、README、specs/README、decisions 更新 | [ ] |
| 全量测试 | `mvn -q test` 全绿 | [ ] |
| 客户端 | 学生结果面板与教师讲题队列可用，实机走查记录归档 | [ ] |
| EV | 30 条样本准确率/误报率/解析成功率记录 | [ ] |
| PERF | 20 秒模型延迟下判题不受影响，接口 ≤ 1 秒 | [ ] |

---

## 10 审批记录

| 日期 | 审批人 | 结论 | 备注 |
| --- | --- | --- | --- |
| 2026-12-04 | 项目负责人 | 已批准 | 见 [spec.md](spec.md) §13；模型端点/EV/短用例检测见 §0.3 |

---

## 11 实施记录（2026-12-04）

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| 公共 DTO/路径/错误码 | 完成 | `AnalysisTaskView`、`AnalysisResultView`、`AnalysisDefectView`、`TeacherSummaryView(Item)`、`ApiPaths`、`ErrorCode` |
| 队列状态机 | 完成 | `AnalysisDaoTest`（幂等、领取一次、回写、重启重置、失败重试、并发 5 线程单行） |
| 模型调用 | 完成 | `OpenAiCompatibleClientTest`（请求体、鉴权头、5xx 重试 1 次、4xx 不重试、超时映射） |
| 提示词/解析/泄露 | 完成 | `PromptBuilderTest`、`AnalysisResultParserTest`、`LeakGuardTest` |
| 学生接口 | 完成 | `FR_A_01_OnDemandIT`、`FR_A_03_CacheIT`、`FR_A_06_TimeoutIT` |
| 教师接口 | 完成 | `FR_L_06_TeacherSummaryIT`（仅 WA/TLE/MLE、缓存、失败重试、越权 403、无身份） |
| 客户端 | 完成（待实机） | 学生结果面板 AI 区、教师讲题队列 AI 区、`AnalysisTextTest` |
| 文档 | 完成 | `docs/protocol.md` §10、`README.md`、`specs/README.md` §4.4、`docs/decisions.md` D-013 |
| 全量测试 | 通过 | `$env:MYSQL_PASSWORD=...; mvn -q test` 退出码 0 |
| EV 样本 | 待负责人 | 模板 `tools/ev/s7-ev-template.csv`，脚本 `tools/ev/analyze-s7-ev.ps1` |
| MN/PERF | 待负责人 | 20 秒模型延迟、实机点击/重试、日志脱敏抽查 |
