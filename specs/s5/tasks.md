# S5 题目管理与出题向导任务清单（tasks）

- 对应规格：[spec.md](spec.md)
- 状态：**待审批**；审批后按顺序执行，每完成一项更新状态。
- 约定：每个任务完成后附“变更文件 / 验证证据 / 风险或未决项”；涉及改表、执行教师代码的步骤单独标注闸门。
- 执行顺序：**Phase A 服务端 API + 测试 → Phase B JavaFX 教师界面**（用户 2026-12-04 裁定）。

---

## Phase A：服务端

### 任务 0 规格审批（闸门）

- [x] 已审批（2026-12-04）

**验收**

- 项目负责人逐项确认 [spec.md](spec.md) §11 审批清单。
- 未确认前不改表、不写代码。

---

### 任务 1 公共协议、模型与哈希工具

- [x] 已完成（2026-12-04）

**变更**

- `common/.../api/ErrorCode.java`：新增 14 个教师端错误码（spec §4.3）。
- `common/.../api/ApiPaths.java`：新增 6 个教师路径常量。
- 新增 DTO：`ProblemUpsertRequest`、`ProblemView`、`CreateVersionRequest`、`LimitsRequest`、`ScriptPayload`、`ScriptView`、`VersionView`、`CaseFilePayload`、`ImportCasesRequest`、`ImportedCaseView`、`ImportResultView`、`CaseCheckView`、`CheckResultView`、`GenerateCaseView`、`GenerateResultView`、`FreezeResultView`、`PublishRequest`、`TeacherSubmissionView`、`TeacherSubmissionPage`、`TeacherSubmissionDetail`、`TalkQueueItem`、`TalkQueueResponse`。
- 新增枚举/模型：`ProblemStatus`、`VersionStatus`、`ScriptRole`、`ScriptInfo`。
- `Problem`、`ProblemVersion` 扩展组件，保留旧构造器重载。
- 新增 `common/.../crypto/DataHashes.java`：`sha256Hex`、`aggregate(List<TestCase>)`。

**验收**

- `mvn -q -pl common test` 通过。
- `Json.read/Json.write` 能正确序列化全部新 record 与枚举。
- `DataHashesTest` 覆盖单用例哈希、聚合哈希与用例顺序无关性。

**闸门**：无。

---

### 任务 2 表结构、DAO 与模型映射（需 DDL 审批）

- [x] 已完成（2026-12-04，DDL 已批准）

**变更**

- `server/src/main/resources/db/01_schema.sql`：新增 `problem.status`；`problem_version.status`、脚本元数据、检查时间/标记、`frozen_at`；`checker_source` 可空。
- 新增 `server/src/main/resources/db/03_s5_teacher.sql`：幂等迁移（`information_schema` + `PREPARE/EXECUTE/DEALLOCATE`）。
- `TestDatabase.applySchema()` 追加 `03_s5_teacher.sql`。
- `ProblemDao`：映射新列；新增 `insertDraftVersion`、`update(Problem)`、`updateVersion(ProblemVersion)`、`replaceTestCases(versionId, cases, caseCount)`、`publishDraftVersion(...)`、`findVersionOwnedBy(...)`。
- `SubmissionDao`：新增 `listForTeacher`、`countForTeacher`、`findForTeacher`、`aggregateTalkQueue`。
- `Fixtures`、`JudgeTestSupport` 适配新构造器（旧重载若保留则零改动）。

**验收**

- `SchemaTest` 证明新列存在、`checker_source` 可为 NULL。
- `CoreDaoTest` 覆盖：草稿版本插入/更新、已发布版本更新被拒、`replaceTestCases` 原子性（delete + insert 失败回滚）、发布事务写 `approval` 与 `problem.current_version_id`。
- 既有 S2/S3/S4 测试仍通过。

**闸门**：**需负责人批准 DDL**；生产库执行需备份与人工确认。

---

### 任务 3 沙箱通用执行能力

- [x] 已完成（2026-12-04）

**变更**

- `judge/sandbox/Sandbox.java`：新增 `compileProgram`、`runProgram`。
- `ProcessSandbox`、`ContainerSandbox`：实现角色目录编译与带参数运行；`outputLimitBytes` 可配置；剩余限制与学生代码一致。
- `ProcessSandbox` 内部 `runProgram` 增加输出上限参数；容器后端复用现有命令构造与清理。

**验收**

- 单测/小 IT：`Generator` 接收两个命令行参数并输出；`Reference` 从标准输入读取；三角色目录互不覆盖。
- 沙箱未就绪时返回 `SANDBOX_NOT_READY`，不执行教师代码。
- 结束后无残留容器/进程与临时目录。

**闸门**：执行教师代码需要 Docker 就绪（默认容器后端）。

---

### 任务 4 导入校验与导入接口（FR-T-03）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `teacher/TestCaseImportValidator.java`、`ImportValidationException.java`、`JavaSource.java`。
- `TeacherProblemService.importCases` / `TeacherApi` 路由 `POST /versions/{vid}/cases/import`。
- 导入使用 64 MB 请求体上限。

**验收**

- `TestCaseImportValidatorTest` 覆盖 spec §5.1 全部错误码与消息。
- `FR_T_03_ImportIT`：合法 3 组、缺失、多余、空文件、非 UTF-8、超 10 MB、`case01.in`、`../case1.in`、51 组、失败后用例数为 0。
- 导入成功后 `case_count` 与行数一致。

**闸门**：无（不执行代码）。

---

### 任务 5 题目/版本/限制接口（FR-T-01、FR-T-02、FR-T-06）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `teacher/TeacherProblemService.java`、`teacher/TeacherApi.java`。
- `ApiServer` 接入 `/api/teacher/` 前缀与教师角色校验。
- `ServerContext` 装配教师服务。
- 路由：题目 CRUD、版本创建/查询、限制更新、`reopen`。

**验收**

- `FR_T_01_ProblemCreateIT`：创建成功、字段级 400、草稿提交 404、跨教师 403、教师 B 不可编辑 A 的题。
- `FR_T_02_DataSourceIT`：两种来源、重复选源 409、发布后修改 409、`IMPORTED` 禁止生成器字段。
- `FR_T_06_LimitsIT`：合法/越界、模式字段互斥、发布后修改 409。
- 非教师访问返回 403 `AUTH_FORBIDDEN`。

**闸门**：无（不执行代码）。

---

### 任务 6 脚本上传与编译（FR-T-05）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `teacher/ScriptService.java`。
- `PUT /versions/{vid}/scripts/{role}`；1 MB 请求体上限。
- 入口类识别、`package` 检查、256 KB 上限、SHA-256、编译诊断。

**验收**

- `JavaSourceTest` 覆盖单入口/多入口/无入口/`package`。
- `FR_T_05_ScriptUploadIT`：三脚本上传、缺项、非 `.java`、0 字节、`package`、编译错误、256 KB 边界、同名 `public class Main` 分目录编译。
- 编译失败不保存任何字节。

**闸门**：编译教师代码需要沙箱就绪。

---

### 任务 7 数据生成（FR-T-07）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `teacher/DataPipelineService.generate`。
- `POST /versions/{vid}/generate`。
- 生成器编译一次，逐用例 `java <mainClass> <seed> <caseNo>`；10 s / 256 MB / 10 MB 输出上限。

**验收**

- `FR_T_07_GenerationIT`：10 组生成、同种子逐字节一致、换种子不同、生成器异常/超时定位到用例、单文件超 10 MB 拒绝。
- 失败批次不写入任何用例。

**闸门**：执行教师代码需要沙箱就绪。

---

### 任务 8 一致性检查、体检与固化（FR-T-04、FR-T-08、FR-T-09）

- [x] 已完成（2026-12-04）

**变更**

- `DataPipelineService.checkConsistency`、`healthCheck`、`freeze`。
- `JudgeEngine` 加载用例后校验 `data_hash`（仅 64 位十六进制）。
- `test_case` 更新使用 `(version_id, case_no)` 唯一键，重复固化不增行。

**验收**

- `FR_T_04_CheckerConsistencyIT`：全通过、第 2 组失败、编译失败、超时、未检查不可固化/发布。
- `FR_T_08_HealthCheckIT`：全通过、TLE、MLE、RE、IMPORT 拒绝体检、沙箱限制生效。
- `FR_T_09_FreezeIT`：期望输出落库、整体哈希稳定、重复固化幂等、篡改后期判题 `SYSTEM_ERROR/DATA_HASH_MISMATCH`、判题不调用生成器/参考解。

**闸门**：执行教师代码需要沙箱就绪。

---

### 任务 9 发布与审批（FR-T-10）

- [x] 已完成（2026-12-04）

**变更**

- `TeacherProblemService.publish`。
- 前置检查、事务发布、`approval` 记录、发布后只读。

**验收**

- `FR_T_10_PublishIT`：未勾选 400、状态/检查不满足 409 且列出未通过项、成功发布、审批记录操作人正确、发布后改限制/脚本 409、发布后学生提交返回 200 `QUEUED`。

**闸门**：无。

---

### 任务 10 教师提交记录与讲题队列（FR-T-13、FR-T-14）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `TeacherSubmissionService`、`TalkQueueService`。
- `GET /api/teacher/submissions`、`GET /api/teacher/submissions/{sid}`、`GET /api/teacher/talk-queue`。
- 分页 20；筛选题目/学号/状态；详情含隐藏用例输入与期望输出。

**验收**

- `FR_T_13_TeacherSubmissionsIT`：筛选组合、分页、跨教师 403、学生 403、隐藏用例可见。
- `FR_T_14_TalkQueueIT`：30%/25% 边界、先 WA 后通过仍计入、仅编译错误不计入、重复统计一致、只返回本人题目。
- 不实现 FR-T-14.5（S5-D5）。

**闸门**：无。

---

### 任务 11 文档、全量验证与交付

- [x] 已完成（2026-12-04，全量 176 用例通过）

**变更**

- `docs/protocol.md`：教师 API、状态机、错误码、示例。
- `docs/decisions.md`：D-008（S5 方案）、D-009（教师边界与 14.5 延期）。
- `README.md`：S5 状态与命令。
- `skills/problem-package.md`、`specs/README.md`：同步 R-01/02/03。
- 交付四项：变更清单、验证证据、风险说明、未决事项。

**验收**

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
cd d:\TraeProjects\JavaProject\OJSystem
mvn -q test
```

- 全量测试通过；沙箱未就绪的跳过项在报告中注明。
- 手工走查：两种模式各发布一题；学生端可提交；参考解超时时发布被阻断。

**闸门**：无。

---

## Phase B：JavaFX 教师界面

> Phase A 全部验收通过后开始；以下为文件级边界，具体控件与交互在 Phase A 验收后补充到 spec 附录。

### 任务 12 客户端教师模块骨架

- [x] 已完成（2026-12-04，`mvn -q -pl client -am compile` 通过）

**变更**

- 新增 `client/.../teacher/TeacherProblemView.java`（列表 + 新建入口）。
- 新增 `client/.../teacher/ProblemWizardView.java`（五步容器与步骤导航）。
- 新增 `client/.../teacher/TeacherApiClient.java`（调用 Phase A 接口，复用现有 `HttpUtil`/会话）。
- 主界面增加教师角色入口（仅 `TEACHER` 可见）。

**验收**

- 教师登录后可打开题目列表；学生账号不可见入口。
- 列表展示状态（DRAFT/CHECKED/PUBLISHED）与当前版本。

---

### 任务 13 五步向导：基本信息与数据来源

- [x] 已完成（2026-12-04；Markdown 暂为纯文本预览，渲染复用待 S6）

**变更**

- 步骤 1：标题、Markdown 题面、输入/输出说明、样例、知识点、难度；字段级错误展示。
- 步骤 2：`IMPORTED` / `GENERATED` 二选一；选定后不提供切换控件，提示“请新建版本”。
- Markdown 预览复用与 S6 相同的渲染实现。

**验收**

- FR-T-01.1..01.5、FR-T-02.1..02.4 的人工走查记录。
- 保存失败不丢失已填内容。

---

### 任务 14 五步向导：数据与脚本

- [x] 已完成（2026-12-04）

**变更**

- 导入模式：文件选择/拖入、配对结果、逐文件错误展示（FR-T-03）。
- 生成模式：三脚本上传、编译错误定位、生成进度与失败用例（FR-T-05、FR-T-07）。
- 一致性检查与体检结果表格（FR-T-04、FR-T-08）。

**验收**

- 导入 3 组成功、缺 `case3.out` 显示“缺失”；生成 10 组显示进度与哈希。
- 编译错误显示文件名与行号。

---

### 任务 15 五步向导：限制、确认与发布

- [x] 已完成（2026-12-04）

**变更**

- 限制表单（时间/内存；生成模式另含用例数/种子）与“未经实测”标注（FR-T-06）。
- 固化结果、数据哈希、预览信息。
- 责任确认勾选与发布按钮；前置检查失败时列出未通过项（FR-T-09、FR-T-10）。

**验收**

- 未勾选确认时发布不可用；参考解超时/体检失败时发布被阻断并显示原因。
- 发布成功后列表状态变为 `PUBLISHED`。

---

### 任务 16 教师提交记录与讲题队列界面

- [x] 已完成（2026-12-04）

**变更**

- 提交列表（题目/学号/状态筛选、分页 20）与详情（隐藏用例输入/期望输出）。
- 讲题队列：失败率、建议讲解标记、排序；FR-T-14.5 按钮不出现。

**验收**

- 筛选与分页结果正确；越权请求提示无权限。
- 失败率 30% 显示“建议讲解”，25% 不显示。

---

## 执行顺序

```text
0 -> 1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10 -> 11 -> 12 -> 13 -> 14 -> 15 -> 16
         ^    ^                   ^
         |    |                   └─ 任务 6/7/8 的实际执行需要沙箱就绪
         |    └─ 任务 2 需要 DDL 审批
         └─ 任务 0 规格审批是硬闸门
```
