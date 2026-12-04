# S7 AI 分析任务清单（tasks）

- 对应规格：[spec.md](spec.md)
- 状态：**已批准（2026-12-04）**；按顺序执行，每完成一项更新状态。
- 约定：每个任务完成后附“变更文件 / 验证证据 / 风险或未决项”；DDL 与依赖安装单独标注闸门。
- 执行顺序：**Phase A 服务端与分析线程 → Phase B 客户端 → Phase C 验证与文档**。

---

## Phase A：服务端

### 任务 0 规格审批（闸门）

- [x] 已审批（日期：2026-12-04）

**验收**

- 项目负责人逐项确认 [spec.md](spec.md) §13 审批清单。
- 已确认落地参数（spec §0.3）：`https://api.deepseek.com` / `deepseek-flash` / Key 读取 `DEEPSEEK_API_MYKEY`；EV 样本稍后提供；短隐藏行（4..15）按整行相等检测。

---

### 任务 1 公共 DTO、路径与错误码

- [x] 已完成（2026-12-04）

**变更**

- `common/.../api/ApiPaths.java`：新增 `STUDENT_SUBMISSION_ANALYSIS` 相关前缀、`TEACHER_TALK_QUEUE_AI_SUMMARY` 相关前缀。
- 新增 DTO：`AnalysisTaskView`、`AnalysisResultView`、`AnalysisDefectView`、`TeacherSummaryView`、`TeacherSummaryItemView`。
- `ErrorCode`：新增 `ANALYSIS_NOT_APPLICABLE`（409）、`ANALYSIS_NOT_FOUND`（404）。
- `Json` 序列化覆盖新 DTO（含 `null` 字段处理）。

**验收**

- `mvn -q -pl common test` 通过。
- DTO 往返序列化字段完整；`result` 为空时输出 `null`。

**闸门**：无。

---

### 任务 2 分析 DAO 与状态机

- [x] 已完成（2026-12-04）

**变更**

- `server/.../dao/AnalysisDao.java`：按 spec §3.2 增加 `insertPending`、`claimNextPending`、`markSucceeded`、`markFailed`、`markTimeout`、`findLatestBySubmission`、`findByVersionAndType`、`resetRunningToPending`、`resetForRetry`。
- 唯一键冲突按“已存在”处理，不抛异常。
- `created_at` 在重试时保持不变；`elapsed_ms` 重试时重置。

**验收**

- `AnalysisDaoTest`：插入幂等、领取只成功一次、状态回写、重启重置、失败重试清空结果。
- 并发 5 线程重复插入同键 → 仅 1 行。

**闸门**：无 DDL（复用既有 `ai_analysis`）。

---

### 任务 3 模型配置与 OpenAI 兼容客户端

- [x] 已完成（2026-12-04）

**变更**

- 新增 `server/.../ai/AiConfig.java`：读取 spec §11 环境变量，提供 `configured()` 与脱敏描述。
- 新增 `AiModelClient` 接口、`AnalysisRequest`/`AnalysisCompletion` 记录。
- 新增 `OpenAiCompatibleClient`：JDK `HttpClient`，`/chat/completions`，超时、重试、错误分类。
- `ServerContext`：装配 `AiConfig`、`AiModelClient`，并允许测试注入。

**验收**

- `OpenAiCompatibleClientTest`：请求体包含 `model/messages/temperature/max_tokens`；key 为空时不发 `Authorization`；5xx 重试 1 次；4xx 不重试；超时映射为超时异常。
- 日志断言：不含 API Key 与代码内容。

**闸门**：无新增依赖（仅 JDK 与现有 `Json`）。

---

### 任务 4 提示词、解析与泄露检查

- [x] 已完成（2026-12-04）

**变更**

- 新增 `PromptBuilder`：题面/限制/判题摘要/逐用例状态/编译诊断/带行号代码；代码超限首尾保留；不含隐藏用例与学生身份。
- 新增 `AnalysisResultParser`：按 spec §6.2 解析、校验、夹取行号、截断字段、空缺陷、纯文本回退。
- 新增 `LeakGuard`：按 spec §6.3 检查隐藏用例整行泄露；命中返回 `OUTPUT_LEAK`。
- 新增 `AnalysisService`（领域服务）：读取提交/版本/判题结果，组装请求，落库状态与结果。

**验收**

- `PromptBuilderTest`：不包含隐藏输入/期望输出/学号/姓名；超长代码出现截断标记。
- `AnalysisResultParserTest`：合法 JSON、围栏 JSON、非 JSON、缺 `defects`、类型错误、空数组、越界行号、超长字段、超过 5 行片段。
- `LeakGuardTest`：命中长隐藏行时不落库；短行放行。

**闸门**：无。

---

### 任务 5 学生分析接口

- [x] 已完成（2026-12-04）

**变更**

- 新增 `server/.../student/StudentAnalysisService.java` 与 `StudentAnalysisApi`（或并入 `StudentApi` 路由）。
- 路由：`POST/GET /api/student/submissions/{id}/analysis`；仅 `STUDENT`。
- 归属校验、状态校验（`ACCEPTED`/未结束 → 409）、缓存键、幂等、手动重试。
- 响应 `AnalysisTaskView`；GET 无记录 → `ANALYSIS_NOT_FOUND`。

**验收**

- `FR_A_01_OnDemandIT`：未点击 0 任务；点击 1 任务；2 秒内 5 次 → 1 任务；`ACCEPTED` → 409；他人提交 → 404。
- `FR_A_03_CacheIT`：成功后再次请求 `cached=true`、模型计数不变；同代码不同提交不命中；同提交哈希变化不命中。

**闸门**：无。

---

### 任务 6 教师讲题分析接口

- [x] 已完成（2026-12-04）

**变更**

- 新增 `server/.../teacher/TeachingAnalysisService.java`，`TeacherApi` 增加路由：
  - `POST/GET /api/teacher/talk-queue/{problemId}/ai-summary`。
- 题目归属校验（仅本人题目，越权 403）。
- 取当前版本 WA/TLE/MLE 提交，按 `id` 升序，上限 `OJS_AI_TEACHING_MAX_ITEMS`。
- 批量入队/跳过成功项/重置失败项；聚合 `TeacherSummaryView` 与 `batchStatus`。

**验收**

- `FR_L_06_TeacherSummaryIT`：未点击无任务；点击只处理 WA/TLE/MLE；缓存复用；部分失败可重试且只重试失败项；越权 403；响应不含学号/姓名。

**闸门**：无 DDL。

---

### 任务 7 后台 worker 与启动接线

- [x] 已完成（2026-12-04）

**变更**

- 新增 `server/.../ai/AnalysisSupervisor`：500 ms 轮询、独立线程池（默认并发 2）、领取/执行/回写、异常隔离。
- `ServerContext.start()/stop()` 启停 supervisor；启动时 `resetRunningToPending()`。
- `ServerApp` 关闭钩子顺序：先停 supervisor 再停 HTTP。

**验收**

- `FR_A_02_AsyncIT`：模型延迟 20 秒期间判题耗时偏差 ≤ 1 秒；队列积压时题目/提交接口 ≤ 1 秒；状态按 `PENDING→RUNNING→SUCCEEDED`。
- `FR_A_06_TimeoutIT`：60 秒超时（测试缩短配置）→ `TIMEOUT`；5xx → 重试 1 次后 `FAILED`；未配置 → `FAILED`（`AI_NOT_CONFIGURED`）。
- 重启后 `RUNNING` 自动回到 `PENDING`。

**闸门**：无。

---

### 任务 8 Phase A 测试补齐

- [x] 已完成（2026-12-04，FR-A-02 PERF 与 FR-A-04 EV 待走查）

**变更 / 验收**

- `FR_A_04_ContentIT`：缺陷四字段非空、类型枚举、行号在范围内；结果不含完整正确解法（抽查标记）。
- `FR_A_05_StructuredIT`：合法 JSON 结构化；非 JSON 回退原文；缺字段/类型错误降级；空缺陷；超长字段截断。
- `FR_A_06_TimeoutIT` 补日志脱敏断言。
- `mvn -q -pl server test` 全绿。

**闸门**：无。

---

### 任务 9 协议文档与 README

- [x] 已完成（2026-12-04）

**变更**

- `docs/protocol.md`：新增 §10 S7 AI 分析接口（请求/响应/错误码/状态机）。
- `README.md`：新增“AI 分析（S7）”说明、配置项表、验证方式。
- `specs/README.md`：§4 增加 S7 裁定表；§3 索引补 FR-A / FR-L-06 落点。
- `docs/decisions.md`：记录 S7-D1..D14 与用户四项裁定。

**验收**

- 文档路径、字段名与实现一致；配置表可由 `AiConfig` 逐项对应。

**闸门**：无。

---

## Phase B：客户端

### 任务 10 学生端 AI 分析区

- [x] 已完成（2026-12-04）

**变更**

- `StudentApiClient`：新增 `requestAnalysis(submissionId)`、`analysis(submissionId)`。
- `SubmissionResultPanel`：接入分析区（加载态、轮询、结构化卡片、纯文本回退、错误/超时提示、复用已展示结果）。
- 中文映射：缺陷类型、状态、错误提示。

**验收**

- 客户端单测：DTO 解析、状态轮询终止条件、错误文案映射。
- 实机：失败提交可看到入口并展示结果；`ACCEPTED` 无入口；无“有用/无用”。

**闸门**：无新增依赖。

---

### 任务 11 教师端讲题分析

- [x] 已完成（2026-12-04）

**变更**

- `TeacherApiClient`：新增 `requestTeachingSummary(problemId)`、`teachingSummary(problemId)`。
- `TalkQueueView`：选中题目展示“生成讲题分析”按钮、批次状态、逐提交标签/说明/证据行号、失败重试。
- 未点击不展示 AI 标签；不改变失败率与排序。

**验收**

- 实机：生成后逐条展示；部分失败可重试；越权请求提示无权限。

**闸门**：无。

---

### 任务 12 客户端编译与单测

- [x] 已完成（2026-12-04）

**验收**

- `mvn -q -pl client -am compile` 通过。
- 客户端单测全绿。

**闸门**：无。

---

## Phase C：验证与收尾

### 任务 13 全量测试与走查准备

- [x] 已完成（2026-12-04）

**验收**

- `$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User'); mvn -q test` 退出码 0。
- 准备走查数据：失败/通过提交各 1 条；模型桩或真实模型配置。
- 记录 PERF 环境（CPU/内存/JDK/MySQL/模型端点）。

**闸门**：无。

---

### 任务 14 实机走查、EV 与清单回填

- [ ] 待走查（MN / EV 样本 / PERF 需负责人执行）

**验收**

- MN：学生点击→轮询→结构化展示；模型停用提示；教师生成/重试。
- EV：30 条标注样本脚本输出逐条结果与准确率/误报率；未达标时记录并调整提示词。
- PERF：模型延迟 20 秒判题不受影响。
- 回填 [checklist.md](checklist.md)、README、decisions。

**闸门**：无。

---

## 风险与未决项

| 编号 | 事项 | 处理 |
| --- | --- | --- |
| S7-Q1 | 真实模型端点与密钥由谁提供 | **已确认**：`https://api.deepseek.com` + `deepseek-flash`；Key 读取用户环境变量 `DEEPSEEK_API_MYKEY`（`OJS_AI_API_KEY` 优先） |
| S7-Q2 | EV 标注样本来源 | **已确认**：负责人稍后提供 30 条标注样本；本轮交付统计脚本与模板，结果后续回填 |
| S7-Q3 | 短隐藏用例泄露检测 | **已确认**：额外检测 4..15 字符隐藏行按整行相等；<4 记录为限制 |
