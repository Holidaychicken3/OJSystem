# S6 学生端闭环任务清单（tasks）

- 对应规格：[spec.md](spec.md)
- 状态：**待审批**；审批后按顺序执行，每完成一项更新状态。
- 约定：每个任务完成后附“变更文件 / 验证证据 / 风险或未决项”；DDL 与依赖安装单独标注闸门。
- 执行顺序：**Phase A 服务端 API + 测试 → Phase B JavaFX 学生端**（沿用 S5 裁定）。

---

## Phase A：服务端

### 任务 0 规格与 DDL 审批（闸门）

- [x] 已审批（2026-12-04）

**验收**

- 项目负责人逐项确认 [spec.md](spec.md) §9 审批清单。
- 未确认前不建表、不改代码。

---

### 任务 1 公共 DTO、路径与事件常量

- [x] 已完成（2026-12-04）

**变更**

- `common/.../api/ApiPaths.java`：新增 `STUDENT_PROBLEMS`、`STUDENT_PROBLEMS_PREFIX`。
- 新增 `StudentProblemView`、`StudentProblemDetail`（含 `CaseSummary`）、`StudentSubmissionView`、`StudentSubmissionPage`。
- `common/.../protocol/ServerEvent.java`：新增 `SUBMISSION_STATUS` 常量。

**验收**

- `mvn -q -pl common test` 通过。
- `Json.read/Json.write` 能正确序列化新 DTO；`StudentProblemDetail.cases` 字段级不包含输入/输出。

**闸门**：无。

---

### 任务 2 事件表、迁移与 DAO（需 DDL 审批）

- [x] 已完成（2026-12-04，DDL 已批准）

**变更**

- `01_schema.sql` 与新增 `04_s6_student.sql`：`submission_status_event`。
- `TestDatabase.applySchema()` 追加迁移。
- `SubmissionDao`：
  - 状态写入路径（`updateStatus`、`updateStatusIfCurrent`、`saveJudgeResult`）同事务追加事件行。
  - 新增 `readStatusEventsAfter(long cursor, int limit)`（联表取 `student_id`、`problem_id`）。
  - 新增 `countByStudent(studentId, problemId)`。
  - `resetInFlightToQueued` 不追加事件。
- `SchemaTest` 覆盖新表与索引。

**验收**

- `SchemaTest`、`CoreDaoTest`、`ResultDaoTest` 通过。
- `SubmissionEventDaoTest`：每次状态变更恰好 1 行；失败回滚不留事件；恢复不追加。

**闸门**：**需负责人批准 DDL**；生产库执行前备份。

---

### 任务 3 学生题目查询服务

- [x] 已完成（2026-12-04）

**变更**

- 新增 `student/StudentProblemDao.java`、`student/StudentProblemService.java`。
- 通过率、`myStatus`、筛选 SQL 与参数解析。
- 详情脱敏：`cases` 只含 `caseNo`/`visible=false`；草稿/未发布 404。

**验收**

- `StudentProblemDaoTest`：通过率 4 人 2 通过 → 0.5；0 人 → null；`FIND_IN_SET` 命中与不命中；本人状态三态。
- `FR_S_02_ProblemListIT`、`FR_S_03_ProblemDetailIT` 全部通过。

**闸门**：无。

---

### 任务 4 学生接口路由与提交历史

- [x] 已完成（2026-12-04）

**变更**

- 新增 `student/StudentApi.java`：`/api/student/problems`、`/api/student/problems/{id}`；仅 `STUDENT`。
- `ApiServer`：接入 `/api/student/`；`GET /api/submissions` 分流。
- `SubmissionService.history(studentId, problemId, page)`；`SubmissionDao` 分页查询。

**验收**

- `FR_S_08_SubmissionHistoryIT`：25 条分页、题目筛选、非法页码 400、非本人 404、`SYSTEM_ERROR` 原样。
- 学生访问教师接口仍 403；教师访问学生接口 403。

**闸门**：无。

---

### 任务 5 判题状态事件投递

- [x] 已完成（2026-12-04）

**变更**

- 新增 `student/StudentEventPoller.java`：游标初始化、300 ms 批读、`EventHub.publish`。
- `ServerContext` 装配；`ApiServer` 在上下文解析后启动、`stop()` 时停止。
- 事件载荷 `{submissionId,problemId,status,updatedAt}`。

**验收**

- `FR_S_06_StatusEventsIT`：`QUEUED` 事件；`COMPILING→RUNNING→JUDGING→ACCEPTED` 按序投递；重复 `pollOnce` 不重复；终态载荷正确；只投递给提交者。
- 断线重连复用 `FR_C_03_HeartbeatIT` 的补发与 `RESYNC_REQUIRED` 用例。

**闸门**：无（不执行判题，DAO 直接模拟状态）。

---

### 任务 6 Phase A 收尾

- [x] 已完成（2026-12-04，`mvn -q test` 全绿：208 tests / 0 failures / 0 errors）

**变更**

- `docs/protocol.md`：新增 §9 学生端接口与 `SUBMISSION_STATUS`。
- `docs/decisions.md`：D-010（S6 方案）、D-011（事件出站表与 WebView 选择）。
- `README.md`：S6 状态与验证命令。

**验收**

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
cd d:\TraeProjects\JavaProject\OJSystem
mvn -q test
```

- 全量测试通过；勾选本阶段 tasks/checklist。

**闸门**：无。

---

## Phase B：JavaFX 学生端

### 任务 7 依赖与设计令牌

- [x] 已完成（2026-12-04，依赖可解析，客户端编译通过）

**变更**

- `client/pom.xml`：AtlantaFX、RichTextFX、Ikonli+Feather、CommonMark、javafx-web。
- 新增 `ui/Theme.java`、`ui/StatusText.java`、`ui/StatusBadge.java`、`resources/css/oj.css`。
- `MainView` 应用主题与顶部栏样式；窗口默认 1440×900、最小 1280×800。

**验收**

- `mvn -q -pl client -am dependency:resolve`、`mvn -q -pl client -am compile` 通过。
- 状态色与设计说明 §4.3 一致；状态标签同时含颜色、图标、文字。

**闸门**：依赖需可下载；失败按 spec §8 S6-RK3 回退并报告。

---

### 任务 8 通用组件：Markdown、Toast、骨架屏

- [x] 已完成（2026-12-04，`MarkdownViewTest` 3 项通过）

**变更**

- 新增 `ui/MarkdownView.java`（CommonMark + WebView + CSP + 链接拦截）。
- 新增 `ui/Toast.java`；列表骨架行组件。
- `MarkdownViewTest`。

**验收**

- 原始 HTML/`<script>` 被转义；代码块等宽、表格正常；外部资源不加载。
- `MarkdownViewTest` 通过。

**闸门**：无。

---

### 任务 9 学生 API 客户端与草稿存储

- [x] 已完成（2026-12-04，`DraftStoreTest`、`JavaTemplateTest` 通过）

**变更**

- 新增 `student/StudentApiClient.java`：列表、详情、提交、结果、历史；错误映射复用 `ClientException` 口径。
- 新增 `student/DraftStore.java`、`student/JavaTemplate.java`。
- `DraftStoreTest`、`JavaTemplateTest`。

**验收**

- 3 个客户端单测通过。
- 409 重复提交可从 message 提取已有提交编号；503/超时映射为服务不可用提示。

**闸门**：无。

---

### 任务 10 学生题目列表页

- [x] 已完成（2026-12-04，编译通过；实机走查待执行）

**变更**

- 新增 `student/StudentProblemListView.java`。
- `MainView` 学生角色侧边栏（题目练习、我的提交）与内容切换。

**验收**

- FR-S-02.1..02.5 手工走查：筛选组合、通过率 `—`、空状态、本人状态。
- 学生账号可见入口；教师保持原界面。

**闸门**：无。

---

### 任务 11 作答页与代码编辑器

- [x] 已完成（2026-12-04，编译通过；1000 行渲染与实机走查待执行）

**变更**

- 新增 `student/ProblemWorkspaceView.java`：4:6 SplitPane、题面、样例、限制、数据来源。
- RichTextFX CodeArea：行号、当前行高亮、Java 关键字着色、撤销。
- 插入模板、客户端校验、提交、草稿 30 秒自动保存、离开二次确认。
- 窗口关闭脏检查回调至 `ClientApp`。

**验收**

- FR-S-04.1..04.5 手工走查；1000 行渲染 ≤ 2 秒。
- FR-S-05.2/05.3 双侧校验；FR-S-05.4 重复提交提示。
- 提交后显示“排队中”与提交编号。

**闸门**：无。

---

### 任务 12 判题结果面板与 SSE 联动

- [x] 已完成（2026-12-04，事件链路 IT 通过；界面走查待执行）

**变更**

- 新增 `student/SubmissionResultPanel.java`：总体状态、耗时/内存、用例胶囊、编译诊断折叠、AI 入口占位。
- `ClientApp` / `MainView` 事件转发；`RESYNC_REQUIRED` 与重连后重查当前提交。
- `SYSTEM_ERROR` 与服务不可用文案分层。

**验收**

- FR-S-06.1..06.6 手工走查；状态更新 ≤ 1 秒、无回退；终态自动拉详情。
- FR-S-07.1/07.2 入口显隐正确；点击不发请求（抓包/日志确认）。
- FR-S-12.1..12.4 手工走查。

**闸门**：无。

---

### 任务 13 提交历史页

- [x] 已完成（2026-12-04，编译通过；实机走查待执行）

**变更**

- 新增 `student/SubmissionHistoryView.java`：表格、题目筛选、分页 20、空状态。
- 双击打开只读结果面板。

**验收**

- FR-S-08.1/08.2/08.4 手工走查；分页与总数一致。
- 非本人提交不展示（由服务端 404 兜底）。

**闸门**：无。

---

### 任务 14 Phase B 收尾

- [x] 已完成（2026-12-04，全量测试 208/0/0/0，客户端编译通过；MN 走查待实机）

**变更**

- `docs/protocol.md` 客户端事件处理补充。
- `specs/README.md` 同步 S6 状态。
- 交付四项：变更清单、验证证据、风险说明、未决事项。

**验收**

```powershell
mvn -q test
mvn -q -pl client -am compile
```

- 全量测试通过；客户端编译通过；手工走查记录归档。

**闸门**：无。

---

## 执行顺序

```text
0 -> 1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10 -> 11 -> 12 -> 13 -> 14
      ^    ^
      |    └─ 任务 2 需要 DDL 审批
      └─ 任务 0 规格审批是硬闸门
```
