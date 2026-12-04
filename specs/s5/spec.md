# S5 题目管理与出题向导实施规格（spec）

- 状态：**待项目负责人审批**（审批通过后才进入编码）
- 日期：2026-12-04
- 对应需求：[specs/teacher.md](../teacher.md)（FR-T-01..10、FR-T-13、FR-T-14）、[specs/non-goals.md](../non-goals.md)、[skills/problem-package.md](../../skills/problem-package.md)、流程说明 3.6
- 本文件只描述 S5 的实现方案与验证口径，不修改 FR-T 需求文本；两者冲突时以需求文本为准并在交付时说明。

---

## 0 已确认决策与本次待审批事项

### 0.1 用户已裁定（2026-12-04）

| 编号 | 事项 | 结论 |
| --- | --- | --- |
| R-01 | 用例文件命名 | `case<n>.in` / `case<n>.out`；`n` 从 1 开始、不补零；单文件 ≤ 10 MB、用例数 ≤ 50 |
| R-02 | 脚本格式 | 只要求可编译且有 `main`，不强制 `public class Main`；三角色各自独立目录编译，入口类自动识别 |
| R-03 | 生成器传参 | 命令行参数 `java Generator <seed> <caseNo>` |
| 顺序 | S5 交付顺序 | 先服务端 API + 测试，再 JavaFX 教师界面 |

### 0.2 本次需要审批的决策

| 编号 | 议题 | 本规格选择 | 理由 / 影响 |
| --- | --- | --- | --- |
| S5-D1 | 表结构变更 | 新增 `problem.status`、`problem_version.status` 与脚本元数据/检查时间字段；`checker_source` 改为可空 | 允许“先建草稿版本、后上传校验器”；不改现有 10 张表之外的表 |
| S5-D2 | 导入传输格式 | JSON + Base64（`contentBase64`）；单文件 ≤ 10 MB、≤ 50 组，**单次请求总量 ≤ 64 MB** | 能严格判定非 UTF-8；总量上限防止服务端内存被打满 |
| S5-D3 | 版本状态机 | `DRAFT → CHECKED → PUBLISHED`，另提供 `CHECKED → DRAFT` 重新编辑；只有 `DRAFT` 可改，只有 `CHECKED` 可发布 | 对应 FR-T-04.5、FR-T-09、FR-T-10.5；发布后必须新建版本 |
| S5-D4 | 教师数据范围 | 本轮以“本人创建的题目”为边界；教师 B 访问教师 A 的题目/提交返回 403；不新增教师-班级授权表 | 现有表无教师与班级的绑定关系；FR-T-13.3 的“所授班级”以本人题目为等价边界 |
| S5-D5 | FR-T-14.5 AI 错误类型总结 | **延期到 S7（AI 分析阶段）**；S5 只实现失败率统计、建议标记、排序与越权校验（FR-T-14.1..14.4、14.6、14.7） | S7 才具备模型调用与缓存能力；避免在 S5 引入未定型的 AI 依赖 |
| S5-D6 | 沙箱复用方式 | 扩展 `Sandbox` 增加“按角色目录编译 + 带参数运行”的通用方法；生成器/参考解/校验器全部走同一沙箱 | 不复制判题逻辑，教师代码仍受时间、内存、输出上限与禁网约束（FR-T-08.6） |
| S5-D7 | 脚本与用例存储 | 源码、输入、期望输出全部存 MySQL（复用 `problem_version` / `test_case`），不落地为工程目录文件 | 与 D-004 一致；路径穿越只出现在入参校验层 |
| S5-D8 | JavaFX 教师界面 | Phase B 在服务端 API 全绿后实施；本规格先给出文件级边界，细节在 Phase A 验收后补充到本文件附录 | 遵守用户裁定的交付顺序 |

---

## 1 目标与范围

### 1.1 本阶段交付

1. 教师题目 CRUD：标题、题面 Markdown、输入/输出说明、样例、知识点、难度；创建人隔离。
2. 版本与数据来源：`IMPORTED` / `GENERATED`；选定后不可切换；发布后只读。
3. 导入模式：文件命名/配对/编码/大小/空文件/路径穿越/数量上限校验，原子导入。
4. 脚本上传：生成器、参考解、校验器；`.java`、≤ 256 KB、无 `package`、可编译、入口类自动识别、SHA-256 记录。
5. 限制配置：时间/内存；生成模式另含用例数与随机种子。
6. 生成模式：按种子逐用例生成输入，可复现，失败可定位。
7. 校验器一致性检查、参考解资源体检。
8. 数据固化：期望输出、逐用例哈希与整体数据哈希，绑定版本。
9. 责任确认与发布：写 `approval`，更新题目当前版本，学生端立即可提交。
10. 教师提交记录查看、讲题队列统计（不含 AI 总结）。
11. 服务端 IT/UT 与协议文档；Phase B 的 JavaFX 五步向导。

### 1.2 不做

- 不实现 FR-T-14.5 AI 错误类型总结（延期 S7，S5-D5）。
- 不新增教师-班级授权表，不做班级维度的数据隔离（S5-D4）。
- 不做富文本题面编辑器、外部 OJ 抓取（非目标 N4、N10）。
- 不新增第三方依赖（沿用 Jackson、JUnit、SLF4J、Logback、OpenJFX）。
- 不实现学生端题目列表/题面页（S6）；S5 只保证发布后 `problem.current_version_id` 可被现有提交链路读取。

---

## 2 总体架构

```text
ApiServer
  └─ /api/teacher/**  -> TeacherApi（教师角色校验 + 路由）
        ├─ TeacherProblemService  题目/版本/限制/导入/发布
        │    ├─ TestCaseImportValidator  纯校验（UT）
        │    ├─ JavaSource               入口类识别 / package 检查（UT）
        │    └─ ProblemDao               版本与用例持久化
        ├─ ScriptService          脚本上传/编译（复用 Sandbox）
        ├─ DataPipelineService    生成/一致性检查/体检/固化（复用 Sandbox）
        ├─ TeacherSubmissionService  提交记录查询（FR-T-13）
        └─ TalkQueueService          讲题队列统计（FR-T-14）

Sandbox（S4 接口，本阶段扩展）
  ├─ ContainerSandbox（默认）
  └─ ProcessSandbox（回退）

MySQL：problem / problem_version / test_case / submission / judge_record / approval
```

边界：

- 教师代码（生成器、参考解、校验器）与学生代码走同一 `Sandbox`，不因“教师代码”放宽限制（FR-T-08.6）。
- 判题只读固化后的 `test_case`；生成器与参考解在固化后不再被调用（FR-T-09.3）。
- 所有写操作先校验归属（`problem.created_by = 当前教师`），再校验版本状态。

---

## 3 数据模型变更（需 DDL 审批）

### 3.1 表结构

`server/src/main/resources/db/01_schema.sql` 同步修改（新库直接生效），并新增 `03_s5_teacher.sql` 供已有库升级。

```sql
-- problem：题目状态
ALTER TABLE problem
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' AFTER difficulty;

-- problem_version：版本状态、脚本元数据、检查结果
ALTER TABLE problem_version
  MODIFY COLUMN checker_source MEDIUMTEXT NULL,
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' AFTER data_source,
  ADD COLUMN generator_file_name   VARCHAR(128) NULL,
  ADD COLUMN generator_size_bytes  INT          NULL,
  ADD COLUMN generator_sha256      CHAR(64)     NULL,
  ADD COLUMN reference_file_name   VARCHAR(128) NULL,
  ADD COLUMN reference_size_bytes  INT          NULL,
  ADD COLUMN reference_sha256      CHAR(64)     NULL,
  ADD COLUMN checker_file_name     VARCHAR(128) NULL,
  ADD COLUMN checker_size_bytes    INT          NULL,
  ADD COLUMN checker_sha256        CHAR(64)     NULL,
  ADD COLUMN checker_checked_at    DATETIME(3)  NULL,
  ADD COLUMN checker_check_passed  TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN health_checked_at     DATETIME(3)  NULL,
  ADD COLUMN health_check_passed   TINYINT(1)   NOT NULL DEFAULT 0,
  ADD COLUMN frozen_at             DATETIME(3)  NULL;
```

`03_s5_teacher.sql` 必须可重复执行：用 `information_schema.columns` 判断列是否存在，再 `PREPARE/EXECUTE/DEALLOCATE` 执行 DDL（SQL 文本中不含内部分号）。`TestDatabase.applySchema()` 在 `01_schema.sql` 之后执行 `03_s5_teacher.sql`。

### 3.2 状态机

- `problem.status`：`DRAFT`、`PUBLISHED`。首次发布置 `PUBLISHED`；之后保持 `PUBLISHED`（`current_version_id` 指向当前版本）。
- `problem_version.status`：
  - `DRAFT`：可上传脚本、导入/生成数据、改限制、执行检查、固化。
  - `CHECKED`：已固化且前置检查通过，仅允许发布或“重新编辑”。
  - `PUBLISHED`：只读快照；任何修改返回 409。
- 合法动作：

| 动作 | 允许状态 | 结果 |
| --- | --- | --- |
| 上传脚本 / 导入 / 生成 / 改限制 / 一致性检查 / 体检 | `DRAFT` | 保持或回到 `DRAFT`，清空受影响的检查标记与固化标记 |
| 固化（freeze） | `DRAFT` 且用例数、检查项满足 | `CHECKED`，写 `data_hash`、`frozen_at` |
| 重新编辑（reopen） | `CHECKED` | `DRAFT`，清空 `data_hash`、`frozen_at`，保留用例与脚本 |
| 发布（publish） | `CHECKED` 且确认勾选 | `PUBLISHED`，写 `confirmed_by/at` 与 `approval` |
| 新建版本 | 题目已有 `PUBLISHED` 版本且无 `DRAFT/CHECKED` 版本 | 新 `DRAFT`，`version_no = max+1` |

- 任一写操作使用 `UPDATE ... WHERE id=? AND status='DRAFT'`；影响行数为 0 时返回 409 `VERSION_STATE_INVALID`。
- 发布事务：`problem_version` 置 `PUBLISHED` + `problem.current_version_id`/`status='PUBLISHED'` + 插入 `approval`，同一事务。

### 3.3 新增 model

`common/src/main/java/com/ojsystem/common/model/`：

| 文件 | 内容 |
| --- | --- |
| `ProblemStatus.java` | `DRAFT`、`PUBLISHED` |
| `VersionStatus.java` | `DRAFT`、`CHECKED`、`PUBLISHED` |
| `ScriptRole.java` | `GENERATOR`、`REFERENCE`、`CHECKER` |
| `ScriptInfo.java` | `record ScriptInfo(String fileName, Integer sizeBytes, String sha256)` |
| `Problem.java` | 新增 `ProblemStatus status` 组件；保留旧构造器重载（`currentVersionId == null ? DRAFT : PUBLISHED`） |
| `ProblemVersion.java` | 新增 `VersionStatus status`、`ScriptInfo generatorScript/referenceScript/checkerScript`、`boolean checkerCheckPassed`、`Instant checkerCheckedAt`、`boolean healthCheckPassed`、`Instant healthCheckedAt`、`Instant frozenAt`；保留旧构造器重载（默认 `PUBLISHED`、脚本 null） |

`ProblemVersion` 增加不可变更新方法，避免服务层拼长构造器：

```java
ProblemVersion withStatus(VersionStatus value);
ProblemVersion withDataSource(DataSourceType value);
ProblemVersion withLimits(int timeLimitMs, int memoryLimitMb, Integer caseCount, Long randomSeed);
ProblemVersion withScript(ScriptRole role, ScriptInfo info, String source);
ProblemVersion withCheck(boolean checker, Instant checkerAt, boolean health, Instant healthAt);
ProblemVersion withFrozen(String dataHash, Instant frozenAt, VersionStatus status);
```

---

## 4 服务端 API

### 4.1 路由与权限

所有 `/api/teacher/**` 要求 `Authorization: Bearer <token>` 且角色为 `TEACHER`；非教师返回 403 `AUTH_FORBIDDEN`。教师只能访问 `problem.created_by = 自己` 的题目与版本，越权返回 403。

| 方法与路径 | 用途 |
| --- | --- |
| `POST /api/teacher/problems` | 创建题目（DRAFT） |
| `GET /api/teacher/problems` | 本人题目列表 |
| `GET /api/teacher/problems/{pid}` | 题目详情（含版本列表） |
| `PUT /api/teacher/problems/{pid}` | 修改题面等基本信息 |
| `POST /api/teacher/problems/{pid}/versions` | 新建版本（选择数据来源） |
| `GET /api/teacher/problems/{pid}/versions` | 版本列表 |
| `GET /api/teacher/versions/{vid}` | 版本详情 |
| `PUT /api/teacher/versions/{vid}/limits` | 限制配置 |
| `PUT /api/teacher/versions/{vid}/scripts/{role}` | 上传脚本，`role=generator|reference|checker` |
| `POST /api/teacher/versions/{vid}/cases/import` | 导入输入输出对 |
| `GET /api/teacher/versions/{vid}/cases` | 查看用例摘要（不含内容） |
| `POST /api/teacher/versions/{vid}/generate` | 生成模式生成输入 |
| `POST /api/teacher/versions/{vid}/checker-check` | 校验器一致性检查 |
| `POST /api/teacher/versions/{vid}/health-check` | 参考解资源体检 |
| `POST /api/teacher/versions/{vid}/freeze` | 数据固化 |
| `POST /api/teacher/versions/{vid}/reopen` | 固化后重新编辑 |
| `POST /api/teacher/versions/{vid}/publish` | 责任确认与发布 |
| `GET /api/teacher/submissions` | 提交记录（FR-T-13） |
| `GET /api/teacher/submissions/{sid}` | 提交详情（含隐藏用例） |
| `GET /api/teacher/talk-queue` | 讲题队列统计（FR-T-14） |

请求体上限：普通请求 16 KB；脚本上传 1 MB；导入 64 MB。`ApiServer` 按路径选择上限。

### 4.2 关键请求/响应

**创建/修改题目** `ProblemUpsertRequest`：

```json
{
  "title": "两数之和",
  "statementMd": "# 题目\n输入两个整数，输出和。",
  "inputSpec": "两个整数 a b",
  "outputSpec": "一个整数 a+b",
  "sampleMd": "输入：1 2\n输出：3",
  "knowledgePoints": "循环,数组",
  "difficulty": "EASY"
}
```

校验：`title` 去空白后 1..100 字符；`statementMd`、`inputSpec`、`outputSpec`、`sampleMd`、`knowledgePoints` 非空。失败返回 400 `PROBLEM_FIELD_INVALID`，message 形如 `title: 不能为空`。

`ProblemView`：题目全部字段 + `status`、`currentVersionId`、`createdBy`、`createdAt`、`updatedAt`。

**新建版本** `CreateVersionRequest`：

```json
{"dataSource": "IMPORTED"}
```

响应 `VersionView`：版本字段 + `status`、`scripts`（三项元数据）、检查标记与时间、`frozenAt`、`confirmedBy/At`。默认 `timeLimitMs=1000`、`memoryLimitMb=256`、`caseCount=0`。

**限制** `LimitsRequest`：

```json
{"timeLimitMs": 1000, "memoryLimitMb": 256, "caseCount": 10, "randomSeed": 42}
```

- `timeLimitMs`：1..10000；`memoryLimitMb`：16..1024；否则 400 `LIMIT_INVALID`。
- `IMPORTED`：`caseCount`、`randomSeed` 必须为 null；`caseCount` 以导入结果为准。
- `GENERATED`：`caseCount` 1..50、`randomSeed` 非 null，否则 400 `LIMIT_INVALID`。
- 成功后清空 `checker_check_passed`、`health_check_passed`、`data_hash`、`frozen_at`，状态回 `DRAFT`。

**脚本上传** `ScriptPayload`：

```json
{"fileName": "Generator.java", "contentBase64": "cHVibGljIGNsYXNzIEdlbmVyYXRvciB7..."}
```

校验顺序：`IMPORTED` 只允许 `checker`；文件名以 `.java` 结尾且不含路径分隔符/`..`；解码后 1..262144 字节；严格 UTF-8；无 `package`；能识别唯一入口类；`javac` 编译通过。失败 400 `SCRIPT_VALIDATION_FAILED`，message 含文件名、行号与诊断首 50 行。成功保存源码与 `fileName/sizeBytes/sha256`。

**导入** `ImportCasesRequest`：

```json
{
  "files": [
    {"name": "case1.in",  "contentBase64": "MSAyCg=="},
    {"name": "case1.out", "contentBase64": "Mwo="}
  ]
}
```

响应 `ImportResultView`：`imported`、`versionId`、用例摘要（caseNo、inputBytes、expectedBytes、inputHash、expectedHash）。失败 400 `IMPORT_VALIDATION_FAILED`，message 逐行列出问题（最多 10 条）。

**生成**：`POST .../generate` 无请求体，使用版本已保存的 `caseCount`、`randomSeed` 与生成器。响应：

```json
{"caseCount": 10, "randomSeed": 42, "aggregateHash": "…",
 "cases": [{"caseNo":1,"elapsedMs":180,"inputBytes":12,"inputHash":"…"}]}
```

失败 400 `GENERATE_FAILED`，message 含失败用例编号、退出码、stderr 尾部（≤ 2048 字符）。

**检查/体检/固化**：响应统一为 `CheckResultView`：

```json
{"kind":"CHECKER","passed":false,"total":3,"failed":1,
 "checkedAt":"2026-12-04T08:00:00Z","message":null,
 "details":[{"caseNo":2,"passed":false,"elapsedMs":120,"rssPeakMb":null,
             "reason":"第 2 组数据与校验器可能不一致"}]}
```

固化响应 `FreezeResultView`：`versionId`、`caseCount`、`dataHash`、`frozenAt`。

**发布** `PublishRequest`：`{"confirmed": true}`。

- 未勾选：400 `CONFIRM_REQUIRED`。
- 状态不是 `CHECKED` 或前置检查失败：409 `PRECHECK_FAILED`，message 列出未通过项（`checker_check`、`health_check`、`case_count`、`data_hash`、`status`）。
- 成功：200 `VersionView`（`status=PUBLISHED`）。

### 4.3 错误码新增

`common/.../api/ErrorCode.java`：

| 错误码 | HTTP | 默认消息 |
| --- | --- | --- |
| `AUTH_FORBIDDEN` | 403 | 无权执行该操作 |
| `PROBLEM_FIELD_INVALID` | 400 | 题目字段不合法 |
| `TEACHER_PROBLEM_NOT_FOUND` | 404 | 题目不存在 |
| `TEACHER_VERSION_NOT_FOUND` | 404 | 题目版本不存在 |
| `DATA_SOURCE_IMMUTABLE` | 409 | 数据来源不可切换，请新建版本 |
| `PROBLEM_PUBLISHED_READONLY` | 409 | 已发布版本只读，请新建版本 |
| `VERSION_STATE_INVALID` | 409 | 当前版本状态不允许该操作 |
| `VERSION_DRAFT_EXISTS` | 409 | 已有未发布版本，请先完成或发布 |
| `IMPORT_VALIDATION_FAILED` | 400 | 导入文件校验失败 |
| `SCRIPT_VALIDATION_FAILED` | 400 | 脚本校验失败 |
| `GENERATE_FAILED` | 400 | 数据生成失败 |
| `LIMIT_INVALID` | 400 | 限制配置不合法 |
| `PRECHECK_FAILED` | 409 | 发布前置检查未通过 |
| `CONFIRM_REQUIRED` | 400 | 必须确认数据与参考解正确 |

`ApiPaths` 新增：

```java
TEACHER_PROBLEMS = "/api/teacher/problems";
TEACHER_PROBLEMS_PREFIX = "/api/teacher/problems/";
TEACHER_VERSIONS_PREFIX = "/api/teacher/versions/";
TEACHER_SUBMISSIONS = "/api/teacher/submissions";
TEACHER_SUBMISSIONS_PREFIX = "/api/teacher/submissions/";
TEACHER_TALK_QUEUE = "/api/teacher/talk-queue";
```

---

## 5 业务规则

### 5.1 导入校验（FR-T-03，UT）

`TestCaseImportValidator.validate(List<CaseFilePayload>)`：

1. 文件名为 `case([1-9][0-9]*)\.(in|out)`；否则 `NAME_INVALID`，消息给出 `case1.in / case1.out` 示例。
2. 名称含 `/`、`\`、`..`、空白或非 ASCII 字母数字下划线点 → `NAME_INVALID`（路径穿越防护）。
3. 同名重复 → `NAME_INVALID`。
4. Base64 解码失败 → `ENCODING_INVALID`。
5. 0 字节 → `EMPTY_FILE`；> 10 MB → `TOO_LARGE`。
6. 严格 UTF-8 解码失败 → `ENCODING_INVALID`。
7. 统计 `.in` 与 `.out` 的序号集合：
   - `.in` 无 `.out` → 消息 `缺失：case<n>.out`；
   - `.out` 无 `.in` → 消息 `多余：case<n>.out`。
8. 序号数量 > 50 → `TOO_MANY_CASES`；0 组 → `NO_CASES`。
9. 全部通过后按序号升序生成 `TestCase`；`source=IMPORTED`，`inputHash/expectedHash` 为 UTF-8 字节的 SHA-256。

原子性：全部校验通过后才调用 `ProblemDao.replaceTestCases`；任何一条错误都不写库（FR-T-03.2）。

### 5.2 脚本校验（FR-T-05）

- 文件大小按解码后字节数计，≤ 256 KB。
- 入口识别 `JavaSource.mainClass(fileName, source)`：
  1. 优先选择类名等于文件名（去 `.java`）且声明了 `main` 的类；
  2. 否则若只有一个类声明了 `main`，选它；
  3. 否则抛 `SCRIPT_VALIDATION_FAILED`（“无法识别唯一入口类”）。
- `main` 识别正则：`public\s+static\s+void\s+main\s*\(\s*String\s*(\[\s*\]|\.\.\.)\s*\w+\s*\)`。
- `package` 识别沿用 `(?m)^\s*package\s+[\w.]+\s*;`。
- 编译：`Sandbox.compileProgram(workRoot, role, fileName, source, taskId)`，三角色目录互不覆盖（FR-T-05.6）。
- 保存 SHA-256（源码 UTF-8 字节）。
- 重新上传 `generator` 或 `reference`（`GENERATED`）会清空该版本全部用例，但**保留 `caseCount`**（不置 0），强制重新生成；重新上传 `checker` 只清空检查标记。

### 5.3 限制（FR-T-06）

| 模式 | 必填 | 禁止 |
| --- | --- | --- |
| `IMPORTED` | `timeLimitMs`、`memoryLimitMb` | `caseCount`、`randomSeed` |
| `GENERATED` | `timeLimitMs`、`memoryLimitMb`、`caseCount`、`randomSeed` | 无 |

发布后修改任一限制：接口返回 409 `PROBLEM_PUBLISHED_READONLY`（FR-T-06.5）。

### 5.4 生成（FR-T-07）

- 前置：`GENERATED`、`DRAFT`、生成器已上传、`caseCount 1..50`、`randomSeed` 非空。
- 编译生成器一次；每个用例运行 `java <mainClass> <seed> <caseNo>`，无标准输入。
- 单用例超时 10 000 ms、内存 256 MB、输出上限 10 MB + 1 字节。
- 成功：输出按 UTF-8 校验；`> 10 MB` 或 `stdoutTruncated` → 批失败 `TOO_LARGE`。
- 失败：终止整批，不写入任何用例；返回失败用例编号、退出码、stderr 尾部。
- 可复现：同一源码、同一种子重复生成，逐字节相同（同 `inputHash` 与 `aggregateHash`）。
- 成功写入：`test_case.expected_output` 置空字符串、`expected_hash` 置 null，`source=GENERATED`；`case_count` 与用例数一致。

### 5.5 校验器一致性检查（FR-T-04）

- 前置：`DRAFT`、校验器已上传、用例数 > 0。
- 先编译校验器；编译失败 → `passed=false`、`message=诊断首 50 行`、不执行任何用例。
- 逐用例调用 `Sandbox.runChecker(workRoot, caseNo, input, expected, expected, taskId)`：
  - 退出码 0 → 该组通过；
  - 退出码 1 → 该组失败，`reason=第 n 组数据与校验器可能不一致`；
  - 超时 → 失败，`reason=TIME_LIMIT_EXCEEDED`；
  - 其他退出码/沙箱错误 → 失败，`reason=CHECKER_FAILURE`。
- 结果写 `checker_checked_at`、`checker_check_passed`（全部通过才为 true）。
- 不判断校验器逻辑本身的正确性（FR-T-04.6，非目标 N14）。

### 5.6 资源体检（FR-T-08）

- 仅 `GENERATED`；`IMPORTED` 调用返回 409 `VERSION_STATE_INVALID`，消息“导入模式不执行资源体检”。
- 前置：`DRAFT`、参考解与校验器已上传、用例数 > 0。
- 编译参考解一次；逐用例运行，标准输入为该用例输入；时间/内存取版本值；输出上限 10 MB + 1 字节。
- 判定：`OK` 且未截断且 ≤ 10 MB → 通过；`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED`、非 0 退出、输出超限 → 失败。
- 全部通过时：把参考解输出写入 `test_case.expected_output` 与 `expected_hash`，写 `health_checked_at`、`health_check_passed=true`；任一失败不写入任何期望输出，`health_check_passed=false`。
- 报告含用例编号、实测耗时、RSS/堆峰值（有则给）、限制值（FR-T-08.2/08.3）。

### 5.7 固化（FR-T-09）

- 前置：首次固化要求 `DRAFT`；`CHECKED` 状态允许重复调用（幂等复核）。`DRAFT` 下要求 `caseCount > 0`、用例数与 `case_count` 一致、`checker_check_passed=true`；`GENERATED` 还要求 `health_check_passed=true`。
- 重新计算每个用例的 `inputHash/expectedHash` 并更新行；计算整体 `dataHash`：
  `SHA-256( concat( caseNo + "\n" + inputHash + "\n" + expectedHash + "\n" ) )`，按 `caseNo` 升序。
- 更新版本：`data_hash`、`frozen_at`、`status=CHECKED`。
- 幂等：在 `CHECKED` 状态重复调用 `freeze`，若重算哈希与已保存 `data_hash` 相同则直接返回原结果（沿用原 `frozen_at`），不新增或改写用例行；哈希不一致返回 409 `VERSION_STATE_INVALID`，需先 `reopen` 再处理。
- 固化后不允许改脚本、数据、限制；只能发布或 `reopen`。

### 5.8 发布（FR-T-10）

- 前置：`confirmed=true`、`status=CHECKED`、`checker_check_passed=true`、`GENERATED` 还需 `health_check_passed=true`、用例数一致、重算 `dataHash` 与存储值一致。
- 事务写：
  - `problem_version.status='PUBLISHED'`、`confirmed_by=教师`、`confirmed_at=now`；
  - `problem.status='PUBLISHED'`、`current_version_id=vid`、`updated_at=now`；
  - `approval(action='PROBLEM_PUBLISH', object_type='PROBLEM', object_id=pid, object_version=versionNo, operator_id=教师, conclusion='APPROVED', operated_at=now)`。
- 发布后学生通过现有 `POST /api/submissions` 立即可以提交（`current_version_id` 非空即视为可用）。

### 5.9 版本管理（FR-T-11，纳入本轮）

- 新建版本仅当题目存在 `PUBLISHED` 版本且当前没有 `DRAFT/CHECKED` 版本；否则 409 `VERSION_DRAFT_EXISTS`。
- 新版本 `version_no = 该题最大版本号 + 1`，`DRAFT`，重新选择 `dataSource`，默认限制 1000 ms / 256 MB。
- 旧版本保持 `PUBLISHED` 且只读，历史提交仍按旧版本数据解释。
- 题目基本信息（标题、题面等）修改不产生新版本，直接更新 `problem`；版本内数据仍不可变。

### 5.10 数据哈希校验（FR-T-09.4）

`JudgeEngine` 在加载用例后、编译前：

```text
if (version.dataHash() != null && version.dataHash() matches [0-9a-f]{64}) {
    actual = DataHashes.aggregate(cases);
    if (!actual.equals(version.dataHash())) {
        SYSTEM_ERROR / DATA_HASH_MISMATCH; return;
    }
}
```

- 仅对 64 位十六进制哈希启用校验，避免 S4 测试夹具的占位哈希误判。
- 篡改任一 `expected_output` 后判题返回 `SYSTEM_ERROR`，`error_code=DATA_HASH_MISMATCH`。

---

## 6 沙箱扩展

### 6.1 接口

`judge/sandbox/Sandbox.java` 新增：

```java
SandboxResult compileProgram(Path workRoot, String role, String fileName, String source,
                             long taskId);

SandboxResult runProgram(Path workRoot, String role, String mainClass, List<String> args,
                         String stdin, int timeLimitMs, int memoryLimitMb,
                         int outputLimitBytes, long taskId);
```

- `role` 取 `generator`、`reference`、`checker`；目录布局：
  - `workRoot/<role>-src/<fileName>`
  - `workRoot/<role>-classes`
  - `workRoot/<role>-case-<seq>/input.txt`（`stdin != null` 时）
  - `workRoot/<role>-case-<seq>/logs/gc.log`（容器后端）
- 运行限制与学生代码一致：容器 `--network none`、只读根文件系统、只读 `/work`、pids/内存/CPU 限额；进程后端沿用独立 JRE、防火墙与 RSS 采样。
- 输出上限由 `outputLimitBytes` 指定；生成器与参考解传 10 MB + 1，校验器沿用现有方法（1 MB）。

### 6.2 实现

`ProcessSandbox`：

- 编译：`javac -proc:none -encoding UTF-8 --release 17 -d <role>-classes <role>-src/<fileName>`。
- 运行：`<sandboxJre>/bin/java.exe -Xmx… -cp <role>-classes <mainClass> <args...>`；`stdin` 写临时文件并重定向；临时目录使用 `AtomicLong` 序号。

`ContainerSandbox`：

- 编译：`javac -proc:none -encoding UTF-8 -J-Duser.language=en -J-Duser.country=US -d /work/<role>-classes /work/<role>-src/<fileName>`。
- 运行：`java -Xms8m -Xmx… -cp /work/<role>-classes <mainClass> <args...>`；`stdin` 文件挂载在 `/work/<role>-case-<seq>/input.txt`。
- 结束清理同现有逻辑：`docker kill` + `docker rm -f`。

`SandboxReadiness` 不变。

---

## 7 教师提交与讲题队列

### 7.1 提交记录（FR-T-13）

`GET /api/teacher/submissions?problemId=&studentAccount=&status=&page=1`：

- 仅返回 `problem.created_by = 当前教师` 的提交；`problemId` 非本人题目 → 403 `AUTH_FORBIDDEN`。
- `status` 必须是合法 `JudgeStatus`，否则 400 `PROTOCOL_INVALID_REQUEST`。
- 固定分页 20 条；`page` 从 1 开始。
- 视图字段：提交编号、学生学号/姓名、题目、状态、提交时间、耗时、堆/RSS 峰值、通过数/总数。
- 详情 `GET /api/teacher/submissions/{sid}`：额外返回代码、最新判题记录的逐用例结果，以及**隐藏用例的输入与期望输出**（FR-T-13.4）；非本人题目 403。
- 学生访问任何教师接口：403 `AUTH_FORBIDDEN`（FR-T-13.5）。

SQL 使用 `JOIN problem p ON p.id = s.problem_id AND p.created_by = ?`、`JOIN app_user u ON u.id = s.student_id`，最新判题记录取 `MAX(judge_record.id)`。

### 7.2 讲题队列（FR-T-14，不含 14.5）

`GET /api/teacher/talk-queue`：

```sql
SELECT p.id, p.title, p.current_version_id,
       COUNT(DISTINCT s.student_id) AS submitted_students,
       COUNT(DISTINCT CASE WHEN s.status IN
             ('WRONG_ANSWER','TIME_LIMIT_EXCEEDED','MEMORY_LIMIT_EXCEEDED')
             THEN s.student_id END) AS failed_students
FROM problem p
JOIN submission s ON s.problem_id = p.id
WHERE p.created_by = ? AND p.current_version_id IS NOT NULL
GROUP BY p.id, p.title, p.current_version_id
```

- `failureRate = failedStudents / submittedStudents`；`suggested = failureRate >= 0.30`。
- 只按学生统计，不看最终是否通过；只有编译错误/运行异常的题目失败学生数为 0（FR-T-14.4）。
- 返回全部本人已发布题目，按 `failureRate` 降序、`problemId` 升序；`suggested` 作为展示标记（FR-T-14.2 的“观察区”由客户端按该标记分区）。
- 教师 B 查询：数据范围天然只有本人题目；若显式传他人 `problemId`（后续扩展）应 403。
- FR-T-14.5（AI 错误类型总结）不在 S5；接口不提供该按钮，S7 实现后追加 `POST /api/teacher/talk-queue/{pid}/ai-summary`。

---

## 8 文件级变更清单

### 8.1 common

| 文件 | 变更 |
| --- | --- |
| `common/.../api/ErrorCode.java` | 新增 §4.3 的 14 个错误码 |
| `common/.../api/ApiPaths.java` | 新增 6 个教师路径常量 |
| `common/.../api/ProblemUpsertRequest.java` | 新文件 |
| `common/.../api/ProblemView.java` | 新文件 |
| `common/.../api/CreateVersionRequest.java` | 新文件 |
| `common/.../api/LimitsRequest.java` | 新文件 |
| `common/.../api/ScriptPayload.java` | 新文件 |
| `common/.../api/ScriptView.java` | 新文件 |
| `common/.../api/VersionView.java` | 新文件 |
| `common/.../api/CaseFilePayload.java` | 新文件 |
| `common/.../api/ImportCasesRequest.java` | 新文件 |
| `common/.../api/ImportedCaseView.java` | 新文件 |
| `common/.../api/ImportResultView.java` | 新文件 |
| `common/.../api/CaseCheckView.java` | 新文件 |
| `common/.../api/CheckResultView.java` | 新文件 |
| `common/.../api/GenerateCaseView.java` | 新文件 |
| `common/.../api/GenerateResultView.java` | 新文件 |
| `common/.../api/FreezeResultView.java` | 新文件 |
| `common/.../api/PublishRequest.java` | 新文件 |
| `common/.../api/TeacherSubmissionView.java` | 新文件 |
| `common/.../api/TeacherSubmissionPage.java` | 新文件 |
| `common/.../api/TeacherSubmissionDetail.java` | 新文件（含 `HiddenCaseView`） |
| `common/.../api/TalkQueueItem.java` | 新文件 |
| `common/.../api/TalkQueueResponse.java` | 新文件 |
| `common/.../model/{ProblemStatus,VersionStatus,ScriptRole,ScriptInfo}.java` | 新文件 |
| `common/.../model/{Problem,ProblemVersion}.java` | 扩展组件 + 旧构造器重载 |
| `common/.../crypto/DataHashes.java` | 新文件：`sha256Hex(String/byte[])`、`aggregate(List<TestCase>)` |

### 8.2 server - 数据访问

| 文件 | 变更 |
| --- | --- |
| `server/.../dao/ProblemDao.java` | 映射新列；新增 `insertDraftVersion`、`update(Problem)`、`updateVersion(ProblemVersion)`（仅 `DRAFT`）、`replaceTestCases(versionId, cases, caseCount)`（事务）、`publishDraftVersion(...)`（事务）、`findVersionOwnedBy(versionId, teacherId)` |
| `server/.../dao/SubmissionDao.java` | 新增 `listForTeacher(...)`、`countForTeacher(...)`、`findForTeacher(...)`、`aggregateTalkQueue(teacherId)` |
| `server/.../db/TestDatabase.java` | `applySchema()` 追加 `db/03_s5_teacher.sql` |

### 8.3 server - teacher 包（新）

| 文件 | 职责 |
| --- | --- |
| `teacher/TeacherApi.java` | 教师鉴权、路由、请求体上限、参数解析 |
| `teacher/TeacherProblemService.java` | 题目/版本/限制/导入/发布/状态机与归属校验 |
| `teacher/ScriptService.java` | 脚本校验、编译、保存元数据 |
| `teacher/DataPipelineService.java` | 生成、一致性检查、体检、固化、重新编辑 |
| `teacher/TeacherSubmissionService.java` | FR-T-13 查询与详情 |
| `teacher/TalkQueueService.java` | FR-T-14 统计 |
| `teacher/TestCaseImportValidator.java` | 导入校验（UT 可测，不依赖数据库） |
| `teacher/ImportValidationException.java` | 携带 `List<Issue(fileName, code, message)>` |
| `teacher/JavaSource.java` | `hasPackage`、`mainClass`、`hasMain` |
| `teacher/TalkQueueAggregate.java` | DAO 聚合行 |

### 8.4 server - 装配与沙箱

| 文件 | 变更 |
| --- | --- |
| `server/.../ServerContext.java` | 装配 `Sandbox`（`SandboxFactory.create(judgeConfig)`）与 5 个教师服务；新增 getter |
| `server/.../ApiServer.java` | 识别 `/api/teacher/` 前缀，交给 `TeacherApi`；按路径设置请求体上限 |
| `server/.../judge/sandbox/Sandbox.java` | 新增 §6.1 两个方法 |
| `server/.../judge/sandbox/ProcessSandbox.java` | 实现两个方法；内部 `runProgram` 增加 `outputLimitBytes` 参数 |
| `server/.../judge/sandbox/ContainerSandbox.java` | 实现两个方法；复用容器命令与清理逻辑 |
| `server/.../judge/JudgeEngine.java` | 加载用例后校验 `dataHash`（§5.10） |

### 8.5 文档与脚本

| 文件 | 变更 |
| --- | --- |
| `server/src/main/resources/db/01_schema.sql` | 新增列与新表定义 |
| `server/src/main/resources/db/03_s5_teacher.sql` | 新文件：幂等迁移 |
| `docs/protocol.md` | 新增教师 API、状态机、错误码 |
| `docs/decisions.md` | D-008 S5 实现方案；D-009 教师数据边界与 FR-T-14.5 延期 |
| `README.md` | S5 状态、验证命令 |
| `skills/problem-package.md` | 同步 R-01/02/03 与接口口径 |
| `specs/README.md` | R-01..R-03 移入已确认；补充 S5 索引（如需要） |

---

## 9 测试计划

### 9.1 单元测试（无数据库、无沙箱）

| 文件 | 覆盖 |
| --- | --- |
| `server/src/test/java/.../teacher/TestCaseImportValidatorTest.java` | FR-T-03.1..03.7 全部错误码与配对消息、路径穿越、50/51 边界 |
| `server/src/test/java/.../teacher/JavaSourceTest.java` | 入口类识别、无 `main`、多入口、`package` |
| `common/src/test/java/.../crypto/DataHashesTest.java` | 单用例哈希、聚合哈希稳定性与顺序无关性校验 |

### 9.2 集成测试（真实 MySQL；脚本/沙箱用例按就绪状态 `Assumptions` 跳过）

| 文件 | 覆盖 |
| --- | --- |
| `it/FR_T_01_ProblemCreateIT.java` | 创建/字段错误/草稿不可提交/跨教师 403 |
| `it/FR_T_02_DataSourceIT.java` | 两种来源、切换 409、发布后 409、模式字段互斥 |
| `it/FR_T_03_ImportIT.java` | 合法导入、缺失/多余、空文件、非 UTF-8、超 10 MB、非法命名、路径穿越、51 组、原子失败 |
| `it/FR_T_04_CheckerConsistencyIT.java` | 全通过、第 2 组失败、编译失败、超时、未检查不可发布 |
| `it/FR_T_05_ScriptUploadIT.java` | 三脚本上传、缺项、非 `.java`、0 字节、`package`、编译错误、256 KB、同名类分目录 |
| `it/FR_T_06_LimitsIT.java` | 合法/越界、IMPORT 禁止字段、发布后修改 409 |
| `it/FR_T_07_GenerationIT.java` | 10 组生成、同种子可复现、换种子不同、异常/超时、单文件 10 MB 上限 |
| `it/FR_T_08_HealthCheckIT.java` | 全部通过、TLE、MLE、RE、IMPORT 不体检、沙箱限制生效 |
| `it/FR_T_09_FreezeIT.java` | 期望输出固化、哈希、幂等、篡改后判题 SYSTEM_ERROR、判题不调用生成器/参考解 |
| `it/FR_T_10_PublishIT.java` | 未确认 400、前置失败 409、发布成功、审批记录、发布后只读、学生可提交 |
| `it/FR_T_13_TeacherSubmissionsIT.java` | 筛选、分页 20、跨教师 403、学生 403、隐藏用例可见 |
| `it/FR_T_14_TalkQueueIT.java` | 30%/25% 边界、先 WA 后通过仍计入、仅编译错误不计入、重复统计一致、越权 |
| `teacher/TeacherTestSupport.java` | 启动 `ApiServer(0, AuthTestSupport.context(...))`、建教师/学生、登录、JSON 调用 |

### 9.3 验证命令

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
cd d:\TraeProjects\JavaProject\OJSystem
mvn -q test
# 或最小闭环
mvn -pl server -am "-Dtest=FR_T_*IT" "-Dsurefire.failIfNoSpecifiedTests=false" test
```

要求：`mvn -q test` 全绿；沙箱未就绪时脚本/沙箱用例跳过并在交付报告注明；已就绪时按实际执行记录。

---

## 10 风险与已知局限

1. **表结构变更**：新增列与 `checker_source` 可空需要 DDL 审批；已有测试库通过 `03_s5_teacher.sql` 升级，生产库仍按高风险闸门手工执行。
2. **请求体内存**：导入采用 Base64 JSON，50 × 10 MB 理论上可达数百 MB；本轮以单次 64 MB 上限保护服务端内存，超过返回 `TOO_LARGE`。
3. **教师代码执行成本**：生成器/参考解逐用例启容器，50 组会较慢；本轮验收用小规模（1..10 组），大批量留给 S9 性能测试。
4. **班级授权缺口**：无教师-班级绑定表，本轮以“本人题目”为数据边界；如需严格按班级授权，需新增表与管理员命令（S5-D4）。
5. **FR-T-14.5 延期**：AI 错误类型总结依赖 S7 模型与缓存，S5 只交付统计与展示标记。
6. **题目基本信息可变**：发布后仍允许改标题/题面（不影响判题数据）；若要求题面也版本化，需要把题面移入 `problem_version` 或新增快照表，属范围变更。
7. **数据哈希校验范围**：仅对 64 位十六进制 `data_hash` 生效；S4 测试夹具的占位值不受影响。

---

## 11 审批清单

请项目负责人确认：

- [ ] 批准 §3 的表结构变更与 `03_s5_teacher.sql` 迁移（新增 `problem.status`、`problem_version.status/脚本元数据/检查字段`，`checker_source` 可空）。
- [ ] 批准 §5.1/§4.2 的导入格式（JSON + Base64）与单次 64 MB 总量上限。
- [ ] 批准 §3.2 版本状态机 `DRAFT → CHECKED → PUBLISHED` 与 `reopen`，发布后只读。
- [ ] 批准 §7 的教师数据边界：以“本人题目”为限，本轮不新增教师-班级授权表。
- [ ] 批准 FR-T-14.5（AI 错误类型总结）延期到 S7，S5 只交付统计、建议标记与越权校验。
- [ ] 批准 §6 的 `Sandbox` 接口扩展（角色目录编译 + 带参数运行），教师代码与学生代码共用沙箱限制。
- [ ] 确认 Phase B（JavaFX 五步向导）在 Phase A 全部测试通过后开始，其文件级细节在 Phase A 验收后补充。
