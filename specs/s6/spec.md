# S6 学生端闭环实施规格（spec）

- 状态：**待项目负责人审批**（审批通过后才进入编码）
- 日期：2026-12-04
- 对应需求：[specs/student.md](../student.md)（FR-S-02..08、FR-S-10.4）、[specs/client-common.md](../client-common.md)（FR-C-03.3、FR-C-04）、[前端界面设计说明](../../基于Java的AI增强编程练习系统_前端界面设计说明_v0.1.txt)
- 本文件只描述 S6 的实现方案与验证口径，不修改 FR 需求文本；冲突时以需求文本为准并在交付时说明。

---

## 0 已确认决策与本次待审批事项

### 0.1 用户已裁定

| 编号 | 事项 | 结论 |
| --- | --- | --- |
| S6-R1 | 界面依赖 | 按《前端界面设计说明》新增界面依赖，不再坚持“零新增依赖”（2026-12-04） |
| 顺序 | S6 交付顺序 | 先服务端 API + IT，再 JavaFX 学生端界面 |

### 0.2 本次需要审批的决策

| 编号 | 议题 | 本规格选择 | 理由 / 影响 |
| --- | --- | --- | --- |
| S6-D1 | 学生题目接口前缀 | 新增 `/api/student/problems` 与 `/api/student/problems/{id}`，仅 `STUDENT` 可访问 | 与 `/api/teacher/**` 对称；教师端已有独立查询，不混用 |
| S6-D2 | 提交历史路径 | `GET /api/submissions?problemId=&page=`（复用现有资源，POST 语义不变） | REST 语义自然，避免再建一套学生提交路径；S4 行为不变 |
| S6-D3 | 通过率口径 | 分子=提交过且至少一次 `ACCEPTED` 的去重学生数；分母=提交过该题的去重学生数；分母 0 返回 `null` | FR-S-02.2；`null` 由客户端渲染为 `—`，避免 `0%`/`NaN` |
| S6-D4 | 本人状态 | `NOT_STARTED` / `ATTEMPTED` / `SOLVED`；存在 `ACCEPTED` 即 `SOLVED`，否则有任意提交为 `ATTEMPTED` | FR-S-02.1；筛选参数 `status` 使用同一枚举 |
| S6-D5 | 隐藏用例返回形态 | 详情只返回 `cases:[{caseNo,visible}]`，`visible` 恒为 `false`；样例由 `sampleMd` 展示，不返回任何 `test_case` 内容 | FR-S-03.2 字段级不泄露；不新增 `visible` 列，避免无消费方的 DDL |
| S6-D6 | 判题状态推送 | 新增出站事件表 `submission_status_event`；判题侧每次状态写入同事务追加一行；API 进程每 300 ms 拉取未发布行并投递 SSE 事件 `SUBMISSION_STATUS` | 判题在独立进程（`JudgeWorker`），内存 `EventHub` 无法跨进程；轮询 `submission` 会丢中间态，出站表保证顺序与完整性 |
| S6-D7 | SSE 事件载荷 | `{"submissionId":101,"problemId":7,"status":"RUNNING","updatedAt":1764775200000}` | 客户端只读状态；终态后调用 `GET /api/submissions/{id}` 取详情，避免事件体膨胀与泄露 |
| S6-D8 | 断线与重同步 | 客户端收到 `RESYNC_REQUIRED`、重连成功、或打开作答页时，一律重新查询当前提交状态 | FR-C-03.3、FR-S-06.6；不依赖进程内补发窗口 |
| S6-D9 | Markdown 渲染 | `commonmark-java` 渲染为 HTML + JavaFX `WebView` 展示；渲染前按 CommonMark 默认规则转义原始 HTML，并注入 CSP `default-src 'none'; style-src 'unsafe-inline'` | FR-S-03.3；代码块/表格/链接可用，脚本与外部资源不加载 |
| S6-D10 | 代码编辑器 | RichTextFX `CodeArea` + 行号 + 当前行高亮 + 正则式 Java 关键字着色；不实现补全/重构/调试 | FR-S-04.1、FR-S-04.5；RichTextFX 自带撤销与大数据量渲染能力 |
| S6-D11 | 草稿 | `~/.ojsystem/drafts/<account>/<problemId>.java`，UTF-8，原子写；编辑后每 30 秒保存一次（仅脏时），切换题目/退出前二次确认 | FR-S-09（原 S 级）提前落地，因设计说明 7.1 明确要求 |
| S6-D12 | AI 分析入口 | S6 只做入口占位：失败结果显示按钮，`ACCEPTED` 不显示；点击仅提示“AI 分析将在 S7 提供”，**不发任何请求** | FR-S-07.1/07.2 的界面约束；FR-S-07.3..07.5 归 S7 |
| S6-D13 | 界面依赖清单 | `atlantafx-base 2.0.1`、`richtextfx 0.11.2`、`ikonli-javafx 12.3.1` + `ikonli-feather-pack 12.3.1`、`commonmark 0.22.0`、`javafx-web 21` | 对应设计说明 §9.1；不引入 ControlsFX/MaterialFX（S6 无需其独有能力，减少体积） |
| S6-D14 | 状态事件表保留 | 事件行只增不删；S6 不实现归档任务，交付时记录容量风险与后续清理 SQL | 避免在 S6 引入调度清理；单实例规模可接受 |

---

## 1 目标与范围

### 1.1 本阶段交付

1. 学生题目列表：按知识点、难度、本人状态筛选；展示通过率与本人状态（FR-S-02）。
2. 学生题目详情：题面 Markdown、输入/输出说明、样例、限制、数据来源；不返回隐藏用例内容（FR-S-03）。
3. 提交历史：本人提交分页 20、按题目筛选；越权 404（FR-S-08）。
4. 判题状态 SSE 推送：`QUEUED`→`COMPILING`→`RUNNING`→`JUDGING`→终态；断线后按状态查询恢复（FR-S-06、FR-C-03.3、FR-C-04）。
5. JavaFX 学生端：设计令牌、通用组件、题目列表、作答页、结果面板、提交历史、草稿自动保存、AI 入口占位（设计说明 P-02..P-06）。
6. 服务端 IT/UT、客户端单测、协议与文档同步。

### 1.2 不做

- 不实现 AI 分析请求、结果展示与“有用/无用”反馈（S7；FR-S-07.3..07.5）。
- 不实现个人统计 P-07（C 级）。
- 不实现安装包、内置运行时与卸载（S8/S9；FR-C-01）。
- 不实现教师端界面改动（S5 已完成）。
- 不做题目搜索框（设计说明顶部搜索为公共区域，S6 只做工具条筛选；搜索留 S9）。
- 不新增题目模板字段；Java 模板由客户端内置生成。

---

## 2 总体架构

```text
ApiServer
  ├─ /api/student/problems[/{id}] -> StudentApi（STUDENT 角色校验 + 路由）
  │      └─ StudentProblemService
  │            └─ StudentProblemDao（发布题目 + 通过率 + 本人状态聚合）
  ├─ GET /api/submissions?problemId=&page= -> SubmissionService.history
  ├─ POST /api/submissions（S4，不变）
  └─ /api/events -> SseEndpoint -> EventHub
                              ▲
        StudentEventPoller ───┘（每 300 ms 读取 submission_status_event）

JudgeWorker（独立进程）
  └─ SubmissionDao 写状态时，同事务追加 submission_status_event

JavaFX 客户端
  ClientApp -> MainView -> StudentProblemListView / ProblemWorkspaceView / SubmissionHistoryView
                 ▲
  ConnectionManager（SSE） -> ClientApp.onEvent -> MainView.handleServerEvent
```

边界：

- 状态只由判题进程写；学生接口只读（FR-J-07.5）。
- 事件表与状态写入同事务，避免“状态已变但事件缺失”。
- 客户端所有判题状态只读服务端，不做本地推断（FR-S-06.1）。

---

## 3 数据模型变更（需 DDL 审批）

新增 `server/src/main/resources/db/04_s6_student.sql`（幂等迁移），并同步 `01_schema.sql`：

```sql
CREATE TABLE IF NOT EXISTS submission_status_event (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  submission_id BIGINT       NOT NULL,
  status        VARCHAR(32)  NOT NULL,
  created_at    DATETIME(3)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_sse_submission (submission_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='判题状态出站事件，供 API 进程投递 SSE';
```

约束：

- 不修改既有表；不新增 `test_case.visible` 列（S6-D5）。
- `TestDatabase.applySchema()` 追加执行 `04_s6_student.sql`。
- 迁移需负责人批准后执行；生产库执行前备份。

---

## 4 服务端接口

### 4.1 学生题目列表

`GET /api/student/problems?knowledge=&difficulty=&status=&page=`（`page` 预留，S6 返回全部匹配项，≤ 500 题）

- 角色：仅 `STUDENT`；其他角色 403 `AUTH_FORBIDDEN`；未登录 401。
- 只返回 `problem.status='PUBLISHED'` 且 `current_version_id` 非空的题目。
- `knowledge`：与 `problem.knowledge_points`（ASCII 逗号分隔）中的标签精确匹配，使用 `FIND_IN_SET`。
- `difficulty`：精确匹配 `problem.difficulty`。
- `status`：`NOT_STARTED|ATTEMPTED|SOLVED`，非法值 400 `PROTOCOL_INVALID_REQUEST`。
- 排序：`problem.id` 升序。
- 响应：

```json
[
  {"id":1,"title":"两数之和","difficulty":"简单","knowledgePoints":"数组,哈希",
   "passRate":0.5,"submittedStudents":4,"passedStudents":2,"myStatus":"SOLVED"}
]
```

- `passRate` 为 0..1 的小数；分母 0 时为 `null`。

### 4.2 学生题目详情

`GET /api/student/problems/{id}`

- 仅 `PUBLISHED` + 有当前版本；否则 404 `PROBLEM_NOT_FOUND`（草稿不暴露存在性）。
- 响应：

```json
{
  "id":1,"title":"两数之和","statementMd":"# 题目\n...","inputSpec":"...","outputSpec":"...",
  "sampleMd":"输入:\n1 2\n输出:\n3","knowledgePoints":"数组,哈希","difficulty":"简单",
  "timeLimitMs":1000,"memoryLimitMb":256,"dataSource":"IMPORTED",
  "cases":[{"caseNo":1,"visible":false},{"caseNo":2,"visible":false}]
}
```

- `cases` 仅含 `caseNo` 与 `visible`；`visible` 恒 `false`，不返回输入、期望输出、哈希。
- `dataSource` 取当前版本的 `IMPORTED|GENERATED`（FR-S-03.1 数据来源标注）。

### 4.3 提交历史

`GET /api/submissions?problemId=&page=`

- 仅返回 `student_id = 当前用户` 的提交；不存在或非本人一律 404，不暴露存在性（沿用 S4 口径）。
- `page` 从 1 开始，非法值 400 `PROTOCOL_INVALID_REQUEST`；固定每页 20。
- 排序：`created_at DESC, id DESC`。
- 响应：

```json
{"page":1,"size":20,"total":25,
 "items":[{"submissionId":101,"problemId":1,"problemTitle":"两数之和",
           "status":"WRONG_ANSWER","createdAtMillis":1764775200000,
           "elapsedMs":412,"heapPeakMb":48,"rssPeakMb":92,
           "totalCases":10,"passedCases":2}]}
```

- `SYSTEM_ERROR` 原样返回，不合并、不隐藏（FR-S-08.4）。

### 4.4 判题状态事件

事件类型 `SUBMISSION_STATUS`，带 SSE 序号；`data` 字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `submissionId` | long | 提交编号 |
| `problemId` | long | 题目编号 |
| `status` | string | `JudgeStatus` 名称 |
| `updatedAt` | long | 服务端状态更新时间（epoch 毫秒） |

- 只推送给提交者本人。
- 事件顺序 = `submission_status_event.id` 升序；同一提交不出现状态回退。
- 客户端收到终态后调用 `GET /api/submissions/{id}` 取逐用例结果。
- 重连/`RESYNC_REQUIRED` 后由客户端主动查询，不依赖补发。

### 4.5 错误码

复用现有错误码，不新增：

| 场景 | HTTP | code |
| --- | --- | --- |
| 非学生访问 `/api/student/**` | 403 | `AUTH_FORBIDDEN` |
| 题目不存在/未发布 | 404 | `PROBLEM_NOT_FOUND` |
| 历史页码/状态参数非法 | 400 | `PROTOCOL_INVALID_REQUEST` |
| 提交不存在或非本人 | 404 | `SUBMISSION_NOT_FOUND` |
| 数据库不可用 | 503 | `SERVICE_UNAVAILABLE` |

---

## 5 服务端实现清单（文件级）

| 文件 | 变更 |
| --- | --- |
| `common/.../api/ApiPaths.java` | 新增 `STUDENT_PROBLEMS`、`STUDENT_PROBLEMS_PREFIX` |
| `common/.../api/StudentProblemView.java` | 新增列表项 DTO |
| `common/.../api/StudentProblemDetail.java` | 新增详情 DTO（含 `CaseSummary` 内嵌 record） |
| `common/.../api/StudentSubmissionPage.java` | 新增历史分页 DTO |
| `common/.../api/StudentSubmissionView.java` | 新增历史项 DTO |
| `common/.../protocol/ServerEvent.java` | 新增常量 `SUBMISSION_STATUS` |
| `server/.../student/StudentProblemDao.java` | 新增：发布题目聚合查询、详情查询 |
| `server/.../student/StudentProblemService.java` | 新增：筛选参数解析、`myStatus`/`passRate` 映射、详情脱敏 |
| `server/.../student/StudentApi.java` | 新增：`/api/student/**` 路由与角色校验 |
| `server/.../student/StudentEventPoller.java` | 新增：游标读取事件表 → `EventHub.publish` |
| `server/.../judge/SubmissionService.java` | 新增 `history(studentId, problemId, page)` |
| `server/.../dao/SubmissionDao.java` | 新增 `countByStudent`；状态写入路径追加出站事件；新增 `readStatusEventsAfter` |
| `server/.../ApiServer.java` | 接入 `/api/student/` 前缀；`GET /api/submissions` 分支；启动/停止 poller |
| `server/.../ServerContext.java` | 装配 `StudentProblemService`、`StudentApi`、`StudentEventPoller` |
| `server/src/main/resources/db/01_schema.sql`、`04_s6_student.sql` | 新增事件表 |
| `server/src/test/.../db/TestDatabase.java` | 应用 `04_s6_student.sql` |

实现约束：

1. `SubmissionDao` 所有“更新提交状态”的 SQL 在同一连接内追加事件行；`resetInFlightToQueued` 不追加（恢复场景由客户端重查）。
2. `StudentEventPoller` 启动时把游标初始化为 `MAX(id)`，避免重启后重放历史；每批最多 200 条。
3. Poller 读取失败只记日志并保留游标，下一轮重试，不影响 API 请求。
4. `GET /api/submissions` 与 `POST /api/submissions` 共用路径，按 HTTP 方法分流。

---

## 6 客户端设计

### 6.1 目录与组件

```text
client/src/main/java/com/ojsystem/client/
  ui/Theme.java                 设计令牌（颜色/字号/间距/状态映射）
  ui/StatusBadge.java           胶囊状态标签（颜色+图标+文字）
  ui/StatusText.java            JudgeStatus → 中文文案/颜色/图标
  ui/MarkdownView.java          CommonMark + WebView 安全渲染
  ui/Toast.java                 顶部浮层提示（成功/警告/错误，错误手动关闭）
  student/StudentApiClient.java REST 调用与错误映射
  student/StudentProblemListView.java
  student/ProblemWorkspaceView.java
  student/SubmissionResultPanel.java
  student/SubmissionHistoryView.java
  student/DraftStore.java
  student/JavaTemplate.java
client/src/main/resources/css/oj.css
```

### 6.2 依赖（`client/pom.xml`）

| 依赖 | 版本 | 用途 |
| --- | --- | --- |
| `io.github.mkpaz:atlantafx-base` | 2.0.1 | 基础主题（PrimerLight），要求 JavaFX 21 |
| `org.fxmisc.richtext:richtextfx` | 0.11.2 | CodeArea 编辑器、行号、撤销 |
| `org.kordamp.ikonli:ikonli-javafx` | 12.3.1 | 图标运行时 |
| `org.kordamp.ikonli:ikonli-feather-pack` | 12.3.1 | Feather 线性图标 |
| `org.commonmark:commonmark` | 0.22.0 | Markdown → HTML |
| `org.openjfx:javafx-web` | 21（与现有 JavaFX 版本一致） | 题面渲染 |

验证：`mvn -q -pl client -am dependency:resolve` 与 `mvn -q -pl client -am compile` 必须通过。

### 6.3 页面与交互

**P-02 题目列表**

- 顶部工具条：难度下拉（全部/简单/中等/困难）、知识点下拉（从列表数据聚合）、状态下拉（全部/未开始/尝试过/已通过）、刷新。
- 行：8px 状态圆点 + 标题 + 难度文字 + 知识点标签 + 通过率（`—` 或百分比）+ 本人状态标签；整行点击进入作答页。
- 空状态：“没有符合条件的题目”，保留刷新按钮。
- 加载使用骨架行（3~5 行），不用转圈。

**P-03 作答页**

- `SplitPane` 4:6，分隔条可拖动、双击复位；左栏上限 720。
- 左栏：标题、难度/知识点、Markdown 题面、输入/输出说明、样例（等宽分块）、限制、数据来源。
- 右栏：工具栏（语言 `Java`、插入模板、提交）+ CodeArea（深色、行号、当前行高亮、Java 关键字着色）+ 底部结果面板。
- 提交按钮在请求中变为“判题中”并禁用；空代码/超 128 KB 在客户端拦截且不发请求。
- 草稿：打开时加载；每 30 秒脏检查保存；离开页面时若脏则二次确认。
- 提交成功后结果面板展示“排队中”与提交编号，并随 SSE 更新。
- 窗口默认 1440×900，最小 1280×800；最大化时左栏不超过 720。

**P-04 结果面板**

- 第一行：总体状态标签 + 耗时 + 内存峰值（堆/RSS）；失败时右侧“查看 AI 分析”。
- 第二行：用例胶囊；通过绿、失败红、未执行灰；悬停显示该用例耗时与内存。
- 折叠区：编译错误诊断（前 50 行，代码样式）。
- `SYSTEM_ERROR` 展示“服务异常，请联系管理员”与提交编号，不显示“答案错误”。
- `ACCEPTED` 不显示 AI 入口；其他失败状态显示入口，点击提示“AI 分析将在 S7 提供”，不发请求。
- 判题中保留已完成用例结果并显示旋转指示（仅旋转，不闪烁）。

**P-06 我的提交**

- 表格列：提交编号、题目、状态、提交时间、耗时、堆峰值；按题目下拉筛选。
- 分页 20，上一页/下一页与总数。
- 双击行打开该提交结果（只读面板）。
- 空状态：“暂无提交记录”。

**导航**

- `MainView` 按角色构建侧边栏（学生：题目练习、我的提交；教师保持现有三项）；当前项左侧 3px 主色条。
- 顶部栏保留连接状态、账号、安全退出；服务不可用时常驻横幅。

### 6.4 事件与恢复

- `ClientApp` 把 SSE 事件转发给 `MainView.handleServerEvent(ServerEvent)`：
  - `SUBMISSION_STATUS`：若当前作答页提交编号匹配，更新状态；终态时拉取详情。
  - `RESYNC_REQUIRED`：当前作答页与历史页重新拉取。
  - 未知类型忽略并记录日志。
- 重连成功后（`CONNECTED`）同样触发当前页重查，避免停留在“排队中”（FR-C-03.3、FR-S-06.6）。
- 服务不可用：提交失败提示“服务不可用（连接失败）”，保留代码，不生成任何本地判题结果（FR-S-12.1）。
- 超时/500：保留代码并提示；若响应含提交编号则展示（FR-S-12.2、12.3）。

### 6.5 客户端验证

- `MarkdownViewTest`（纯 Java 部分）：原始 HTML/`<script>` 被转义；代码块与表格生成预期标签。
- `DraftStoreTest`：临时目录下保存/读取/覆盖/账号隔离。
- `JavaTemplateTest`：模板含 `public class Main` 与 `import java.util.*;`，插入不清空已有代码（插入逻辑以纯函数测试）。
- 手工走查（MN）：列表筛选、空状态、作答页缩放、1000 行渲染 ≤ 2 秒、草稿 30 秒保存、AI 入口默认收起且不发请求。

---

## 7 测试计划

### 7.1 服务端

| 测试类 | 覆盖 |
| --- | --- |
| `FR_S_02_ProblemListIT` | 3 题列表字段；通过率 50% 与 `—`；知识点/难度/状态组合筛选；空结果；`myStatus` 只反映本人 |
| `FR_S_03_ProblemDetailIT` | 详情全字段；`cases` 仅 `caseNo`/`visible` 且不含输入输出；草稿 404；不存在 404 |
| `FR_S_08_SubmissionHistoryIT` | 25 条分页 20/5；按题目筛选；页码非法 400；`SYSTEM_ERROR` 原样；非本人 404 |
| `FR_S_06_StatusEventsIT` | 提交产生 `QUEUED` 事件；DAO 模拟 `COMPILING→RUNNING→JUDGING→ACCEPTED` 后 `pollOnce` 按序投递；重复 `pollOnce` 不重复；终态事件载荷；重连补发/`RESYNC_REQUIRED` 复用 S3 用例 |
| `StudentProblemDaoTest` | 通过率/状态聚合 SQL、`FIND_IN_SET`、空分母 |
| `SubmissionEventDaoTest` | 每次状态写入追加一行；同一事务；恢复不追加 |

### 7.2 客户端

- `mvn -q -pl client -am compile` 通过。
- 3 个纯 Java 单测通过。
- 手工走查记录写入 `checklist.md`。

### 7.3 命令

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
cd d:\TraeProjects\JavaProject\OJSystem
mvn -pl server -am "-Dtest=FR_S_02_ProblemListIT,FR_S_03_ProblemDetailIT,FR_S_08_SubmissionHistoryIT,FR_S_06_StatusEventsIT" "-Dsurefire.failIfNoSpecifiedTests=false" test
mvn -q test
mvn -q -pl client -am compile
```

> 注意：不能单独 `mvn -pl server test`（surefire 类路径问题），必须带 `-am`。

---

## 8 风险与未决

| 编号 | 风险 | 处理 |
| --- | --- | --- |
| S6-RK1 | 事件表持续增长 | S6 记录容量风险；提供清理 SQL（保留 7 天），归档任务归 S9 |
| S6-RK2 | WebView 在安装包中的原生依赖 | S6 只验证开发环境；安装包集成归 S8，交付时注明 |
| S6-RK3 | 新增依赖下载失败 | 实施前先 `dependency:resolve`；失败则回退：AtlantaFX→纯 CSS，CommonMark→自研最小渲染，RichTextFX 不可替代时报告阻塞 |
| S6-RK4 | 轮询间隔 300 ms 的推送延迟 | 满足 ≤ 1 秒；IT 用 `pollOnce()` 规避时间抖动 |
| S6-RK5 | `page` 参数在列表接口预留但未分页 | 题目规模 ≤ 500，S6 不分页；S9 再定 |

未决：R-08 已确认代码大小上限为 **128 KB**（2026-12-04），服务端与客户端同步调整。

---

## 9 审批清单

请项目负责人逐项确认：

- [ ] S6-D1 学生接口前缀 `/api/student/**`
- [ ] S6-D2 提交历史复用 `GET /api/submissions`
- [ ] S6-D3 通过率与 `null` 口径
- [ ] S6-D4 `myStatus` 三态与筛选值
- [ ] S6-D5 详情只返回 `{caseNo,visible}`、不新增列
- [ ] S6-D6 新增 `submission_status_event` 表（DDL）与 300 ms 轮询
- [ ] S6-D7 `SUBMISSION_STATUS` 事件载荷
- [ ] S6-D9 CommonMark + WebView + CSP
- [ ] S6-D10 RichTextFX 编辑器
- [ ] S6-D11 草稿目录与 30 秒自动保存
- [ ] S6-D12 AI 入口仅占位、不发请求
- [ ] S6-D13 依赖清单（AtlantaFX/RichTextFX/Ikonli/CommonMark/javafx-web）
- [ ] 测试计划与验收口径
