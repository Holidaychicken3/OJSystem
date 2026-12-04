# S7 AI 分析实施规格（spec）

- 状态：**已批准（2026-12-04）**，进入编码
- 日期：2026-12-04
- 对应需求：[specs/ai-analysis.md](../ai-analysis.md)（FR-A-01..06）、[specs/student.md](../student.md)（FR-S-07.3..07.5）、[specs/teaching-analysis.md](../teaching-analysis.md)（FR-L-06）、[specs/nfr.md](../nfr.md)（NFR-SEC-06、NFR-REL-05）
- 本文件只描述 S7 的实现方案与验证口径，不修改 FR 需求文本；冲突时以需求文本为准并在交付时说明。

---

## 0 已确认决策与本次待审批事项

### 0.1 用户已裁定（2026-12-04）

| 编号 | 事项 | 结论 |
| --- | --- | --- |
| S7-R1 | 交付范围 | **学生分析（FR-A-01..06、FR-S-07.3..07.5） + 教师 AI 错误类型总结（FR-L-06，兑现 S5-D5）** |
| S7-R2 | 模型接入 | **OpenAI 兼容 HTTP**（可配置 `baseUrl` / `model` / `apiKey`），测试使用替身 |
| S7-R3 | 未配置/不可用 | **照常创建任务，由 worker 置 `FAILED`**，客户端提示“AI 分析暂不可用，可稍后重试”；不做离线规则兜底 |
| S7-R4 | 任务队列 | **复用 `ai_analysis` 表**（`PENDING`/`RUNNING` 作为队列），独立 worker 轮询 |

### 0.2 本次需要审批的决策

| 编号 | 议题 | 本规格选择 | 理由 / 影响 |
| --- | --- | --- | --- |
| S7-D1 | 接口前缀 | 学生：`POST/GET /api/student/submissions/{id}/analysis`；教师：`POST/GET /api/teacher/talk-queue/{problemId}/ai-summary` | 与学生/教师现有路径前缀一致；学生越权按 FR-S-08.3 返回 404，不泄露存在性 |
| S7-D2 | 创建任务响应码 | 新建或重置为 `PENDING` → `202`；命中已存在任务/结果 → `200` | 语义区分“已受理”与“直接复用”；客户端对两者都按成功处理 |
| S7-D3 | 缓存键格式 | 学生 `STUDENT:<submissionId>:<codeHash>`；教师 `TEACHING:<problemVersionId>:<submissionId>:<codeHash>` | 复用 `ai_analysis.cache_key` 唯一索引；满足 FR-A-03.1..03.3（不同提交同代码不命中） |
| S7-D4 | 重复点击幂等 | 同一键已存在时不再插入；`SUCCEEDED` 直接返回（`cached=true`），`PENDING/RUNNING` 返回当前任务，`FAILED/TIMEOUT` 重置为 `PENDING` 手动重试 | FR-A-01.3、FR-A-06.6；唯一索引兜底并发 |
| S7-D5 | 教师批量范围 | 该题**当前版本**下状态为 `WRONG_ANSWER`/`TIME_LIMIT_EXCEEDED`/`MEMORY_LIMIT_EXCEEDED` 的全部提交，按提交编号升序，单次最多 `OJS_AI_TEACHING_MAX_ITEMS`（默认 50）；超出返回 `truncated=true` | FR-L-06.2；避免一次点击触发无界调用；重试只补齐未成功项 |
| S7-D6 | 结构化输出契约 | `result_json` 存信封：`parseStatus`（`OK`/`FAILED`）+ `summary` + `defects[]`（`type/startLine/endLine/reason/suggestion/snippet`）+ 可选 `rawText` | FR-A-05；解析失败保留原文并提示“结果为纯文本，仅供参考” |
| S7-D7 | 缺陷类型容错 | 类型字符串在 FR-A-04.2 枚举内则原样；未知字符串映射为 `UNKNOWN`；缺失/空类型视为解析失败 | 不静默丢弃（FR-A-05.3）；未知类型仍可展示 |
| S7-D8 | 行号校验 | `startLine`/`endLine` 必须为整数；越界时夹取到 `1..源码行数` 并记录 `lineAdjusted=true` | FR-A-04.1“行号落在源码范围内”可自动保证 |
| S7-D9 | 超时与重试 | 单次 HTTP 超时默认 60 秒；5xx/连接拒绝自动重试至多 1 次；超时不自动重试；耗尽后置 `TIMEOUT`/`FAILED` | FR-A-06.1/06.2/06.5；手动重试走 S7-D4 |
| S7-D10 | 隐藏数据与身份 | 请求上下文与日志均不含学号、姓名、班级、邮箱；输出命中隐藏用例整行（规范化后长度 ≥ 16）则丢弃并置 `FAILED`（`OUTPUT_LEAK`） | FR-A-04.5、FR-L-06.3/06.6、NFR-SEC-06；短用例按风险项记录 |
| S7-D11 | 客户端实现 | 学生结果面板与教师讲题队列均在现有 JavaFX 视图中扩展；**不新增第三方依赖**（JDK `HttpClient` + 现有 `Json`） | 控制体积；与 S6 依赖清单一致 |
| S7-D12 | 异步隔离 | 新增 `AnalysisSupervisor`（独立线程池，默认并发 2，轮询 500 ms），与判题进程/线程池无共享队列 | FR-A-02.1/02.2/02.4；判题不受模型延迟影响 |
| S7-D13 | 数据模型 | **不新增表、不改表结构**；复用 `ai_analysis` 与现有字段（`status`/`result_json`/`model_id`/`elapsed_ms`/`created_at`） | 避免 DDL 审批；教师查询按 `problem_version_id` 过滤，当前规模可接受 |
| S7-D14 | 重启恢复 | 服务启动时将 `RUNNING` 的分析任务重置为 `PENDING`，由 worker 重新领取 | 避免进程崩溃后任务永久卡住；不自动重试失败任务 |

### 0.3 负责人确认的落地参数（2026-12-04）

| 编号 | 事项 | 结论 |
| --- | --- | --- |
| S7-R5 | 模型端点 | OpenAI 兼容端点 `https://api.deepseek.com`，模型 `deepseek-flash`；Key 从环境变量 `DEEPSEEK_API_MYKEY` 读取（`OJS_AI_API_KEY` 优先，二者均空则不发送 `Authorization`） |
| S7-R6 | EV 样本 | 负责人稍后提供 30 条标注样本；本轮交付统计脚本与模板，准确率/误报率在样本到位后回填 checklist |
| S7-R7 | 短隐藏用例泄露检测 | 增加额外策略：规范化后长度 4..15 的隐藏行按“整行相等”匹配；长度 ≥16 按“整行包含”匹配；长度 <4 记录为限制 |
| S7-R8 | 审批 | spec / tasks / checklist 于 2026-12-04 批准，进入编码 |

---

## 1 目标与范围

### 1.1 本阶段交付

1. 学生按需触发单提交缺陷分析，异步执行、可查询状态（FR-A-01、FR-A-02、FR-S-07.3/07.4/07.5）。
2. 以“提交编号 + 代码哈希”缓存分析结果，重复查看不调用模型（FR-A-03）。
3. 缺陷分析输出：位置、类型、原因、建议；类型固定枚举（FR-A-04）。
4. 结构化输出与降级：JSON 校验、纯文本回退、字段截断、空缺陷提示（FR-A-05）。
5. 超时、失败、重试与日志脱敏（FR-A-06）。
6. 教师讲题队列的“生成讲题分析”：按题批量总结错误类型并缓存，部分失败可重试（FR-L-06）。
7. JavaFX 客户端：学生结果面板 AI 分析区、教师讲题队列 AI 总结区。
8. 协议文档、README、配置项与测试。

### 1.2 不做

- 不做“有用/无用”反馈与有用率统计（Q-01）。
- 不做自动触发分析（FR-A-01.1）；不自动批量重试。
- 不做模型微调、向量检索、RAG 或多轮对话。
- 不做新的管理后台；模型配置仅通过环境变量。
- 不实现 S8/S9 的安装包、备份与事件表归档。

---

## 2 总体架构

```text
ApiServer
  ├─ POST/GET /api/student/submissions/{id}/analysis -> StudentAnalysisApi（STUDENT）
  │      └─ StudentAnalysisService（归属/状态校验 + 缓存键 + 任务入队 + 查询）
  ├─ POST/GET /api/teacher/talk-queue/{pid}/ai-summary -> TeacherApi 扩展（TEACHER）
  │      └─ TeachingAnalysisService（题目归属 + 批量入队 + 聚合查询）
  └─ 共用 AnalysisDao（ai_analysis）

AnalysisSupervisor（独立线程，不阻塞 HTTP/判题）
  ├─ 每 500 ms 领取 PENDING
  ├─ AiModelClient（OpenAI 兼容 / 测试替身）
  ├─ PromptBuilder + AnalysisResultParser + LeakGuard
  └─ 回写 SUCCEEDED / FAILED / TIMEOUT

JavaFX 客户端
  ├─ SubmissionResultPanel：查看 AI 分析（POST → 轮询 GET → 结构化展示）
  └─ TalkQueueView：生成讲题分析（POST → 轮询 GET → 逐提交标签/说明/证据行号）
```

边界：

- 分析只读提交与判题结果，不修改判题状态（FR-A-01.1、FR-L-06.7）。
- 模型调用只在 worker 中进行，HTTP 接口只做校验与入队（FR-A-02）。
- 分析状态与结果持久化在 `ai_analysis`，服务端重启后可查询（FR-A-02.3）。

---

## 3 数据模型

### 3.1 变更

**无 DDL**。复用既有 `ai_analysis`：

| 字段 | 用法 |
| --- | --- |
| `submission_id` | 被分析提交 |
| `problem_version_id` | 教师总结必填；学生分析也写入提交对应的版本号 |
| `code_hash` | 提交代码 SHA-256 |
| `analysis_type` | `STUDENT_ANALYSIS` / `TEACHING_SUMMARY` |
| `cache_key` | 见 S7-D3，唯一索引保证幂等 |
| `result_json` | 结果信封（S7-D6）；`PENDING/RUNNING/FAILED/TIMEOUT` 时为 `NULL` 或错误信封 |
| `model_id` | 成功时为配置的模型名；失败时可为 `NULL` |
| `elapsed_ms` | 模型调用耗时（含重试累计） |
| `status` | `PENDING`/`RUNNING`/`SUCCEEDED`/`FAILED`/`TIMEOUT` |
| `created_at` | 任务创建时间；重试不更新 |

失败原因写入 `result_json`：`{"parseStatus":"FAILED","errorCode":"AI_UNAVAILABLE","message":"..."}`，不新增列。

### 3.2 DAO 扩展（`AnalysisDao`）

- `insertPending(...)`：唯一键冲突时不抛错，返回已存在行。
- `claimNextPending(int limit)`：`SELECT ... WHERE status='PENDING' ORDER BY id LIMIT ?` 后逐行 `UPDATE ... SET status='RUNNING' WHERE id=? AND status='PENDING'`，仅更新成功者领取。
- `markSucceeded(id, resultJson, modelId, elapsedMs)`。
- `markFailed(id, resultJson, elapsedMs)` / `markTimeout(...)`。
- `findLatestBySubmission(submissionId, type)`。
- `findByVersionAndType(versionId, type)`。
- `resetRunningToPending()`：服务启动时调用。
- `resetForRetry(id)`：`FAILED`/`TIMEOUT` → `PENDING`，清空 `result_json`/`model_id`/`elapsed_ms`。

---

## 4 接口设计

### 4.1 学生：创建分析任务

`POST /api/student/submissions/{submissionId}/analysis`（仅 `STUDENT`，无请求体）

校验顺序：

1. 提交不存在或不属于当前学生 → `404 SUBMISSION_NOT_FOUND`（不泄露存在性）。
2. 判题状态不是 `WRONG_ANSWER`/`TIME_LIMIT_EXCEEDED`/`MEMORY_LIMIT_EXCEEDED`/`RUNTIME_ERROR`/`COMPILE_ERROR` → `409 ANALYSIS_NOT_APPLICABLE`。
3. 计算 `cache_key = STUDENT:<submissionId>:<codeHash>`：
   - 不存在 → 插入 `PENDING`，返回 `202`。
   - 存在且 `SUCCEEDED` → 返回 `200`，`cached=true`。
   - 存在且 `PENDING/RUNNING` → 返回 `200`，`cached=false`。
   - 存在且 `FAILED/TIMEOUT` → 重置为 `PENDING`，返回 `202`。

响应 `AnalysisTaskView`：

```json
{
  "analysisId": 12,
  "submissionId": 7,
  "status": "PENDING",
  "cached": false,
  "createdAt": 1764775200000,
  "elapsedMs": 0,
  "modelId": null,
  "errorCode": null,
  "result": null
}
```

- `result` 在 `SUCCEEDED` 或解析失败降级（`parseStatus=FAILED` 且带 `rawText`）时非空，结构见 §6.1。
- `errorCode`：`AI_NOT_CONFIGURED`、`AI_UNAVAILABLE`、`AI_TIMEOUT`、`OUTPUT_LEAK`、`PARSE_FAILED`（仅信息用途）。

### 4.2 学生：查询分析状态/结果

`GET /api/student/submissions/{submissionId}/analysis`

- 归属校验同 §4.1 第 1 步。
- 该提交无 `STUDENT_ANALYSIS` 记录 → `404 ANALYSIS_NOT_FOUND`。
- 有记录 → `200 AnalysisTaskView`（含最新状态与结果）。

### 4.3 教师：创建/补齐讲题分析

`POST /api/teacher/talk-queue/{problemId}/ai-summary`（仅 `TEACHER`，本人题目；管理员暂不开放，沿用现有讲题队列边界）

处理：

1. 校验题目归属；非本人题目 → `403 AUTH_FORBIDDEN`。
2. 取该题当前版本下 WA/TLE/MLE 提交，按 `id` 升序，最多 `OJS_AI_TEACHING_MAX_ITEMS` 条。
3. 对每条：
   - 无记录 → 插入 `PENDING`。
   - `SUCCEEDED` → 跳过（复用缓存）。
   - `FAILED/TIMEOUT` → 重置 `PENDING`（重试只处理失败项）。
   - `PENDING/RUNNING` → 跳过。
4. 返回 `202 TeacherSummaryView`（若全部已成功则 `200`）。

### 4.4 教师：查询讲题分析

`GET /api/teacher/talk-queue/{problemId}/ai-summary`

- 校验同上。
- 无任何记录 → `200` 空批次（`items=[]`、`batchStatus=EMPTY`），不报错。
- 返回 `TeacherSummaryView`：

```json
{
  "problemId": 1,
  "problemVersionId": 3,
  "batchStatus": "PARTIAL",
  "truncated": false,
  "generatedAt": 1764775200000,
  "items": [
    {
      "submissionId": 7,
      "analysisId": 21,
      "status": "SUCCEEDED",
      "cached": true,
      "label": "NULL_POINTER",
      "summary": "空指针：未判断数组元素是否为 null。",
      "evidenceLines": [12, 15],
      "errorCode": null
    }
  ]
}
```

- `batchStatus` 计算：存在 `PENDING/RUNNING` → `RUNNING`；全部 `SUCCEEDED` → `SUCCEEDED`；全部失败 → `FAILED`；混合终态 → `PARTIAL`；无条目 → `EMPTY`。
- `label` 取该条结果中第一个缺陷的 `type`；无缺陷时 `UNKNOWN`。

### 4.5 新增错误码

| 错误码 | HTTP | 文案 | 使用场景 |
| --- | --- | --- | --- |
| `ANALYSIS_NOT_APPLICABLE` | 409 | 该提交不适用 AI 分析 | `ACCEPTED` 或判题未结束 |
| `ANALYSIS_NOT_FOUND` | 404 | 分析结果不存在 | 学生查询尚无分析的提交 |

其余复用 `SUBMISSION_NOT_FOUND`、`AUTH_FORBIDDEN`、`SERVICE_UNAVAILABLE`、`INTERNAL_ERROR`。

---

## 5 模型调用与提示词

### 5.1 客户端封装

接口 `AiModelClient`：

```java
AnalysisCompletion complete(AnalysisRequest request); // 返回原始文本、modelId、elapsedMs
```

实现 `OpenAiCompatibleClient`：

- `POST {OJS_AI_BASE_URL}/chat/completions`，`Authorization: Bearer <key>`（key 为空时不发送该头）。
- 请求体：`{"model":"...","messages":[{"role":"system",...},{"role":"user",...}],"temperature":0.2,"max_tokens":1200}`。
- 不启用流式；连接超时 10 秒、请求超时 `OJS_AI_TIMEOUT_SECONDS`（默认 60）。
- 5xx 或连接拒绝：按 S7-D9 重试；4xx 不重试（配置/鉴权错误直接失败）。
- 记录日志：`submissionId/problemId/errorCode/elapsedMs/modelId`，**不含**学号、姓名、班级、邮箱与代码内容。

测试替身：IT 中启动本地 `com.sun.net.httpserver.HttpServer` 桩，按路径返回固定 JSON/延迟/5xx；或向 `ServerContext` 注入 `AiModelClient` 实现。生产装配由 `ServerContext.fromEnvironment()` 读取配置。

### 5.2 提示词（`PromptBuilder`）

系统消息：

> 你是 Java 在线判题系统的代码缺陷分析助手。只依据给定信息分析，不得猜测或引用隐藏测试数据。输出必须是严格 JSON，不要 Markdown 代码围栏。不要给出完整正确解法；示例片段不超过 5 行。缺陷类型只能是：COMPILE_ERROR、SYNTAX、NULL_POINTER、INDEX_OUT_OF_BOUNDS、ARITHMETIC、FORMAT、BOUNDARY、COMPLEXITY、MEMORY、LOGIC、UNKNOWN。JSON 结构：{"summary":"...","defects":[{"type":"...","startLine":1,"endLine":1,"reason":"...","suggestion":"...","snippet":"..."}]}。

用户消息按节拼接，**只包含**：

1. 题目：标题、题面 Markdown、时间/内存限制（不包含隐藏用例）。
2. 判题结果：总体状态、通过用例数/总数、逐用例 `caseNo/status/timeMs/memoryMb`（不含输入/期望输出）、编译诊断前 50 行。
3. 学生代码：按行号前缀输出；超过 `OJS_AI_MAX_INPUT_CHARS`（默认 60000 字符）时保留首 80% 与尾 20%，中间插入 `// ...（已截断 N 行）`。
4. 显式声明：未提供隐藏用例输入与期望输出。

教师总结复用同一系统消息，用户消息额外包含“请为以下每份提交输出一个错误类型标签”，逐提交拼接代码与判题摘要（不含学生身份）。

---

## 6 结构化输出与校验

### 6.1 结果信封

```json
{
  "parseStatus": "OK",
  "summary": "整体说明",
  "defects": [
    {
      "type": "NULL_POINTER",
      "startLine": 10,
      "endLine": 12,
      "reason": "可能原因",
      "suggestion": "修改建议",
      "snippet": "示例片段（≤5 行，可选）"
    }
  ],
  "truncatedFields": [],
  "lineAdjusted": false,
  "generatedAt": "2026-12-04T12:00:00Z"
}
```

解析失败时：

```json
{
  "parseStatus": "FAILED",
  "rawText": "模型原始文本（最多 20000 字符）",
  "errorCode": "PARSE_FAILED",
  "generatedAt": 1764775200000
}
```

### 6.2 校验规则（`AnalysisResultParser`）

1. 去除可能存在的 ```json 围栏与首尾空白后再解析。
2. 非 JSON、JSON 缺少 `defects`、`defects` 非数组、字段类型错误（如 `startLine` 为字符串）→ `parseStatus=FAILED`，保留原文（FR-A-05.2/05.3）。
3. `defects=[]` 合法，展示“未发现明确缺陷”（FR-A-05.4）。
4. `type` 非枚举 → `UNKNOWN`；缺失/空 → 解析失败。
5. `startLine/endLine` 越界或倒序 → 夹取/交换并置 `lineAdjusted=true`（S7-D8）。
6. 单字段 > 2000 字符 → 截断并写入 `truncatedFields`（FR-A-05.6）。
7. `snippet` 超过 5 行 → 截断为前 5 行。
8. 所有 `reason`/`suggestion` 为空 → 该缺陷项视为解析失败；整体降级为纯文本。

### 6.3 泄露检查（`LeakGuard`）

- 在结果落库前检查 `summary`、`defects[*].reason/suggestion/snippet`、`rawText`。
- 从 `problem_version` 对应隐藏用例读取输入与期望输出，按行规范化（去首尾空白、压缩连续空白）。
- 命中规则（S7-R7 额外检测策略）：
  1. 规范化长度 ≥ 16：输出文本包含该整行 → 泄露。
  2. 规范化长度 4..15：输出中存在**与其完全相等的整行** → 泄露（降低短词误报）。
  3. 规范化长度 < 4：无法可靠判别，依赖提示词与人工抽查，记录为限制。
- 命中 → 不保存模型输出，任务置 `FAILED`，`errorCode=OUTPUT_LEAK`，记录日志（不含输出内容）。

---

## 7 队列、超时与降级

### 7.1 执行流程

1. `AnalysisSupervisor` 每 500 ms 调用 `claimNextPending(concurrency - running)`。
2. 提交到独立线程池（默认并发 2），每个任务：
   - 读取提交、版本、判题结果，构造 `AnalysisRequest`。
   - 检查配置：`baseUrl`/`model` 为空 → `FAILED`，`errorCode=AI_NOT_CONFIGURED`（S7-R3）。
   - 调用模型（含允许的重试）。
   - 解析 + 校验 + 泄露检查。
   - 成功 → `SUCCEEDED`；解析失败 → `FAILED` + 原文（`PARSE_FAILED`）；超时 → `TIMEOUT`；其他 → `FAILED`（`AI_UNAVAILABLE`）。
3. 单任务异常不得终止 supervisor；捕获后置 `FAILED` 并继续。

### 7.2 超时与重试

- 超时：`HttpClient` 请求超时 + 总调用看门狗，取 `OJS_AI_TIMEOUT_SECONDS`（默认 60）。
- 5xx/连接拒绝：自动重试至多 `OJS_AI_MAX_RETRIES`（默认 1）；累计耗时写入 `elapsed_ms`。
- 超时不自动重试；学生/教师可再次 POST 触发手动重试（S7-D4）。
- 同一任务自动重试次数 ≤ 1，不允许后台无限重试（FR-A-06.6）。

### 7.3 降级

- 模型不可用只影响分析任务；判题、题目查询、提交历史不受影响（FR-A-06.3）。
- 分析接口本身不调用模型，入队响应 ≤ 1 秒（FR-A-02.2）。
- `OJS_AI_ENABLED=false` 时：任务仍可创建，worker 直接置 `FAILED`，`errorCode=AI_DISABLED`。

---

## 8 客户端

### 8.1 学生结果面板（`SubmissionResultPanel`）

- 失败终态（S6 已实现）显示“查看 AI 分析”，`ACCEPTED` 不显示。
- 点击：
  1. `POST /api/student/submissions/{id}/analysis`，按钮进入加载态并禁用。
  2. 每 1 秒 `GET` 一次，最长 90 秒；`SUCCEEDED/FAILED/TIMEOUT` 停止。
  3. `SUCCEEDED`：顶部整体说明；逐缺陷卡片显示“位置（第 x–y 行）/ 类型（中文）/ 可能原因 / 修改建议 / 示例片段”；`defects=[]` 显示“未发现明确缺陷”。
  4. `parseStatus=FAILED`：展示原文纯文本，并提示“结果为纯文本，仅供参考”。
  5. `FAILED`：提示“AI 分析暂不可用，可稍后重试”；`TIMEOUT`：“分析超时，可稍后重试”；按钮恢复可用。
- 已展示结果再次展开直接复用，不再请求（FR-S-07.5）。
- 不展示“有用/无用”（FR-S-07.6）。

### 8.2 教师讲题队列（`TalkQueueView`）

- 选中题目后显示“生成讲题分析”按钮；未点击前不展示任何 AI 标签（FR-L-06.1）。
- 点击 → `POST`，每 2 秒 `GET`，最长 5 分钟；按 `batchStatus` 展示进度。
- 每条提交显示：错误类型（中文）、简短说明、证据行号、状态；失败项标记“失败，可重试”。
- 再次点击只对 `FAILED/TIMEOUT` 项重试，已完成项不重复调用（FR-L-06.4/06.5）。
- 不改变讲题队列的失败率、排序与归属（FR-L-06.7）。

### 8.3 线程与生命周期

- 请求与轮询使用客户端既有后台线程池，不阻塞 JavaFX 线程。
- 页面切换/登出时取消轮询；重新进入后通过 `GET` 恢复状态。

---

## 9 安全与合规

- 学生接口仅 `STUDENT`；教师接口仅 `TEACHER` 且限本人题目（FR-L-06.8）。
- 越权访问他人提交返回 404，不泄露存在性（FR-S-08.3）。
- 提示词与日志均不含学号、姓名、班级、邮箱（FR-L-06.6、FR-A-06.4、NFR-SEC-06）。
- 隐藏用例输入/期望输出不进入提示词；输出泄露则丢弃（FR-A-04.5）。
- API Key 只从环境变量读取，不落库、不写日志、不返回客户端。
- 模型返回内容按不可信文本处理，客户端以纯文本渲染（不执行 HTML/脚本）。

---

## 10 测试与验证

| 层级 | 范围 | 方式 |
| --- | --- | --- |
| UT | 结果解析（合法/非 JSON/缺字段/类型错误/空缺陷/截断/行号夹取）、缓存键、提示词不含隐藏数据、OpenAI 客户端请求构造 | JUnit 5 |
| IT | 按需触发、幂等、归属、`ACCEPTED` 409、缓存命中、异步隔离、超时/重试、失败降级、教师批量与重试、泄露丢弃 | 起服务端 + 测试库 + 本地模型桩 |
| E2E/MN | 学生点击→轮询→结构化展示；教师生成→逐条展示；模型停用时提示 | 负责人实机走查 |
| EV | 30 条人工标注样本：定位准确率 ≥ 70%、误报率 ≤ 20%（FR-A-04.3）；类型一致率 ≥ 70%（FR-L-06.9） | 负责人标注，Agent 提供统计脚本 |
| PERF | 模型延迟 20 秒时判题不受影响；接口响应 ≤ 1 秒 | 固定环境记录 |

建议测试类：

- `AnalysisResultParserTest`、`PromptBuilderTest`、`AnalysisCacheKeyTest`、`OpenAiCompatibleClientTest`
- `FR_A_01_OnDemandIT`、`FR_A_02_AsyncIT`、`FR_A_03_CacheIT`、`FR_A_04_ContentIT`、`FR_A_05_StructuredIT`、`FR_A_06_TimeoutIT`
- `FR_L_06_TeacherSummaryIT`
- `FR_S_07_AnalysisE2E`（脚本/走查记录）

---

## 11 配置项

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `OJS_AI_ENABLED` | `true` | `false` 时任务直接失败（`AI_DISABLED`） |
| `OJS_AI_BASE_URL` | 空 | OpenAI 兼容端点；当前联调值 `https://api.deepseek.com`；为空视为未配置 |
| `OJS_AI_API_KEY` | 空 | 优先读取；为空时回退 `DEEPSEEK_API_MYKEY`；均为空时不发送 `Authorization` 头 |
| `OJS_AI_MODEL` | 空 | 模型名；当前联调值 `deepseek-flash`；为空视为未配置 |
| `OJS_AI_TIMEOUT_SECONDS` | `60` | 单次调用超时 |
| `OJS_AI_MAX_RETRIES` | `1` | 5xx/连接拒绝的自动重试次数 |
| `OJS_AI_CONCURRENCY` | `2` | 分析并发数 |
| `OJS_AI_MAX_INPUT_CHARS` | `60000` | 发送给模型的代码字符上限（超出首尾保留） |
| `OJS_AI_TEACHING_MAX_ITEMS` | `50` | 单次教师批量最多提交数 |

---

## 12 风险与限制

1. **准确率依赖模型**：EV 样本由负责人标注；未达标时调整提示词或模型，不修改评测口径。
2. **短隐藏用例泄露检测有限**：长度 ≥16 按整行包含、4..15 按整行相等检测；长度 <4 仍依赖提示词与人工抽查。
3. **代码截断**：超长代码只发送首尾，缺陷可能位于截断区；界面不承诺覆盖全部行。
4. **模型费用与速率**：每次点击最多 1 次调用；教师批量上限 50；无后台轮询模型。
5. **教师批量无独立批次表**：`batchStatus` 由条目聚合，不保证跨并发请求的强一致；当前单实例可接受。
6. **无索引优化**：教师按版本查询未新增索引；数据量增长后可在 S9 追加迁移。

---

## 13 审批清单（请负责人逐项确认）

| 序号 | 事项 | 本规格选择 |
| --- | --- | --- |
| 1 | 范围 | 学生分析 + 教师 AI 错误类型总结（FR-L-06） |
| 2 | 模型接入 | OpenAI 兼容 HTTP，环境变量配置 |
| 3 | 未配置/不可用 | 建任务后由 worker 置 `FAILED`，提示“AI 分析暂不可用” |
| 4 | 队列 | 复用 `ai_analysis`，独立 `AnalysisSupervisor` |
| 5 | 数据模型 | 无 DDL、无新表 |
| 6 | 学生接口 | `POST/GET /api/student/submissions/{id}/analysis` |
| 7 | 教师接口 | `POST/GET /api/teacher/talk-queue/{problemId}/ai-summary` |
| 8 | 缓存键 | `STUDENT:<submissionId>:<hash>` / `TEACHING:<versionId>:<submissionId>:<hash>` |
| 9 | 输出契约 | `parseStatus + summary + defects[]`，解析失败回退原文 |
| 10 | 超时/重试 | 默认 60 秒；5xx 自动重试 1 次；手动重试只处理失败项 |
| 11 | 客户端 | 现有 JavaFX 视图扩展，不新增依赖 |
| 12 | 教师批量上限 | 默认 50 条，超出 `truncated=true` |
| 13 | 审批结论 | **2026-12-04 已批准**；模型端点/Key 来源、EV 样本、短用例检测策略见 §0.3 |
