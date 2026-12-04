# 规格索引（S1）

本目录把《基于 Java 的 AI 增强编程练习系统 需求分析说明 V0.2》第 5 章的 **M 级需求**逐条改写为可判定的“给定—当—则”条件，并给出验证方式与落点。S 级、C 级需求的处理口径见 [non-goals.md](non-goals.md)。

## 1　使用约定

1. 规格编号沿用需求编号：`FR-<模块>-<序号>`；判定条件编号为 `FR-<模块>-<序号>.<n>`，**一个条件对应一个可独立执行的测试方法**。
2. 条件中的“则”必须是可观测结果：返回值、状态字段、数据库行、日志行、界面可见文本或进程行为。禁止出现“体验良好”“尽量快”一类无法判定的表述。
3. 验证方式代码：

| 代码 | 含义 | 执行者 |
| --- | --- | --- |
| UT | 单元测试（JUnit 5，不起服务端） | Agent 编写与运行，负责人抽查 |
| IT | 集成测试（起服务端 + 真实 MySQL 测试库） | Agent 编写，负责人执行关键项 |
| E2E | 端到端连通测试（客户端 ↔ 服务端、协议与推送） | Agent 提供脚本，负责人执行 |
| AD | 对抗测试（死循环、疯狂输出、建线程、写文件、联网） | Agent 提供用例，负责人执行 |
| PERF | 性能测试（固定脚本 + 固定环境记录） | 负责人执行并记录环境 |
| EV | 离线评测（标注样本批量跑，统计准确率/误报率） | 负责人标注，Agent 跑脚本 |
| MN | 人工走查 / 故障演练 | 负责人 |
| CFG | 配置与留存核查（读配置文件、日志目录） | 负责人 |

4. 规格状态：

| 状态 | 含义 |
| --- | --- |
| 已定稿 | 可直接写测试用例 |
| 待确认 | 判定口径依赖负责人决策，见第 4 节；条件中的默认口径只是为了让测试可写，**未确认前不作为验收依据** |

5. 待确认项统一编号 `Q-nn`，汇总在第 4 节。负责人裁定后，先改本节与对应规格，再改代码（规格变更单独提交，见流程文档第 6 节）。

## 2　覆盖统计

| 模块 | 规格文件 | M 级需求数 | 覆盖 |
| --- | --- | --- | --- |
| 学生端 FR-S | [student.md](student.md) | 10 | 10/10 |
| 教师端 FR-T | [teacher.md](teacher.md) | 12 | 12/12 |
| 判题引擎 FR-J | [judge.md](judge.md) | 8 | 8/8 |
| AI 分析 FR-A | [ai-analysis.md](ai-analysis.md) | 6 | 6/6 |
| 教学分析 FR-L | [teaching-analysis.md](teaching-analysis.md) | 4 + 1 新增 | 4/4 + FR-L-06 |
| 客户端通用 FR-C | [client-common.md](client-common.md) | 4 | 4/4 |
| 运维支撑 FR-O | [ops.md](ops.md) | 3 | 3/3 |
| 系统管理 FR-X | [system-admin.md](system-admin.md) | 3 | 3/3 |
| 非功能需求 NFR | [nfr.md](nfr.md) | 性能 9 项 + 安全 6 项 + 可靠性 7 项 + 兼容性 4 项 | 26/26 |
| **合计** | | **50 条 FR（M）+ 1 条新增 FR-L-06 + 26 条 NFR** | **全部有验证方式** |

## 3　可追溯索引（M 级）

| 编号 | 需求名称 | 验证方式 | 规格 |
| --- | --- | --- | --- |
| FR-S-01 | 登录与身份识别 | IT、MN | [student.md](student.md) |
| FR-S-02 | 题目列表与检索 | IT、MN | [student.md](student.md) |
| FR-S-03 | 题面与样例查看 | IT、MN | [student.md](student.md) |
| FR-S-04 | 在线代码编辑 | MN | [student.md](student.md) |
| FR-S-05 | 代码提交 | UT、IT | [student.md](student.md) |
| FR-S-06 | 判题结果查看 | IT、E2E、MN | [student.md](student.md) |
| FR-S-07 | AI 分析入口 | E2E、MN | [student.md](student.md) |
| FR-S-08 | 提交历史 | IT | [student.md](student.md) |
| FR-S-10 | 客户端安装与启动 | MN、PERF | [student.md](student.md) |
| FR-S-12 | 服务不可用提示 | IT、MN | [student.md](student.md) |
| FR-T-01 | 题目创建 | IT、MN | [teacher.md](teacher.md) |
| FR-T-02 | 数据来源选择 | IT、MN | [teacher.md](teacher.md) |
| FR-T-03 | 输入输出对导入 | UT、IT | [teacher.md](teacher.md) |
| FR-T-04 | 校验器一致性检查 | IT | [teacher.md](teacher.md) |
| FR-T-05 | 题目脚本上传 | UT、IT | [teacher.md](teacher.md) |
| FR-T-06 | 限制配置 | IT、MN | [teacher.md](teacher.md) |
| FR-T-07 | 测试数据生成 | IT | [teacher.md](teacher.md) |
| FR-T-08 | 资源体检 | IT | [teacher.md](teacher.md) |
| FR-T-09 | 数据固化 | IT | [teacher.md](teacher.md) |
| FR-T-10 | 责任确认与发布 | IT、MN | [teacher.md](teacher.md) |
| FR-T-13 | 提交记录查看 | IT | [teacher.md](teacher.md) |
| FR-T-14 | 讲题队列（教师端，见 Q-02） | IT | [teacher.md](teacher.md) |
| FR-J-01 | 提交入队 | IT、PERF | [judge.md](judge.md) |
| FR-J-02 | 编译 | IT | [judge.md](judge.md) |
| FR-J-03 | 隔离执行 | AD、IT | [judge.md](judge.md) |
| FR-J-04 | 资源限制 | AD、IT | [judge.md](judge.md) |
| FR-J-05 | 逐用例判定 | IT | [judge.md](judge.md) |
| FR-J-06 | 资源计量 | IT | [judge.md](judge.md) |
| FR-J-07 | 状态流转 | UT、IT | [judge.md](judge.md) |
| FR-J-08 | 结果持久化 | IT | [judge.md](judge.md) |
| FR-A-01 | 按需触发 | IT、E2E | [ai-analysis.md](ai-analysis.md) |
| FR-A-02 | 异步执行 | IT、PERF | [ai-analysis.md](ai-analysis.md) |
| FR-A-03 | 结果缓存 | IT | [ai-analysis.md](ai-analysis.md) |
| FR-A-04 | 缺陷分析 | EV、IT | [ai-analysis.md](ai-analysis.md) |
| FR-A-05 | 结构化输出 | IT | [ai-analysis.md](ai-analysis.md) |
| FR-A-06 | 超时与降级 | IT | [ai-analysis.md](ai-analysis.md) |
| FR-L-01 | 错误分类 | UT、IT | [teaching-analysis.md](teaching-analysis.md) |
| FR-L-02 | 学生自查清单 | IT、MN | [teaching-analysis.md](teaching-analysis.md) |
| FR-L-03 | 讲题队列（教学分析，见 Q-02） | IT | [teaching-analysis.md](teaching-analysis.md) |
| FR-L-04 | 聚合统计 | IT | [teaching-analysis.md](teaching-analysis.md) |
| FR-L-06 | AI 错误类型总结（新增，Q-14） | IT、EV | [teaching-analysis.md](teaching-analysis.md) |
| FR-C-01 | 安装与运行环境 | MN、CFG | [client-common.md](client-common.md) |
| FR-C-02 | 连接管理 | IT、MN | [client-common.md](client-common.md) |
| FR-C-03 | 心跳与重连 | IT、MN | [client-common.md](client-common.md) |
| FR-C-04 | 事件推送 | IT | [client-common.md](client-common.md) |
| FR-O-01 | 健康检查 | IT | [ops.md](ops.md) |
| FR-O-02 | 运行日志 | IT、CFG | [ops.md](ops.md) |
| FR-O-03 | 自动恢复 | MN、IT | [ops.md](ops.md) |
| FR-X-01 | 用户与角色 | IT | [system-admin.md](system-admin.md) |
| FR-X-02 | 审批记录 | IT | [system-admin.md](system-admin.md) |
| FR-X-03 | 审计日志 | IT | [system-admin.md](system-admin.md) |
| NFR-PERF-01..09 | 性能指标 | PERF、MN | [nfr.md](nfr.md) |
| NFR-SEC-01..06 | 安全需求 | IT、UT、AD | [nfr.md](nfr.md) |
| NFR-REL-01..07 | 可靠性需求 | IT、UT、MN | [nfr.md](nfr.md) |
| NFR-COMP-01..04 | 兼容性与可维护性 | IT、MN、CFG | [nfr.md](nfr.md) |

## 4　已确认事项（项目负责人 2026-11-21 裁定）

| 编号 | 事项 | 结论 | 影响规格 |
| --- | --- | --- | --- |
| Q-01 | AI 分析“有用/无用”标记与 8.1 非目标冲突 | **不实现**标记；9.3“有用率”不纳入验收，AI 评测只保留准确率与误报率 | FR-S-07、FR-A-04 |
| Q-02 | 讲题队列在 FR-T-14 与 FR-L-03 重复 | FR-L-03 为规则唯一来源，FR-T-14 只做展示与下钻，验收只算一次 | teacher.md、teaching-analysis.md |
| Q-03 | 安装包在 FR-S-10 与 FR-C-01 重复 | 安装、内置运行时、卸载归 FR-C-01；FR-S-10 只验收冷启动与连通提示 | student.md、client-common.md |
| Q-04 | 通信机制选型 | **SSE**：JDK `HttpServer` 分块响应推流，客户端流式读取；不新增依赖，S3 设计事件序号与补拉 | FR-C-02/03/04、FR-S-06 |
| Q-05 | Windows 禁网强度 | **硬阻断**：沙箱使用独立 JRE 副本，按 `java.exe` 路径配置防火墙出站规则；需管理员权限部署，启动前校验规则存在 | FR-J-03、NFR-SEC-01 |
| Q-06 | 内存超限判定口径 | **仅按进程 RSS 判定**；堆峰值仅计量。`-Xmx` 不得低于 RSS 上限，避免堆先 OOM 造成误分类 | FR-J-04、FR-J-06 |
| Q-07 | 判题进程模型 | **独立判题进程 + 守护进程**；未完成任务由主服务持久化并重放；S4 定义判题节点协议 | FR-O-03、FR-J-01 |
| Q-08 | 管理员操作入口 | 服务端**命令行子命令**（用户维护、审批、参数设置），操作写审计；无管理界面与对外管理接口 | FR-X-01/02/03、FR-X-04 |
| Q-09 | 数据库名与账号 | 库名 `ojsystem`；应用账号 `ojsystem_app` 仅有 DML 权限，建表与变更用独立 DDL 账号 | S2 全部规格 |
| Q-10 | 性能与日志留存口径 | 性能本机实测并记录 CPU/内存/JDK/MySQL 与环境；7 天留存按配置核查，不实跑 7 天，报告标注 | NFR-PERF-*、FR-O-02 |
| Q-11 | “公平调度”定义 | **FIFO + 并发上限**：先入队者不晚于后入队者开始判题，无饿死 | FR-J-01 |
| Q-12 | “防止重复提交” | 同一学生、同一题目 **10 秒内代码哈希相同则直接拒绝**（409 `SUBMIT_DUPLICATE`），不新建、不合并 | FR-S-05 |
| Q-13 | 失败后是否短路 | **全部用例跑完**，通过率按真实通过数计算；`NOT_RUN` 仅用于系统错误等未执行场景 | FR-J-05、FR-L-01/04 |
| Q-14 | 错误分层与讲题队列口径 | **按学生统计，仅纳入 WA/TLE/MLE**：学生只要有一次该题提交为 WA/TLE/MLE 即计为该生失败（不看最终是否通过）；失败率 = 出现失败的学生数 / 提交过该题的学生数，**≥ 30% 建议教师讲解**。错误类型由 AI 总结，**教师手动触发并缓存**；基础错误仍走规则分类与自查清单 | FR-L-01、FR-L-03、新增 FR-L-06 |

### 4.1　S5 裁定（2026-12-04）

| 编号 | 事项 | 结论 | 影响规格 |
| --- | --- | --- | --- |
| R-01 | 用例命名与导入 | `case<n>.in` / `case<n>.out`，`n` 从 1 开始、不补零；单文件 ≤ 10 MB、用例数 1..50；JSON + Base64、单次请求 ≤ 64 MB、严格 UTF-8、禁止 `..` 与目录分隔符；失败整批不落库 | FR-T-03 |
| R-02 | 脚本格式 | 仅单个 `.java`、≤ 256 KB、严格 UTF-8、禁止 `package`；可编译且含 `main`，不强制 `public class Main`；入口类必须唯一；三角色分目录独立编译，编译失败不保存 | FR-T-05、FR-J-02 |
| R-03 | 生成器传参 | `java <mainClass> <seed> <caseNo>`；同源码同种子可复现；单用例 10 s / 256 MB / 输出 10 MB + 1；任一用例失败终止整批且不写入用例 | FR-T-07 |
| S5-D5 | FR-T-14.5 AI 错误类型总结 | **延期到 S7**；S5 讲题队列只做失败率统计、建议标记、排序与越权校验（FR-T-14.1..14.4、14.6、14.7） | FR-T-14 |

### 4.2　S6 裁定（2026-12-04）

| 编号 | 事项 | 结论 | 影响规格 |
| --- | --- | --- | --- |
| S6-D1 | 学生接口 | 新增 `/api/student/problems[/{id}]`，仅 `STUDENT`；提交历史复用 `GET /api/submissions` | FR-S-02、FR-S-08 |
| S6-D3 | 通过率 | 通过学生数 / 提交学生数（去重）；分母 0 返回 `null`，界面显示 `—` | FR-S-02.2 |
| S6-D5 | 隐藏用例 | 详情只返回 `{caseNo, visible=false}`，样例由 `sampleMd` 展示 | FR-S-03.2 |
| S6-D6 | 状态推送 | 出站事件表 `submission_status_event` + API 进程 300 ms 轮询，投递 `SUBMISSION_STATUS` | FR-S-06、FR-C-04 |
| S6-D12 | AI 分析入口 | S6 只做入口占位，失败显示、通过隐藏、点击不发请求；FR-S-07.3..07.5 归 S7 | FR-S-07 |
| S6-D13 | 界面依赖 | AtlantaFX、RichTextFX、Ikonli、CommonMark、javafx-web | 设计说明 §9.1 |
| S6-D14 | 事件表保留 | 只增不删；S9 增加归档清理 | FR-S-06 |

### 4.3　R-08 裁定（2026-12-04）

| 编号 | 事项 | 结论 | 影响规格 |
| --- | --- | --- | --- |
| R-08 | 提交代码大小上限 | **128 KB**（原默认 64 KB），服务端与客户端双侧校验，`SUBMIT_TOO_LARGE` 文案同步 | FR-S-05.1、FR-S-05.3 |

### 4.4　S7 裁定（2026-12-04）

| 编号 | 事项 | 结论 | 影响规格 |
| --- | --- | --- | --- |
| S7-R1 | 交付范围 | 学生按需缺陷分析 + 教师 AI 错误类型总结 | FR-A-01..06、FR-S-07.3..07.5、FR-L-06 |
| S7-R2/R5 | 模型接入 | OpenAI 兼容 HTTP；联调端点 `https://api.deepseek.com`、模型 `deepseek-flash`、Key 读取 `DEEPSEEK_API_MYKEY` | FR-A-02、FR-A-06 |
| S7-R3 | 未配置/不可用 | 照常建任务，worker 置 `FAILED`，不做离线兜底 | FR-A-06.3 |
| S7-R4 | 队列 | 复用 `ai_analysis` + `AnalysisSupervisor`（500 ms、默认并发 2），无新表 | FR-A-02 |
| S7-D1/D2 | 接口 | 学生 `POST/GET /api/student/submissions/{id}/analysis`；教师 `POST/GET /api/teacher/talk-queue/{id}/ai-summary`；新建 `202`、复用 `200` | FR-A-01、FR-L-06 |
| S7-D3/D4 | 缓存与幂等 | `STUDENT:<submissionId>:<hash>` / `TEACHING:<versionId>:<submissionId>:<hash>`；失败项手动重试 | FR-A-03、FR-A-06.6 |
| S7-R7 | 短用例泄露 | 规范化 ≥16 整行包含；4..15 整行相等；<4 记录为限制 | FR-A-04.5、FR-L-06.3 |
| S7-R6 | EV 样本 | 负责人稍后提供 30 条标注样本，本轮交付统计脚本与模板 | FR-A-04.3、FR-L-06.9 |

## 5　仍待确认（不阻塞 S1，需在对应阶段前定）

| 编号 | 事项 | 影响规格 | 当前默认 |
| --- | --- | --- | --- |
| ~~R-01~~ | 用例文件命名规范最终形式（序号位数、是否允许 `.txt`） | FR-T-03 | 已确认（见 §4.1） |
| ~~R-02~~ | 脚本格式校验口径（是否强制 `public class Main` + `main` 签名） | FR-T-05、FR-J-02 | 已确认（见 §4.1） |
| ~~R-03~~ | 生成器如何接收种子与用例序号（参数 / 环境变量 / 标准输入） | FR-T-07 | 已确认（见 §4.1） |
| R-04 | 审计写入失败时是否阻断业务操作 | FR-X-03.6 | 登录与提交阻断，其余告警 |
| R-05 | 初始密码生成与重置策略 | FR-X-01 | 管理员创建时指定，首次登录强制修改 |
| R-06 | AI 分析自动重试次数 | FR-A-06 | 1 次 |
| R-07 | 健康检查队列积压阈值 | FR-O-01 | 20 |
| R-08 | 提交代码大小上限最终值 | FR-S-05 | **128 KB**（2026-12-04 确认，替换原 64 KB 默认值） |

## 6　与测试代码的对应

- 测试类命名：`FR_S_01_LoginIT`、`FR_J_03_IsolationAD`、`NFR_PERF_01_JudgeP95`，方法名用条件编号（如 `s01_1_shouldReturnRoleAndClass`）。
- 每条带 IT 的规格在 `server/src/test/java` 下至少一个正向用例、一个异常用例（需求 9.1）；人工走查项在 S6/S9 阶段以记录表形式留痕。
- 依赖外部资源的规格（模型、联网）必须先能注入替身（mock 模型、断网开关），否则视为不可测并回填 Q 清单。
