# 决策记录

每条记录包含：背景、选项、决定、理由、日期。

---

## D-001 工程基线与技术选型（S0）

- 日期：2026-11-21
- 状态：已执行，待项目负责人确认

**背景**：S0 需要一套可编译、可启动、可测试的空壳工程，且后续阶段（判题沙箱、协议、客户端界面、打包）都要建立在其上。

**选项**

1. 构建工具：Maven 多模块 / Gradle 多模块。
2. Java 版本：编译目标 17 / 直接使用本机 21。
3. 服务端 HTTP 容器：JDK 自带 `HttpServer` / Spring Boot / 其他 Web 框架。
4. JavaFX 引入方式：Maven 依赖 + javafx-maven-plugin / 手工下载 SDK。

**决定**

1. Maven，三个模块 `common`、`server`、`client`，与需求文档的模块划分一致。
2. `maven.compiler.release=17`，兼容 JDK 17 及以上；本机 JDK 21 可正常构建运行。
3. 服务端使用 JDK 自带 `com.sun.net.httpserver.HttpServer`，仅提供 `/api/health` 占位接口。
4. JavaFX 21 通过 Maven 依赖引入，`javafx:run` 启动客户端；不使用 JPMS 模块化，保持 classpath 模式，降低打包复杂度。

**理由**

- Maven 生态与本课程要求一致，多模块便于后续按阶段隔离代码。
- `release=17` 让代码不依赖 JDK 21 特性，交付机器只需 JDK 17 即可运行。
- S0 只要求“健康检查返回正常”，引入 Web 框架属于范围膨胀，且会新增依赖审计成本。
- 不使用 JPMS 可避免后续 jpackage 打包时反复调整 module-path。

**补充约定**

1. 服务端日志文案使用英文：Windows 控制台默认 GBK，而 JDK 18+ 默认 UTF-8 输出，中文日志在控制台易乱码；中文仅用于界面与文档。
2. 第三方依赖仅限 JUnit、SLF4J、Logback、OpenJFX，新增依赖需走人工闸门。

---

## D-002 数据库选型

- 日期：2026-11-21
- 状态：已决定（项目负责人于 2026-11-21 确认）
- 决策人：项目负责人

**背景**：S2 阶段需要落库，涉及题目版本、提交记录、审批记录等表。S0 不依赖数据库，此处仅登记选型结论。

**候选**：SQLite（零安装、单文件，便于交付演示）/ MySQL / PostgreSQL（贴近生产、需额外安装与运维）。

**决定**：MySQL 8.0。本机已安装 8.0.45（Windows 服务 `MySQL80`，运行中）。约定：存储引擎 InnoDB，字符集 `utf8mb4`，排序规则 `utf8mb4_0900_ai_ci`；表结构由 SQL 脚本管理，不使用 ORM 自动建表。JDBC 驱动 `mysql-connector-j` 在 S2 阶段随建表脚本一并引入，届时走新增依赖闸门。

**理由**

- 系统为服务端集中部署、教师与学生多端并发写入（提交、审批、状态流转），SQLite 的单写锁模型不适用。
- 本机已具备 MySQL 8.0 运行环境，进入 S2 无需额外搭建；MySQL 在课程与运维资料上更常见。
- `utf8mb4` 覆盖中文与扩展字符，InnoDB 事务满足判题记录与状态流转的一致性要求。

**待确认**

1. ~~数据库名、账号与权限划分~~：已在 D-003（Q-09）确认为库名 `ojsystem`，应用账号 `ojsystem_app` 仅 DML，DDL 使用独立账号。
2. 演示环境是否与开发环境共用同一实例（影响安装包交付时的初始化步骤）。

---

## D-003 S1 规格裁定（Q-01..Q-14）

- 日期：2026-11-21
- 状态：已决定（项目负责人逐项确认）
- 决策人：项目负责人

**背景**：S1 把 50 条 M 级需求改写为可判定条件时，发现 14 处判定口径依赖负责人选择（需求冲突、重复、技术强度、统计口径）。未确认前这些条目无法作为验收依据，因此逐项提问并裁定。

**选项与决定**

| 编号 | 议题 | 选项 | 决定 |
| --- | --- | --- | --- |
| Q-01 | AI 分析“有用/无用”标记 | 实现标记 / 不实现 | **不实现**；9.3“有用率”不纳入验收，AI 评测只保留准确率与误报率 |
| Q-02 | 讲题队列归属 | 两处各算 / 单一来源 | **FR-L-03 为规则唯一来源**，FR-T-14 只做展示与下钻，验收一次 |
| Q-03 | 安装包归属 | FR-S-10 / FR-C-01 | **归 FR-C-01**；FR-S-10 只验收冷启动与连通提示 |
| Q-04 | 通信机制 | SSE / WebSocket / 轮询 | **SSE**：JDK `HttpServer` 分块响应，客户端流式读取，不新增依赖 |
| Q-05 | Windows 禁网强度 | 尽力而为 / 硬阻断 | **硬阻断**：独立 JRE 副本 + 按 `java.exe` 路径配置防火墙出站规则（需管理员权限），启动前校验 |
| Q-06 | 内存超限判定 | RSS / 堆峰值 / 两者 | **仅按 RSS 判定**，堆峰值只计量；`-Xmx` 不得低于 RSS 上限 |
| Q-07 | 判题进程模型 | 同进程线程池 / 独立进程 + 守护 | **独立判题进程 + 守护进程**，未完成任务由主服务持久化并重放 |
| Q-08 | 管理员操作入口 | 管理界面 / 命令行 | **服务端命令行子命令**，操作写审计；无管理界面与对外管理接口 |
| Q-09 | 数据库名与账号 | 单账号 / 双账号 | 库名 `ojsystem`；应用账号 `ojsystem_app` **仅 DML**，DDL 用独立账号 |
| Q-10 | 性能与日志留存口径 | 实跑 / 本机实测 + 配置核查 | **本机实测并记录环境**；7 天留存按**配置核查**，不实跑 7 天 |
| Q-11 | 公平调度定义 | FIFO+并发上限 / 优先级队列 | **FIFO + 并发上限**，先入队者不晚于后入队者开始判题 |
| Q-12 | 防重复提交 | 合并 / 拒绝 | 同一学生同一题目 **10 秒内代码哈希相同直接拒绝**（409 `SUBMIT_DUPLICATE`），不新建、不合并 |
| Q-13 | 失败后是否短路 | 短路 / 全部跑完 | **全部用例跑完**，通过率按真实通过数；`NOT_RUN` 仅用于未执行场景 |
| Q-14 | 错误分层与讲题口径 | 按提交 / 按学生 | **按学生、仅纳入 WA/TLE/MLE**：一次失败即计该生失败，不看最终是否通过；失败率 = 失败学生数 / 提交过该题的学生数，**≥30% 建议讲解**；错误类型由 **AI 总结、教师手动触发并缓存**（新增 FR-L-06），基础错误仍走规则分类与自查清单 |

**理由**

- Q-01/Q-02/Q-03 是需求文档内部重复与冲突，必须选定唯一定义，否则同一功能会被验收两次或口径不一致。
- Q-04 用 SSE 可复用 JDK 自带 `HttpServer`，不新增依赖（D-001 的依赖约束），且推送为单向，无需 WebSocket 的双工能力。
- Q-05 课程项目虽不要求容器隔离（N3），但“禁网”若只是关闭 URL 连接，学生代码可直接 `Socket` 绕过；硬阻断便于对抗测试给出可观测证据。
- Q-06 堆峰值受 GC 策略影响、波动大，作为超限判据会误判；RSS 更接近“进程实际占用”。
- Q-07 判题进程崩溃不应拖垮业务主进程，独立进程 + 守护与 FR-O-03 的自恢复要求一致。
- Q-08 需求 3.2 明确不提供管理员客户端界面；命令行子命令能以最低成本满足用户维护、审批与审计。
- Q-09 分离 DML 与 DDL 账号，限制应用侧误删表结构的风险。
- Q-10 课程环境无法连续运行 7 天，配置核查可验证“配置正确且可执行”，报告中如实标注口径。
- Q-11 公平调度的可测定义比“优先级”更简单，也避免饥饿。
- Q-12 拒绝比静默合并更透明，学生能看到明确反馈与 409 码。
- Q-13 全部跑完才能得到真实通过率，供 FR-L-04 统计与 AI 分析使用。
- Q-14 教师关心的是“多少学生不会”，不是“多少份提交失败”；同一学生多次失败不应放大权重。AI 只做语义总结，规则仍负责可复现的基础分类。

**影响文件**

- 规格：[specs/README.md](../specs/README.md)（§4 裁定表、§5 R 表）、[student.md](../specs/student.md)、[teacher.md](../specs/teacher.md)、[judge.md](../specs/judge.md)、[ai-analysis.md](../specs/ai-analysis.md)、[teaching-analysis.md](../specs/teaching-analysis.md)、[client-common.md](../specs/client-common.md)、[ops.md](../specs/ops.md)、[system-admin.md](../specs/system-admin.md)、[nfr.md](../specs/nfr.md)、[non-goals.md](../specs/non-goals.md)
- 技能：[skills/error-classification.md](../skills/error-classification.md)、[skills/ai-analysis.md](../skills/ai-analysis.md)、[skills/judge-sandbox.md](../skills/judge-sandbox.md)、[skills/ops-log.md](../skills/ops-log.md)
- 未涉及代码改动；规格变更单独提交。

---

## D-004 S2 数据模型与存储

- 日期：2026-12-03
- 状态：已执行（项目负责人已批准 JDBC 依赖与测试库 DDL）
- 决策人：项目负责人

**背景**：S2 需要确定实体、表结构与访问层。需求 7.1 给出 10 类核心实体，D-002 已确定 MySQL 8.0、InnoDB、utf8mb4、不用 ORM 自动建表与 `ojsystem` 库名。

**决定**

1. **分层**：实体与枚举放 `common`（客户端与服务端共用），DAO 与 JDBC 工具放 `server`；不引入 ORM，表结构由 `server/src/main/resources/db` 下的 SQL 脚本管理。
2. **驱动**：`mysql-connector-j 8.4.0`（GPLv2 + FOSS 例外），经负责人批准；不使用 MariaDB 驱动，避免兼容性验证成本。
3. **表结构**：10 张表 `app_user`、`problem`、`problem_version`、`test_case`、`submission`、`judge_record`、`case_result`、`ai_analysis`、`approval`、`audit_log`。用户表命名为 `app_user`，避免与 MySQL 系统库 `mysql.user` 混淆。
4. **测试用例与期望输出合并为 `test_case`**：两者按用例编号一一配对、同版本原子固化；demand 7.1 分为两张表，合并后减少一次连接与一致性风险，字段保留 `source` 与哈希。
5. **时间**：统一 `DATETIME(3)`，应用层按 UTC 存为 `Instant`，避免时区漂移；连接串固定 `serverTimezone=UTC`。
6. **主键与提交编号**：`BIGINT AUTO_INCREMENT`；当前以 `submission.id` 作为提交编号，S3 协议再决定对外格式（如 `S-1001`），不额外引入易冲突的字符串列。
7. **索引**：覆盖 `submission(student_id, created_at)`、`submission(problem_id, created_at)`、`submission(student_id, problem_id, code_hash)`（Q-12 重复判定）、`problem_version(problem_id, version_no)` 唯一、`test_case(version_id, case_no)` 唯一、`ai_analysis(cache_key)` 唯一、`audit_log(user_id, created_at)` 与 `audit_log(action, created_at)`。
8. **事务边界**：
   - 发布题目：`problem_version` + `test_case` 批量 + `problem.current_version_id` + `approval` 同一事务；
   - 判题结果：`judge_record` + `case_result` 批量 + `submission.status` 同一事务；
   - 其余单表读写各自独立连接。
9. **连接管理**：S2 使用 `DriverManager` 每次操作取连接，不引入连接池；S9 压测后决定是否加池。
10. **测试库**：`ojsystem_test`，由测试自动创建；生产库 `ojsystem` 本阶段**未执行**建库脚本，仅交付脚本。凭据只从环境变量 `MYSQL_PASSWORD` 等读取。
11. **回滚**：`99_rollback.sql` 仅删表不删库/账号；生产执行仍需备份与人工确认（高风险闸门）。

**理由**

- 实体放 `common` 与后续协议共用，避免客户端另建一套 DTO。
- 纯 JDBC 满足“不用 ORM 自动建表”的约束，也避免新增重量级依赖。
- 合并 `test_case` 保证“输入—期望输出”成对，版本内不可能出现半套数据。
- 显式事务边界与集成测试可证明失败时不会留下“版本已发布但用例缺失”或“状态已终态但逐用例结果缺失”。
- 测试库自动化降低手工准备成本，同时把生产库 DDL 留在闸门之后。

**风险与后续**

- `problem.current_version_id` 未加外键，避免与 `problem_version` 循环依赖；一致性由发布事务维护。
- `DriverManager` 无连接池，S2 的并发能力不代表 S9 目标；需在 S9 压测。
- 初始账号在 `02_init_data.sql` 中为 disabled 占位，待 R-05 与 `admin user add` 命令落地。
- 测试用例与期望输出合并属于对需求 7.1 表划分的偏离，已在此记录；如负责人要求严格拆表，需在 S2 返工并迁移。

---

## D-005 S3 通信与登录

- 日期：2026-12-03
- 状态：已执行（JSON、口令哈希、会话存储三项选型均由项目负责人确认）
- 决策人：项目负责人

**背景**：S3 需要落登录、会话、SSE 推送与断线重连。此前 D-001 约定新增第三方依赖需人工闸门；会话是否落库会影响表结构，也需先确认。

**选项与决定**

| 议题 | 选项 | 决定 |
| --- | --- | --- |
| JSON 解析 | 引 Jackson / 手写解析 | **Jackson 2.17.2**（Apache-2.0），放 `common`，服务端与客户端共用 |
| 口令哈希 | JDK 内置 PBKDF2 / BCrypt | **PBKDF2-HMAC-SHA256**，120000 次迭代、16 字节随机盐、256 位输出；格式 `pbkdf2_sha256$迭代$盐$哈希` |
| 会话存储 | 内存 / 新增 session 表 | **内存会话**，默认 480 分钟；不新增表 |
| 通信 | SSE / WebSocket / 轮询 | **SSE**（沿用 Q-04），JDK `HttpServer` 分块响应，不新增依赖 |
| 心跳 | 事件 / 注释行 | **具名 `HEARTBEAT` 事件且不带 id**，默认 10 秒 |
| 事件补发 | 全量 / 保留窗口 | 每用户保留最近 **100** 条带序号事件，重连按 `Last-Event-ID` 补发；缺口超窗下发 `RESYNC_REQUIRED` |
| 登录失败审计 | 阻断 / 放行 | 按 R-04 默认口径：**登录审计写入失败即拒绝登录**（503），其余操作仅告警 |

**实现要点**

1. 错误码分层：`AUTH_BAD_CREDENTIALS`（401）与 `SERVICE_UNAVAILABLE`（503）严格区分；禁用账号按 FR-X-01.4 返回 401 `ACCOUNT_DISABLED`。
2. 账号不存在时执行等价耗时的 PBKDF2 校验，登录失败与账号不存在返回同一错误码，降低枚举风险。
3. 审计 `LOGIN_SUCCESS` / `LOGIN_FAILED` / `LOGOUT` 只记录内部 `userId`、角色、来源地址与原因码，不含令牌与明文密码。
4. SSE 鉴权使用 `Authorization: Bearer`，令牌不进 URL；注销时服务端关闭该令牌连接。
5. 服务端 HTTP 线程池改为可缓存守护线程池：SSE 连接长期占用线程，固定 4 线程会阻塞后续请求。
6. 客户端把令牌与过期时间保存到 `~/.ojsystem/session.json`，启动时调用 `GET /api/auth/session` 恢复登录；401 自动清除。
7. 客户端连接三态为“连接中/已连接/已断开”，断线按 1–5 秒退避重连，25 秒无数据视为断线；连续 3 次失败提示“无法连接服务端”。
8. Surefire 增加 `**/*IT.java` 包含规则，使集成测试随 `mvn test` 执行，不额外引入 failsafe。
9. 协议细节与示例见 [protocol.md](protocol.md)。

**理由**

- Jackson 是后续所有接口的基础设施，手写 JSON 在转义、嵌套与错误定位上风险更高。
- PBKDF2 由 JDK 自带，满足课程强度且不新增依赖；BCrypt 需再引入第三方库。
- S3 为单实例部署，内存会话实现最小且不触发 DDL 审批；多实例共享会话留到 S8/S9。
- 心跳不带序号，避免心跳推进 `Last-Event-ID` 导致真正的数据事件被跳过。
- 保留窗口 + `RESYNC_REQUIRED` 兼顾“补发”与“内存有界”，客户端不会长期停留在中间状态。

**影响文件**

- 依赖：[pom.xml](../pom.xml)、[common/pom.xml](../common/pom.xml)、[client/pom.xml](../client/pom.xml)
- 协议与工具：`common/.../api/*`、`common/.../protocol/*`、`common/.../json/*`
- 服务端：`server/.../auth/*`、`server/.../sse/*`、`server/.../http/*`、`ServerContext.java`、`ApiServer.java`
- 客户端：`client/.../net/*`、`client/.../session/*`、`client/.../view/*`、`ClientApp.java`
- 文档：[protocol.md](protocol.md)、[README.md](../README.md)

**风险与后续**

1. 内存会话在服务端重启后全部失效，且无法支持多实例；S8/S9 需改为共享存储或粘性会话。
2. 客户端令牌以明文保存在用户目录，仅依赖操作系统文件权限；安装阶段应设置目录权限，后续可评估 Windows DPAPI。
3. 登录暂无失败次数限流；NFR-SEC 未明确要求，但公网部署前需补。
4. 未启用 TLS，令牌在局域网内明文传输；正式部署（S9/S10）由负责人决定是否加 HTTPS。
5. R-04（审计失败策略）仍待确认，当前按默认口径实现；确认后如改为“告警放行”，需调整 `AuthService`。
6. R-05（初始密码与重置）仍未定，演示账号保持 disabled，手工登录走查前需先决定建号与初始密码方式。
7. FR-C-03.2“断网 30 秒后 5 秒内恢复”、FR-S-10.2 冷启动提示属于人工走查项，需在客户端实机执行并留痕。

---

## D-006 S4 判题沙箱与队列

- 日期：2026-12-03
- 状态：已执行（沙箱方案、判题参数、对抗测试授权、依赖策略均由项目负责人确认）；其中“进程级沙箱/防火墙禁网”部分由 **D-007** 取代
- 决策人：项目负责人

**背景**：S4 需要在执行不可信学生代码的前提下给出六类判题结果，并满足 Q-05（禁网硬阻断）、Q-06（仅 RSS 判超限）、Q-07（独立判题进程 + 守护）、Q-11（FIFO + 并发上限）、Q-13（全部用例跑完）。项目负责人已确认：仅 JDK、不新增依赖、不改表结构、并发 2 / 1000 ms / 256 MB / 1 MB、授权全部对抗测试。

**选项与决定**

| 议题 | 选项 | 决定 |
| --- | --- | --- |
| 独立运行时 | 复制完整 JDK / jlink 精简运行时 | **jlink `java.base,jdk.unsupported` 独立运行时**，位于 `%USERPROFILE%\.ojsystem\sandbox-jre`；编译仍用宿主 JDK 的 `javac` |
| 禁网 | 代码层拦截 / Windows 防火墙 | **防火墙出站阻断规则 `OJS-SANDBOX-OUTBOUND`**，按沙箱 `java.exe` 路径生效；启动前校验，缺失即 `SANDBOX_NOT_READY` |
| 文件系统 | Job Object / 低权限账户 / 临时目录 | **无新依赖**：一次性临时目录 + `icacls` 只读工作目录（best-effort）+ 事后清理；越界写入按 N3 记录局限 |
| 判题进程 | 服务内线程 / 独立进程 | **独立 `JudgeWorker` 进程 + `JudgeSupervisor` 守护**，5 秒重启；状态只由 worker 写 |
| 队列 | 内存队列 / 数据库队列 | **submission 表即队列**；`updated_at, id` FIFO，乐观条件更新领取，并发 2 |
| 内存判定 | 堆峰值 / RSS | **仅按 RSS 判定**（Q-06）；堆峰值由 GC 日志计量并展示 |
| 编译诊断 | 新增列 / 复用 error_code | **复用 `judge_record.error_code` 存首条诊断截断**，完整诊断写日志；新增列需 DDL 审批，留待 S6 |
| 校验器 | 仅内置 / 内置 + Java 进程 | **内置 exact / float + Java `Checker` 进程**；`checker_source` 约定见 protocol.md |
| 客户端推送 | S4 接入 SSE / 仅查询 | **S4 只提供查询接口**，SSE 判题事件留到 S6 |

**实现要点**

1. 状态机白名单见 `JudgeStateMachine`；`SYSTEM_ERROR` 可由未完成状态进入，并可回到 `QUEUED` 重试，终态不可再流转。
2. 领取采用“读取队首候选 + 条件更新”，避免 `FOR UPDATE SKIP LOCKED` 在无 `updated_at` 索引时锁住整批队列行。
3. 每个用例独立 JVM、独立目录；清空子进程环境变量（仅保留 `SystemRoot`/`TEMP`/`TMP`/`PATH`），防止 `MYSQL_PASSWORD` 泄露。
4. 超时/内存/输出/子进程超限均先杀后代再杀主进程；结束后移除 ACL 并删除目录。
5. 六类结果映射与整体优先级写进 protocol.md §7.3；`SYSTEM_ERROR` 最多 3 条记录，非可重试错误不再入队。
6. 提交接口在 S4 实现，S6 客户端直接复用。

**理由**

- jlink 运行时体积小、路径独立，能满足“按 `java.exe` 路径配置防火墙规则”的要求；编译不执行学生代码（`-proc:none`），用宿主 javac 足够。
- 不引入 JNA/容器，符合课程项目 N3 的定位；把无法硬隔离的部分如实写进报告，而不是把“未配置防火墙”当成已隔离。
- 独立 worker 让判题崩溃不拖垮 API；数据库队列天然支持重启重放与幂等。
- 复用现有表避免 DDL 审批，代价是编译诊断只能保留首条摘要，已在 S4 局限中列明。

**影响文件**

- 公共协议：`common/.../api/ErrorCode.java`、`ApiPaths.java`、`SubmitRequest.java`、`SubmitResponse.java`、`SubmissionResultResponse.java`
- 判题：`server/.../judge/*`、`server/.../judge/sandbox/*`、`server/.../judge/checker/*`
- 数据访问：`server/.../dao/SubmissionDao.java`
- 装配与路由：`ServerContext.java`、`ApiServer.java`、`HttpUtil.java`、`ServerApp.java`
- 脚本与文档：`scripts/sandbox-setup.ps1`、`docs/protocol.md`、`docs/sandbox-adversarial-report.md`、`skills/judge-sandbox.md`

**风险与后续**

1. 同一 Windows 账户下学生代码可写工作目录之外的路径；S4 只能检测/清理，无法硬阻断（N3）。
2. 敏感文件可被学生进程读取（当前账户可读范围内）；仅通过清空环境变量降低泄露面。
3. 防火墙规则需要管理员执行 `scripts/sandbox-setup.ps1`；未执行时沙箱拒绝运行，属于设计行为。
4. `tasklist` 200 ms 采样 RSS 有粒度误差；后代进程动态变化可能漏采。
5. 堆峰值为 GC 日志近似值；无 GC 时记 0。
6. 编译诊断持久化字段不足，完整诊断仅在日志；若 S6 需要展示前 50 行，需补 DDL。
7. 整体状态优先级（MLE > TLE > RE > WA）是 S4 约定，需求未明文规定；已在 spec 中经负责人批准。

---

## D-007 S4 沙箱改用容器隔离（对标开源 OJ）

- 日期：2026-12-03（2026-12-04 实施并验证）
- 状态：**已实施，容器后端为默认值**（`OJS_JUDGE_BACKEND` 默认 `container`）
- 决策人：项目负责人
- 取代：D-006 中“jlink 独立运行时 / 防火墙禁网 / 临时目录 + icacls”三项实现选择

**背景**

S4 阶段评审前，负责人对比 HUSTOJ（ptrace）、QingdaoU（seccomp）、DOMjudge（cgroup）、Judge0（Docker + isolate）等开源方案，认为进程级沙箱在文件系统与系统调用上无法硬隔离，决定改用容器方案，目标达到“文件系统与网络均为内核级隔离”。

**决定**

1. 判题沙箱使用 **Docker（WSL2 后端）Linux 容器**；编译与运行都在容器内完成，使用同一 JDK 17 基础镜像。
2. 单用例一个容器，参数为：`--network none`（禁网）、`--memory <limit>m --memory-swap <limit>m`、`--pids-limit <pids>`、`--cpus 1`、`--read-only`、`--tmpfs /tmp`、工作目录按需读写挂载。
3. 以容器退出码、`State.OOMKilled`、容器运行区间（`StartedAt`→`FinishedAt`）与 JVM `OutOfMemoryError` 作为判定依据。
4. 保留 `JudgeWorker` 独立进程与数据库队列不变；只替换 `ProcessSandbox` 的执行后端。
5. 原进程沙箱保留为回退后端（`OJS_JUDGE_BACKEND=process`），容器后端通过全部 S4 用例后切换为默认值。

**前置条件（已完成）**

- Docker Desktop 4.101.0 / engine 29.10.1，WSL2 后端；数据目录 `D:\Docker\wsl`。
- 判题镜像 `eclipse-temurin:17-jdk` 已拉取（`docker image inspect` 通过）。
- `docker version` 与 `docker run --rm hello-world` 验证通过。

**实现说明**

- 抽象 `judge/sandbox/Sandbox` 接口，`ProcessSandbox` 与 `ContainerSandbox` 两个实现；`SandboxFactory` 按 `OJS_JUDGE_BACKEND` 选择，`JudgeEngine`/`CheckerFactory` 只依赖接口。
- 容器后端：编译与运行都在容器内；编译时 `/work` 读写挂载，运行时 `/work` 只读挂载、工作目录为 `tmpfs` 的 `/tmp`。
- 内存：容器 `--memory = 题目内存上限 + OJS_JUDGE_CONTAINER_OVERHEAD_MB`（默认 128），JVM `-Xmx = 题目内存上限`；因此 JVM 堆 OOM 与容器 OOMKilled 都计为 `MEMORY_LIMIT_EXCEEDED`。
- 进程数：`--pids-limit` 统计线程与进程，JVM 基线约 20–40，故默认 64（`OJS_JUDGE_CONTAINER_PIDS_LIMIT`），不能沿用进程后端的 8。
- 计时：宿主超时 = 题目时限 + `OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS`（默认 2000）；对外耗时取容器 `StartedAt`→`FinishedAt`，避免把容器启动开销算进学生用时。
- 判定后 `docker inspect` 读取状态，再无条件 `docker rm -f`；容器名 `ojs-{compile|run}-{taskId}-{seq}`，异常路径也会清理。
- RSS：容器退出后 cgroup 统计不可再读，`rss_peak_mb` 记为 NULL（可空语义），堆峰值仍从挂载出来的 GC 日志解析。

**实测（2026-12-04，容器后端）**

- `JudgeIT` 8/8、`JudgeAdversarialIT` 4/4、server 全量 75/75 通过。
- 超时实测 2940–3014 ms（上限 1000 ms + 2000 ms 启动容忍）；MLE 堆峰值 61 MB（上限 64 MB）；联网 `Network is unreachable`；100 个子进程 `error=11, Resource temporarily unavailable`；200 线程 `unable to create native thread`。
- 单用例容器启动开销约 150–350 ms，已由启动容忍吸收，不调整题目默认时限。

**理由**

- 容器提供文件系统与网络的内核级隔离，直接消除 D-006 的三项残留风险，与开源 OJ 的通行做法一致。
- `--network none` 比按 `java.exe` 路径配置防火墙规则更可靠，也不依赖管理员维护规则。
- 保留 worker 与队列，改动面收敛在沙箱执行后端，风险可控。

**风险与后续**

1. 每个用例一次 `docker run`，固定开销约 150–350 ms；已用启动容忍吸收，学生实际计算时间仍按容器运行区间判定。
2. 运行依赖 Docker Desktop / WSL2 常驻；守护进程未启动时 `SandboxReadiness` 返回 `SANDBOX_NOT_READY`，判题不运行学生代码。
3. 容器后端不再产出 `rss_peak_mb`（NULL），前端/报表需按可空处理；MLE 由 OOMKilled 与堆 OOM 判定。
4. 首次拉取镜像需要网络；离线部署需预先 `docker save` / `docker load`。
5. 回退路径保留：`OJS_JUDGE_BACKEND=process` 可切回 D-006 的进程方案，无需改代码。

---

## D-008 S5 题目管理与出题向导（服务端）

- 日期：2026-12-04
- 状态：已执行（Phase A 服务端与集成测试完成）
- 决策人：项目负责人

**背景**：S5 需要让教师完成“建题 → 选数据来源 → 上传脚本/导入或生成数据 → 一致性检查与体检 → 固化 → 发布”的完整链路，并把发布结果接入 S4 的提交判题。该链路涉及表结构、版本状态、数据哈希口径与沙箱复用，需先固定实现方案。

**选项与决定**

| 议题 | 选项 | 决定 |
| --- | --- | --- |
| 表结构 | 复用现有列 / 新增状态与脚本元数据 | 新增 `problem.status`；`problem_version` 新增 `status`、三角色脚本 `file_name/size_bytes/sha256`、`checker_checked_at/checker_check_passed`、`health_checked_at/health_check_passed`、`frozen_at`；`checker_source` 改为可空（允许先建草稿、后上传校验器）。`01_schema.sql` 同步更新，另交付可重复执行的 `03_s5_teacher.sql` |
| 版本状态机 | 仅草稿/已发布 / 三态 | `DRAFT → CHECKED → PUBLISHED`，并提供 `CHECKED → DRAFT`（reopen）；只有 `DRAFT` 可改，`CHECKED` 可幂等固化、重新编辑与发布，`PUBLISHED` 只读 |
| R-01 用例命名与导入 | 多种命名 / 严格命名 | 严格 `case<n>.in` / `case<n>.out`，`n` 从 1 开始、不补零；JSON + Base64；单文件 ≤ 10 MB、用例数 1..50、严格 UTF-8、禁止 `..` 与目录分隔符、失败整批不落库；单次请求体上限 64 MB |
| R-02 脚本格式 | 强制 `public class Main` / 可编译且有 `main` | 仅 `.java`、≤ 256 KB、UTF-8、禁止 `package`；可编译且包含 `public static void main`，**不强制** `public class Main`；入口类优先同名类、否则要求唯一含 `main` 的类；三角色分目录独立编译；请求体上限 1 MB |
| R-03 生成器传参 | 环境变量 / 命令行参数 | `java <mainClass> <seed> <caseNo>`；同源码同种子逐字节可复现；单用例 10 s / 256 MB / stdout 10 MB + 1；失败批次不写入用例 |
| 数据哈希 | 仅逐用例哈希 / 聚合哈希 | `DataHashes.aggregate` 按 `caseNo` 升序拼接 `caseNo + "\n" + inputHash + "\n" + expectedHash + "\n"` 后取 SHA-256；判题只校验 64 位十六进制 `dataHash`，不一致返回 `SYSTEM_ERROR` / `DATA_HASH_MISMATCH` 且不重试 |
| 沙箱复用 | 复制判题逻辑 / 扩展 `Sandbox` | 新增 `compileProgram` 与带参数的 `runProgram`，按 `generator/reference/checker` 角色目录编译运行；沿用容器/进程后端的禁网、内存、pids、CPU 与输出上限 |
| 发布事务 | 分步写入 / 单事务 | 版本置 `PUBLISHED`、写 `confirmed_by/at`、更新 `problem.status` 与 `current_version_id`、插入 `approval` 同一事务完成 |

**实现要点**

1. 归属与状态校验统一走 `TeacherAccess`：先按 `problem.created_by` 判归属，再按 `requireDraft` 判状态；越权 403 `AUTH_FORBIDDEN`，未知题目/版本 404，状态不允许 409 `VERSION_STATE_INVALID`，已发布修改 409 `PROBLEM_PUBLISHED_READONLY`。
2. 所有写操作使用 `UPDATE ... WHERE id=? AND status='DRAFT'`；影响行数为 0 视为状态冲突。改限制、上传脚本、导入、生成都会清空检查与固化标记，避免“数据已变但检查仍显示通过”。
3. 导入由 `TestCaseImportValidator` 先收集全部问题再一次性拒绝，校验与写库分离，保证失败时 `test_case` 不变。
4. 生成只写输入，期望输出留空；资源体检全部通过时才把参考解输出写回期望输出。固化时重新计算逐用例哈希与整体哈希，避免信任旧哈希列。
5. 重新上传 `GENERATOR`/`REFERENCE`（生成模式）会删除已有用例，但保留 `caseCount`，教师无需重新配置数量；`CHECKER` 重传只清空检查与固化标记。
6. `freeze` 在 `CHECKED` 状态可重复调用：重算哈希与 `dataHash` 相同则直接返回原结果（沿用原 `frozenAt`），不写 `test_case`；不一致返回 409，需先 `reopen`。
7. 判题在加载用例后、编译前校验 `dataHash`；`DATA_HASH_MISMATCH` 属于不可重试错误，避免篡改数据被反复判题。
8. 发布前置检查失败统一返回 409 `PRECHECK_FAILED`，message 列出 `status`/`case_count`/`checker_check`/`health_check`/`data_hash` 中未通过项。

**理由**

- 三态状态机把“已检查/已固化”和“已发布”分开，教师可以在固化后重新编辑，同时保证已发布数据不被修改。
- 合并哈希口径（含期望输出）能让篡改输入或期望输出都被判题发现；生成结果另用输入聚合哈希，便于教师核对“同种子生成是否一致”。
- 复用 `Sandbox` 避免两套执行逻辑，教师脚本与学生代码受同样的资源与禁网约束。
- 严格文件名与严格 UTF-8 能在导入阶段排除大多数“看似成功、判题时异常”的数据。

**影响文件**

- 表结构：`server/src/main/resources/db/01_schema.sql`、`server/src/main/resources/db/03_s5_teacher.sql`
- 公共协议：`common/.../api/*`（S5 新增 DTO 与 14 个错误码）、`common/.../model/{ProblemStatus,VersionStatus,ScriptRole,ScriptInfo,Problem,ProblemVersion}.java`、`common/.../crypto/DataHashes.java`
- 服务端：`server/.../teacher/*`、`server/.../dao/ProblemDao.java`、`server/.../dao/SubmissionDao.java`、`server/.../judge/sandbox/*`、`server/.../judge/JudgeEngine.java`、`ApiServer.java`、`ServerContext.java`
- 文档：`docs/protocol.md` §8、`README.md`、`skills/problem-package.md`、`specs/README.md`、`specs/s5/spec.md`

**风险与后续**

1. 导入使用 Base64 JSON，50 × 10 MB 理论上仍可能接近数百 MB；当前以单次 64 MB 上限保护服务端内存。
2. 生成器/参考解/校验器逐用例启动沙箱，50 组用例耗时较长；S5 验收用小规模数据，大批量留给 S9 性能测试。
3. 发布只快照判题数据，题目基本信息（标题、题面）仍可直接修改；若要求题面也版本化，需要新增快照表或迁移字段。
4. 沙箱不可用时脚本上传、生成、检查、体检返回 503，教师端必须提示“稍后重试”，不能把脚本错误与沙箱故障混为一谈。
5. Phase B 的 JavaFX 五步向导尚未实现，当前只交付服务端 API 与协议。

---

## D-009 S5 教师数据边界与 FR-T-14.5 延期

- 日期：2026-12-04
- 状态：已执行
- 决策人：项目负责人

**背景**：FR-T-13 要求教师查看“所授班级”的提交，FR-T-14 要求讲题队列包含 AI 错误类型总结。现有数据模型没有教师与班级的绑定关系，S5 也未安排模型调用与缓存能力，需要先确定数据边界与本期范围。

**选项与决定**

| 议题 | 选项 | 决定 |
| --- | --- | --- |
| 教师数据范围 | 新增教师-班级表 / 以本人题目为边界 | 以 `problem.created_by = 当前教师` 为唯一边界；不新增教师-班级授权表；跨教师访问返回 403 `AUTH_FORBIDDEN` |
| 越权与状态错误码 | 统一 403 / 区分 403 与 409 | 越权与角色不符统一 403；版本状态不允许统一 409；未知资源 404，不泄露他人资源是否存在 |
| FR-T-14.5 AI 错误类型总结 | S5 实现 / 延期 | **延期到 S7**（S5-D5）；S5 讲题队列只做失败率统计、建议标记、排序与越权校验（FR-T-14.1..14.4、14.6、14.7） |
| 讲题队列口径 | 按提交 / 按学生 | 按学生去重；失败率 = 失败学生数 / 提交过该题的学生数；仅 `WRONG_ANSWER`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED` 计入，编译错误不计；≥ 0.30 标记建议讲解 |

**实现要点**

1. `TeacherAccess.requireProblem/requireVersion` 先查资源再判归属：资源不存在返回 404，存在但 `created_by` 不等于当前教师返回 403。
2. 教师提交列表与详情 SQL 均以 `JOIN problem p ON p.id = s.problem_id AND p.created_by = ?` 约束范围；显式筛选他人 `problemId` 直接 403。
3. 讲题队列只返回本人且 `current_version_id` 非空的题目，按失败率降序、题目编号升序；`threshold` 固定 0.30，前端据此分区展示。
4. S5 不提供 AI 总结按钮与接口；S7 实现后追加 `POST /api/teacher/talk-queue/{pid}/ai-summary`，沿用 FR-L-06 的缓存口径。

**理由**

- 现有表无班级归属，新增教师-班级关系会引入管理员授权、数据迁移与验收口径，超出 S5 范围。
- 以“本人题目”为边界与当前数据模型一致，且能完全满足创建人隔离与越权拦截。
- AI 总结依赖 S7 的模型调用、超时降级与缓存，提前实现会引入未定型的依赖与不可测项；规则统计已能支撑讲题队列的核心用途。

**影响文件**

- `server/.../teacher/TeacherAccess.java`、`TeacherSubmissionService.java`、`TalkQueueService.java`
- `server/.../dao/SubmissionDao.java`（教师范围查询与讲题队列聚合）
- `docs/protocol.md` §8、`specs/s5/spec.md`、`specs/README.md`

**风险与后续**

1. 教师无法查看非本人题目，即使实际授课班级包含该题；如需按班级授权，必须新增教师-班级表并补管理员命令。
2. 讲题队列按题目聚合（只要求题目有当前发布版本），同一题历史版本的提交也会计入；教师需结合提交详情判断版本差异。
3. FR-T-14.5 延期意味着 S5 的教师端没有 AI 总结入口，验收时应按 S5-D5 明确的范围执行，不把 S7 能力计入 S5。

---

## D-010 S6 学生端闭环方案

- 日期：2026-12-04
- 状态：已执行
- 决策人：项目负责人

**背景**：S6 需要打通学生“选题—写码—提交—看结果—再提交”的闭环，并补齐判题状态推送与断线恢复。S4 只实现了提交入队与结果查询，S5 只保证发布后的题目可提交。

**决定**

| 议题 | 决定 |
| --- | --- |
| 学生接口 | 新增 `/api/student/problems[/{id}]`，仅 `STUDENT`；提交历史复用 `GET /api/submissions` |
| 通过率 | 通过学生数 / 提交学生数（均去重）；分母 0 返回 `null`，客户端显示 `—` |
| 本人状态 | `NOT_STARTED` / `ATTEMPTED` / `SOLVED`，存在 `ACCEPTED` 即 `SOLVED` |
| 隐藏用例 | 详情只返回 `{caseNo, visible=false}`，样例由 `sampleMd` 提供，不新增 `visible` 列 |
| 状态推送 | 新增出站事件表 `submission_status_event`，判题进程与状态同事务写入，API 进程轮询投递 |
| 断线恢复 | 客户端在重连、`RESYNC_REQUIRED`、打开作答页时重新查询当前状态 |
| AI 入口 | S6 只做入口占位，失败结果显示、`ACCEPTED` 隐藏、点击不发请求；FR-S-07.3..07.5 归 S7 |
| 草稿 | `~/.ojsystem/drafts/<account>/<problemId>.java`，30 秒脏检查保存 |

**理由**

- 学生与教师接口分离，避免教师端数据范围与角色校验相互污染。
- 判题在独立进程，内存 `EventHub` 无法跨进程；直接轮询 `submission` 会丢中间状态，出站表能保证顺序与完整性。
- 不新增 `test_case.visible` 列：S6 没有维护可见用例的入口，样例已经由 `sampleMd` 承担展示职责。

**影响文件**

- `common/.../api/StudentProblemView.java`、`StudentProblemDetail.java`、`StudentSubmissionPage.java`、`StudentSubmissionView.java`
- `server/.../student/**`、`server/.../dao/SubmissionDao.java`、`server/.../ApiServer.java`
- `client/.../student/**`、`client/.../ui/**`

**风险与后续**

1. 事件表只增不删；S9 增加归档/清理任务（保留 7 天）。
2. 轮询间隔 300 ms，满足 ≤ 1 秒推送要求；更高实时性需改为数据库通知或多实例消息总线。
3. AI 分析入口在 S6 点击只给提示，不产生服务端分析任务；S7 接入时必须保持“默认收起、点击才请求”。

---

## D-011 S6 界面依赖与渲染方案

- 日期：2026-12-04
- 状态：已执行
- 决策人：项目负责人

**背景**：用户裁定按《前端界面设计说明》实现学生端界面，不再坚持“零新增依赖”。需要确定主题、编辑器、图标与 Markdown 渲染方案。

**决定**

1. 主题：`atlantafx-base 2.0.1`（PrimerLight）+ 项目 `oj.css` 令牌覆盖。
2. 编辑器：`richtextfx 0.11.2` 的 `CodeArea`，行号、当前行高亮、正则式 Java 关键字着色，不使用补全/重构/调试。
3. 图标：`ikonli-javafx` + `ikonli-feather-pack 12.3.1`；图标必须与文字同时出现。
4. Markdown：`commonmark 0.22.0` 渲染 HTML，`javafx-web` 的 `WebView` 展示；原始 HTML 按 CommonMark 默认规则转义，注入 CSP `default-src 'none'; style-src 'unsafe-inline'`，不加载外部资源。
5. 不引入 ControlsFX/MaterialFX：S6 所需通知、骨架屏与状态标签用 JavaFX 原生控件即可实现，减少打包体积。

**理由**

- 设计说明明确要求 JavaFX 桌面端与浅色主界面 + 深色编辑器；RichTextFX 与 CommonMark 能直接满足行号、语法高亮、代码块与表格。
- WebView 是唯一能稳定渲染表格与代码块的 JavaFX 内置方案；CSP 与转义解决脚本执行与外部资源问题。
- 依赖数量控制在 5 个，均可从 Maven Central 获取；若下载失败按 spec §8 回退。

**影响文件**

- `client/pom.xml`、`client/src/main/resources/css/oj.css`
- `client/.../ui/Theme.java`、`MarkdownView.java`、`StatusBadge.java`
- `client/.../student/ProblemWorkspaceView.java`

**风险与后续**

1. `javafx-web` 含原生库，安装包集成与体积评估归 S8。
2. WebView 内存占用高于原生控件；S6 只在作答页使用，其余页面使用原生控件。
3. 依赖版本升级需重新验证 JavaFX 21 兼容性与打包结果。

---

## D-012 提交代码大小上限调整为 128 KB

- 日期：2026-12-04
- 状态：已执行
- 决策人：项目负责人

**背景**：R-08 原默认值为 64 KB。项目负责人确认调整为 128 KB，以容纳更完整的单文件解答。

**决定**

1. 服务端 `SubmissionService.MAX_CODE_BYTES = 128 * 1024`。
2. 客户端作答页同值校验，提示文案同步为“128 KB”。
3. 错误码 `SUBMIT_TOO_LARGE` 文案、`docs/protocol.md`、`specs/student.md` FR-S-05.1/05.3、S4/S6 规格同步更新。
4. 空代码、NUL 字节、10 秒重复提交规则不变。

**影响**

- 无需数据库变更；判题脚本与沙箱参数不变。
- 现有测试使用常量 `MAX_CODE_BYTES`，自动跟随；需重跑服务端提交测试。

---

## D-013 S7 AI 分析落地决策

- 日期：2026-12-04
- 状态：已执行
- 决策人：项目负责人

**背景**：S7 需要交付学生按需缺陷分析与教师 AI 错误类型总结。规格见 [specs/s7/spec.md](../specs/s7/spec.md)。

**决定**

1. 范围：学生 FR-A-01..06 / FR-S-07.3..07.5 + 教师 FR-L-06；不做“有用/无用”反馈。
2. 模型：OpenAI 兼容 HTTP；联调基础地址 `https://api.deepseek.com`，模型 `deepseek-flash`；Key 优先 `OJS_AI_API_KEY`，否则 `DEEPSEEK_API_MYKEY`，均不落库、不写日志。
3. 未配置/不可用：照常创建任务，由 worker 置 `FAILED`（`AI_NOT_CONFIGURED`/`AI_UNAVAILABLE`），不做离线规则兜底。
4. 队列：复用 `ai_analysis`，新增 `PENDING/RUNNING` 状态；`AnalysisSupervisor` 每 500 ms 领取，默认并发 2；启动时 `RUNNING → PENDING`；无 DDL。
5. 接口：学生 `POST/GET /api/student/submissions/{id}/analysis`，教师 `POST/GET /api/teacher/talk-queue/{id}/ai-summary`；新建/重试 `202`，复用 `200`。
6. 缓存键：`STUDENT:<submissionId>:<hash>`、`TEACHING:<versionId>:<submissionId>:<hash>`；失败/超时手动重试。
7. 输出：`parseStatus + summary + defects[]`；解析失败保留原文（`PARSE_FAILED`）；单字段 2000 字符、片段 5 行、行号夹取。
8. 泄露：规范化 ≥16 整行包含、4..15 整行相等、<4 记录为限制；命中置 `FAILED`（`OUTPUT_LEAK`）且不落库。
9. 客户端：现有 JavaFX 视图扩展，不新增依赖；学生结果面板轮询 90 秒，教师批次轮询 5 分钟。
10. EV：负责人稍后提供 30 条标注样本；本轮提供统计脚本与模板，指标后续回填 checklist。

**影响文件**

- `common/.../api/Analysis*`、`TeacherSummary*`、`ApiPaths`、`ErrorCode`、`AnalysisStatus`
- `server/.../ai/*`、`server/.../dao/AnalysisDao.java`、`student/Student*Analysis*`、`teacher/TeachingAnalysisService.java`
- `client/.../StudentApiClient.java`、`TeacherApiClient.java`、`SubmissionResultPanel.java`、`TalkQueueView.java`
- `specs/s7/*`、`docs/protocol.md`、`README.md`、`specs/README.md`

