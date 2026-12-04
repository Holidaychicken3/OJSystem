# OJSystem

基于 Java 的 AI 增强编程练习系统。当前完成 **S5 题目管理与出题向导（服务端）**：在 S4 判题引擎之上，新增教师端题目/版本管理、用例导入与生成、脚本上传与编译、一致性检查与资源体检、数据固化与发布、教师提交记录与讲题队列。判题仍为 S4 能力：提交队列、独立判题进程与沙箱（六类判题结果、禁网、超时、RSS 超限、输出与子进程限制）。教师端 JavaFX 界面已接入：五步出题向导、提交记录与讲题队列（仅 `TEACHER` 可见）。

## 环境要求

| 项目 | 要求 | 本机实测 |
| --- | --- | --- |
| JDK | 17 及以上 | 21.0.3（编译目标 17） |
| Maven | 3.8 及以上 | 3.9.15 |
| MySQL | 8.0 | 8.0.45 |

> PowerShell 5 控制台若出现中文乱码，先执行 `chcp 65001` 切到 UTF-8。

## 目录结构

```
OJSystem
├── pom.xml                 父工程，统一版本与插件
├── common                  公共模块：跨端共用的常量、实体与枚举
├── server                  服务端：HTTP 路由、登录/会话、SSE、判题沙箱、教师端接口、DAO 与 db 建表脚本
├── client                  客户端：JavaFX 登录页、主界面、SSE 连接管理、教师端五步向导与查询界面
├── specs                   M 级需求的判定条件、验证方式与非目标清单（S1）
├── skills                  判题沙箱等五个技能文件（S1）
└── docs                    决策记录与通信协议（protocol.md）
```

groupId 为 `com.ojsystem`，Java 包名前缀统一为 `com.ojsystem`，顶层 artifactId 为 `OJSystem`。

## 常用命令

在项目根目录 `OJSystem` 下执行。

| 目的 | 命令 |
| --- | --- |
| 构建并跑全部测试 | `mvn clean install` |
| 只跑测试 | `mvn test` |
| 启动服务端（默认 8080，需先 `mvn install`） | `mvn -pl server exec:java` |
| 指定端口启动服务端 | `mvn -pl server exec:java "-Dserver.port=9090"` |
| 验证健康检查 | `curl http://localhost:8080/api/health` |
| 启动客户端（需先 `mvn install`） | `mvn -pl client javafx:run` |
| 指定服务地址启动客户端 | `mvn -pl client javafx:run "-Dojsystem.server.url=http://localhost:9090"` |
| 停止服务端 | 在该终端按 `Ctrl+C` |

健康检查期望输出：

```
HTTP/1.1 200 OK
Content-Type: application/json; charset=utf-8

{"status":"UP","app":"OJSystem","version":"0.1.0"}
```

客户端启动后显示「OJSystem」登录页；服务端不可用时提示“无法连接服务端”并提供重新连接按钮。登录、注销与 SSE 协议见 [protocol.md](docs/protocol.md)。

## 依赖清单

| 依赖 | 版本 | 用途 | 许可证 |
| --- | --- | --- | --- |
| JUnit Jupiter | 5.10.2 | 单元测试 | EPL 2.0 |
| SLF4J API | 2.0.13 | 日志门面 | MIT |
| Logback Classic | 1.4.14 | 日志实现 | EPL 1.0 / LGPL 2.1 |
| OpenJFX（controls / graphics / base） | 21 | 客户端桌面界面 | GPL v2 + Classpath Exception |
| MySQL Connector/J | 8.4.0 | 服务端 JDBC 驱动（S2 引入，经负责人批准） | GPL v2 + FOSS 例外 |
| Jackson Databind | 2.17.2 | 客户端与服务端 JSON 协议（S3 引入，经负责人批准） | Apache-2.0 |

服务端 HTTP 容器使用 JDK 自带 `com.sun.net.httpserver.HttpServer`，暂不引入 Web 框架；SSE 使用分块响应。数据库选型为 MySQL 8.0（InnoDB、utf8mb4），表结构由 SQL 脚本管理，不使用 ORM 自动建表，详见 [decisions.md](docs/decisions.md)。

## 数据库初始化（S2）

凭据只通过环境变量读取，不写入仓库：`MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_USER`、`MYSQL_PASSWORD`。

```powershell
# 1) 设置密码（写入用户级环境变量，新开终端生效）
setx MYSQL_PASSWORD "你的密码"

# 2) 生产库：管理员执行建库与双账号脚本（先替换 CHANGE_ME_*）
mysql -u root -p < server/src/main/resources/db/00_create_database.sql
mysql -u ojsystem_ddl -p ojsystem < server/src/main/resources/db/01_schema.sql

# 3) 可选演示数据（账号默认 disabled，密码策略见 R-05）
mysql -u ojsystem_ddl -p ojsystem < server/src/main/resources/db/02_init_data.sql

# 4) 回滚（仅删表，不删库）
mysql -u ojsystem_ddl -p ojsystem < server/src/main/resources/db/99_rollback.sql
```

`mvn test` 会自动创建 `ojsystem_test` 库并执行建表脚本，不需要手工准备测试库；测试结束保留该库，重复运行会清空业务表。MySQL 客户端不在 PATH 时，使用完整路径，例如 `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe`。

## 服务端配置（S3）

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USER` / `MYSQL_PASSWORD` | localhost / 3306 / root / 必填 | 数据库连接 |
| `OJS_DB_NAME` | `ojsystem` | 业务库名 |
| `OJS_SESSION_TTL_MINUTES` | `480` | 内存会话有效期 |
| `OJS_SSE_HEARTBEAT_SECONDS` | `10` | SSE 心跳间隔，需 ≤ 15 |
| `OJS_SERVER_URL` | `http://localhost:8080` | 客户端服务地址（也可用 `-Dojsystem.server.url`） |

> 演示账号在 `02_init_data.sql` 中仍为 disabled，R-05（初始密码策略）未定；手工走查登录前需先确定建号方式。自动化测试使用测试库自建账号。

## 判题沙箱（S4）

判题默认并发 2、单用例 1000 ms、内存 256 MB、输出 1 MB，使用 Docker 容器隔离（D-007）：
编译与运行都在 `eclipse-temurin:17-jdk` 容器内完成，`--network none` 禁网、只读根文件系统、
`--memory` / `--pids-limit` / `--cpus` 限额。前置是 Docker Desktop（WSL2 后端）已启动且镜像存在：

```powershell
docker pull eclipse-temurin:17-jdk
docker run --rm hello-world
```

未就绪时判题返回 `SANDBOX_NOT_READY`，不运行学生代码。容器参数、判定口径与回退方式见
[docs/decisions.md](docs/decisions.md) D-007。

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `OJS_JUDGE_BACKEND` | `container` | `container`（默认）或 `process`（回退到 D-006 进程沙箱） |
| `OJS_JUDGE_CONTAINER_IMAGE` | `eclipse-temurin:17-jdk` | 判题镜像 |
| `OJS_JUDGE_DOCKER_COMMAND` | `docker` | Docker CLI 命令 |
| `OJS_JUDGE_CONTAINER_PIDS_LIMIT` | `64` | 容器 pids 上限（线程与进程共同计数） |
| `OJS_JUDGE_CONTAINER_OVERHEAD_MB` | `128` | 容器内存 = 题目内存上限 + 该开销 |
| `OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS` | `2000` | 宿主计时对容器启动的额外容忍 |
| `OJS_JUDGE_CONCURRENCY` | `2` | 同时判题数 |
| `OJS_JUDGE_TIME_LIMIT_MS` | `1000` | 版本未给限制时的兜底超时 |
| `OJS_JUDGE_MEMORY_LIMIT_MB` | `256` | 版本未给限制时的兜底内存上限 |
| `OJS_JUDGE_OUTPUT_LIMIT_BYTES` | `1048576` | stdout 上限 |
| `OJS_JUDGE_WORKER_ENABLED` | `true` | `ServerApp` 是否拉起判题进程 |
| `OJS_JUDGE_MAX_RETRIES` | `3` | 单提交最大判题记录数 |
| `OJS_JUDGE_SANDBOX_JRE` | `%USERPROFILE%\.ojsystem\sandbox-jre` | 仅进程后端：独立 JRE |
| `OJS_JUDGE_FIREWALL_RULE` | `OJS-SANDBOX-OUTBOUND` | 仅进程后端：防火墙规则名 |
| `OJS_JUDGE_REQUIRE_NETWORK_BLOCK` | `true` | 仅进程后端：缺失规则时拒绝执行 |

提交与查询接口、校验器约定、整体状态优先级见 [docs/protocol.md](docs/protocol.md) §7。

## 教师端（S5）

教师接口前缀为 `/api/teacher/**`，仅 `TEACHER` 角色可访问，且只能操作本人创建的题目；学生访问返回 403 `AUTH_FORBIDDEN`，跨教师访问同样 403，未知题目/版本 404。

版本状态机为 `DRAFT → CHECKED → PUBLISHED`，并提供 `CHECKED → DRAFT`（重新编辑）：

- `DRAFT`：可改限制、上传脚本、导入/生成数据、执行一致性检查与资源体检、固化；
- `CHECKED`：可幂等固化复核、重新编辑或发布；
- `PUBLISHED`：只读，任何修改需新建版本。

出题规则（详见 [docs/protocol.md](docs/protocol.md) §8 与 [docs/decisions.md](docs/decisions.md) D-008/D-009）：

- R-01 导入：JSON + Base64，文件名严格 `case<n>.in` / `case<n>.out`（`n` 从 1 开始、不补零），单文件 ≤ 10 MB、用例数 1..50、严格 UTF-8，失败整批不落库；请求体上限 64 MB。
- R-02 脚本：仅 `.java`、≤ 256 KB、UTF-8、禁止 `package`；可编译且含 `main`，不强制 `public class Main`；三角色分目录独立编译，失败不保存；请求体上限 1 MB。
- R-03 生成：`java <mainClass> <seed> <caseNo>`，同种子可复现；单用例 10 s / 256 MB / 输出 10 MB + 1；失败批次不写用例。

Phase B 的 JavaFX 教师界面（五步向导、提交记录、讲题队列）已实现并通过编译验证；人工界面走查（MN）待实机执行。

## 学生端（S6）

学生接口前缀为 `/api/student/**`，仅 `STUDENT` 角色可访问；提交历史复用 `GET /api/submissions?problemId=&page=`（每页 20）。

- 题目列表：按知识点、难度、本人状态筛选；通过率 = 通过学生数 / 提交学生数，分母为 0 时返回 `null`（界面显示 `—`）。
- 题目详情：题面 Markdown、输入/输出说明、样例、限制与数据来源；用例只返回 `{caseNo, visible}`，不泄露隐藏输入与期望输出。
- 判题状态：出站事件表 `submission_status_event` + API 进程 300 ms 轮询，推送 SSE `SUBMISSION_STATUS`；客户端在重连或 `RESYNC_REQUIRED` 后重新查询状态。
- 客户端：RichTextFX 编辑器、Markdown/WebView 题面、30 秒草稿自动保存、结果面板与提交历史；AI 分析入口默认收起，S6 点击只提示“S7 提供”，不发请求。

详见 [docs/protocol.md](docs/protocol.md) §9 与 [docs/decisions.md](docs/decisions.md) D-010/D-011。

## AI 分析（S7）

学生可在失败提交的结果面板点击“查看 AI 分析”，教师可在讲题队列选中题目后生成“讲题分析”。分析在独立线程池异步执行，不阻塞判题与普通接口。

### 配置项

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `OJS_AI_ENABLED` | `true` | `false` 时任务直接 `FAILED`（`AI_DISABLED`） |
| `OJS_AI_BASE_URL` | `https://api.deepseek.com` | OpenAI 兼容端点 |
| `OJS_AI_API_KEY` | 空 | 为空时回退 `DEEPSEEK_API_MYKEY`；均为空则不发送鉴权头 |
| `OJS_AI_MODEL` | `deepseek-flash` | 模型名 |
| `OJS_AI_TIMEOUT_SECONDS` | `60` | 单次调用超时 |
| `OJS_AI_MAX_RETRIES` | `1` | 5xx/连接拒绝自动重试次数 |
| `OJS_AI_CONCURRENCY` | `2` | 分析并发数 |
| `OJS_AI_MAX_INPUT_CHARS` | `60000` | 提示词中代码字符上限（超出首尾保留） |
| `OJS_AI_TEACHING_MAX_ITEMS` | `50` | 教师单次批量上限 |

PowerShell 示例：

```powershell
$env:OJS_AI_BASE_URL="https://api.deepseek.com"
$env:OJS_AI_MODEL="deepseek-flash"
$env:OJS_AI_API_KEY=$env:DEEPSEEK_API_MYKEY
```

未配置时任务仍会创建，worker 将状态置为 `FAILED`，客户端提示“AI 分析暂不可用，可稍后重试”。

### 验证

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
mvn -q test
```

关键测试：`AnalysisResultParserTest`、`PromptBuilderTest`、`LeakGuardTest`、`OpenAiCompatibleClientTest`、`AnalysisDaoTest`、`FR_A_01_OnDemandIT`、`FR_A_03_CacheIT`、`FR_A_06_TimeoutIT`、`FR_L_06_TeacherSummaryIT`。

## 阶段完成标准对照

| 阶段 | 判定条件 | 验证方式 |
| --- | --- | --- |
| S0 | 一条命令完成构建 | `mvn clean install` 输出 BUILD SUCCESS |
| S0 | 服务端启动后健康检查返回正常 | `curl http://localhost:8080/api/health` 返回 200 且 `status` 为 `UP` |
| S0 | 测试全部通过 | `mvn test` |
| S0 | 客户端可启动 | `mvn -pl client javafx:run` 弹出登录页 |
| S2 | 空库执行脚本可建全表 | `SchemaTest.schemaScriptIsIdempotent`：连续执行两次建表脚本，表数为 11 |
| S2 | 重复执行脚本不报错 | 同上；`rollbackAndRecreate` 验证回滚后重建 |
| S2 | DAO 测试全部通过 | `mvn clean test` |
| S3 | 登录成功返回令牌、角色与班级 | `FR_S_01_LoginIT.s01_1_loginReturnsTokenRoleAndClass` |
| S3 | 错误密码 401 且不建会话 | `FR_S_01_LoginIT.s01_2_wrongPasswordReturns401BadCredentialsWithoutSession` |
| S3 | 注销后旧令牌 401 | `FR_S_01_LoginIT.s01_3_logoutInvalidatesToken` |
| S3 | 服务不可用与凭据错误分层 | `FR_S_12_ServiceUnavailableIT`（503 `SERVICE_UNAVAILABLE`） |
| S3 | SSE 鉴权与事件流 | `FR_C_02_ConnectionIT` |
| S3 | 心跳、Last-Event-ID 补发、缺口重同步 | `FR_C_03_HeartbeatIT` |
| S3 | 全部测试 | `mvn clean test`，当前 57 个用例全部通过（common 11 + server 42 + client 4） |
| S3 | 客户端未启动服务端提示、断网恢复 | 人工走查（MN），需在实机待办 |
| S4 | 六类判题结果正确 | `JudgeIT`（沙箱就绪后执行）：通过/答案错误/编译错误/超时/内存超限/运行异常 + 输出超限 |
| S4 | 恶意代码无法联网、无法拖垮服务 | `JudgeAdversarialIT`（沙箱就绪后执行）与 `docs/sandbox-adversarial-report.md` |
| S4 | 队列 FIFO、并发上限、重启重放 | `JudgeQueueIT`、`JudgeStateMachineTest` |
| S4 | 提交入队与结果查询 | `JudgeApiIT`、`SubmissionServiceTest` |
| S4 | 全部测试 | `mvn clean test` 输出 BUILD SUCCESS（common 11 + server 75 + client 4）；沙箱未就绪时相关用例按 `Assumptions` 跳过 |
| S5 | 教师端接口与状态机 | `FR_T_01_ProblemCreateIT`、`FR_T_02_DataSourceIT`、`FR_T_06_LimitsIT`、`FR_T_10_PublishIT`：角色/归属、`DRAFT → CHECKED → PUBLISHED`、`reopen`、发布后只读 |
| S5 | 导入校验 | `FR_T_03_ImportIT`、`TestCaseImportValidatorTest`：命名、配对、编码、空文件、10 MB、50 组与原子失败 |
| S5 | 生成 / 检查 / 固化 / 发布 | `FR_T_04_CheckerConsistencyIT`、`FR_T_05_ScriptUploadIT`、`FR_T_07_GenerationIT`、`FR_T_08_HealthCheckIT`、`FR_T_09_FreezeIT`、`FR_T_10_PublishIT` |
| S5 | 提交记录与讲题队列 | `FR_T_13_TeacherSubmissionsIT`、`FR_T_14_TalkQueueIT`：分页 20、隐藏用例、跨教师 403、失败率与 30% 阈值 |
| S5 | 全部测试 | `mvn -q test` 全绿；当前测试规模见测试日志（按测试源码统计 common 15 + server 157 + client 4）；沙箱未就绪时脚本/沙箱用例按 `Assumptions` 跳过 |
| S6 | 学生题目列表与详情 | `FR_S_02_ProblemListIT`、`FR_S_03_ProblemDetailIT`、`StudentProblemDaoTest`：筛选、通过率、本人状态、隐藏用例 |
| S6 | 提交历史 | `FR_S_08_SubmissionHistoryIT`：分页 20、题目筛选、越权 404、`SYSTEM_ERROR` 原样 |
| S6 | 判题状态推送 | `FR_S_06_StatusEventsIT`、`SubmissionEventDaoTest`：事件顺序、载荷、去重、只投递给本人 |
| S6 | 客户端 | `mvn -q -pl client -am compile` 通过；3 个纯 Java 单测；人工界面走查待实机执行 |

## License

本项目基于 [MIT License](LICENSE) 开源，Copyright (c) 2026 Fangnan Zhou。
