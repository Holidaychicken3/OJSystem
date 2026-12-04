# S4 判题引擎任务清单（tasks）

- 对应规格：[spec.md](spec.md)
- 状态：**待审批**；审批后按顺序执行，每完成一项更新状态。
- 约定：每个任务完成后必须附“变更文件 / 验证证据 / 风险或未决项”；涉及新增依赖、改表、执行不可信代码的步骤单独标注闸门。

---

## 任务 1 公共协议与错误码

- [x] 已完成

**变更**

- `common/.../api/ErrorCode.java`：新增 6 个错误码。
- `common/.../api/ApiPaths.java`：新增提交与查询路径常量。
- 新增 `SubmitRequest`、`SubmitResponse`、`SubmissionResultResponse`。

**验收**

- `mvn -q -pl common test` 通过。
- `Json.read/Json.write` 能正确序列化新 record。

**闸门**：无（不新增依赖、不改表）。

---

## 任务 2 状态机与 DAO 扩展

- [x] 已完成

**变更**

- 新增 `judge/JudgeStateMachine.java`、`judge/IllegalTransitionException.java`。
- `SubmissionDao` 新增 `claimNextQueued`、`updateStatusIfCurrent`、`resetInFlightToQueued`、`countJudgeRecords`、`findRecentDuplicate`。

**验收**

- `JudgeStateMachineTest` 覆盖 FR-J-07.1/07.2/07.3 全部合法与非法流转。
- DAO 测试证明：非法流转不写库；原子领取只有一个线程成功。

**闸门**：无（不改表）。

---

## 任务 3 配置与沙箱就绪校验

- [x] 已完成

**变更**

- 新增 `judge/JudgeConfig.java`（§9 环境变量）。
- 新增 `judge/sandbox/SandboxReadiness.java`；D-007 后按 `OJS_JUDGE_BACKEND` 分支校验：
  `container` 检查 `docker version` 与判题镜像，`process` 检查 JRE、javac、防火墙规则（缓存 60 s）。

**验收**

- 缺少 JRE / javac / 防火墙规则（进程后端）或 Docker / 镜像（容器后端）时返回 `SANDBOX_NOT_READY`，不启动学生代码。
- 单测用临时目录与假规则名验证三种缺失分支。

**闸门**：无。

---

## 任务 4 沙箱执行器

- [x] 已完成（沙箱就绪后实际执行验证已通过）

**变更**

- 新增 `SandboxStatus`、`SandboxResult`、`OutputCollector`、`GcLog`、`RssSampler`、`ProcessSandbox`。
- 实现编译（`javac -proc:none ...`）与单用例运行（独立 JRE、清空环境、输入重定向、超时、RSS、输出限制、子进程限制、杀进程树、清理、只读工作目录）。
- D-007 后新增 `Sandbox` 接口、`ContainerSandbox`、`SandboxFactory`、`SandboxErrorClassifier`；`ProcessSandbox` 保留为回退实现，`JudgeEngine` 改为依赖接口。

**验收**

- 单元级：死循环触发 `TIME_LIMIT_EXCEEDED`；持续分配触发 `MEMORY_LIMIT_EXCEEDED`；疯狂输出触发 `OUTPUT_LIMIT`。
- 结束后临时目录不存在，无残留 `java.exe` 子进程。
- 环境变量不含 `MYSQL_PASSWORD`（由测试程序 dump `System.getenv()` 验证）。

**闸门**：执行学生代码需要先完成任务 9 的沙箱准备；未就绪时仅跑就绪分支测试。

---

## 任务 5 校验器

- [x] 已完成（Java 校验器实际执行验证已通过）

**变更**

- 新增 `Checker`、`ExactChecker`、`FloatToleranceChecker`、`ProcessChecker`、`CheckerFactory`。

**验收**

- 精确匹配：`abc\n` 对 `abc` 通过；`abc ` 对 `abc` 失败。
- 浮点：`1.0000001` 对 `1.0` 通过；`1.1` 对 `1.0` 失败。
- 校验器崩溃/超时返回 `SYSTEM_ERROR` / `CHECKER_FAILURE`。

**闸门**：Java 校验器实际执行依赖任务 9。

---

## 任务 6 判题引擎与 worker

- [x] 已完成（沙箱就绪后实际执行验证已通过）

**变更**

- 新增 `JudgeEngine`、`JudgeWorker`、`JudgeSupervisor`。
- `ServerApp` 启动/停止守护。

**验收**

- 六类结果测试通过（任务 10）。
- worker 被强制结束后，`JudgeSupervisor` 5 秒内重启。
- 判题中杀 worker，重启后未完成提交回到 `QUEUED` 并最终终态。

**闸门**：执行不可信代码前必须完成任务 9。

---

## 任务 7 提交与查询接口

- [x] 已完成

**变更**

- 新增 `SubmissionService`。
- `HttpUtil` 增加 128 KB 请求体读取。
- `ApiServer` 增加 `POST /api/submissions`、`GET /api/submissions/{id}`。
- `ServerContext` 装配 DAO、配置与服务。

**验收**

- 提交成功返回 200 + `{submissionId,status:"QUEUED"}`。
- 空码 400、>128 KB 400、含 `package` 400、10 秒重复 409、未登录 401、查询不存在 404。
- 查询响应不含代码、输入、期望输出。

**闸门**：无（不改表）。

---

## 任务 8 测试与对抗记录

- [x] 已完成

**变更**

- 新增 `JudgeStateMachineTest`、`CheckersTest`、`SubmissionServiceTest`、`JudgeIT`、`JudgeAdversarialIT`、`JudgeQueueIT`、`JudgeApiIT`、`JudgeTestSupport`。
- 新增 `docs/sandbox-adversarial-report.md`。

**验收**

- `mvn -q clean test` 全绿（沙箱用例在未就绪时按 `Assumptions` 跳过并在报告注明）。
- 对抗记录包含：环境、命令、实际结果、残留进程检查、工程目录完整性检查、局限。

**闸门**：对抗执行已获负责人授权（2026-12-03）。

---

## 任务 9 沙箱环境准备（需管理员）

- [x] 已完成（由项目负责人以管理员身份执行脚本；`sandbox-jre` 与 `OJS-SANDBOX-OUTBOUND` 均已就绪）

**变更**

- 新增 `scripts/sandbox-setup.ps1`。
- 生成 `%USERPROFILE%\.ojsystem\sandbox-jre`（jlink）。
- 创建防火墙出站阻断规则 `OJS-SANDBOX-OUTBOUND`（按沙箱 `java.exe` 路径）。

**验收**

- 脚本输出 `SANDBOX_READY`。
- `Get-NetFirewallRule -DisplayName OJS-SANDBOX-OUTBOUND` 可见，`Program` 指向沙箱 `java.exe`。

**闸门**：**需要负责人以管理员身份执行并确认 UAC**；未执行前沙箱拒绝运行学生代码。

---

## 任务 10 文档与交付

- [x] 已完成

**变更**

- `docs/protocol.md`：提交/查询协议、校验器约定、`Main.java` 口径、状态优先级。
- `docs/decisions.md`：D-006。
- `skills/judge-sandbox.md`：落地实现补充。
- `README.md`：S4 状态与命令。

**验收**

- 文档与实现一致（字段、错误码、默认值）。
- 交付四项：变更清单、验证证据、风险说明、未决事项。

**闸门**：无。

---

## 任务 11 容器沙箱（D-007）

- [x] 已完成（2026-12-04）

**变更**

- 新增 `judge/sandbox/{Sandbox,ContainerSandbox,SandboxFactory,SandboxErrorClassifier}.java`。
- `JudgeConfig` 新增 `OJS_JUDGE_BACKEND`（默认 `container`）、镜像、Docker 命令、pids/内存开销/启动容忍配置。
- `SandboxReadiness` 容器分支校验 Docker 守护进程与判题镜像；`JudgeWorker` 经 `SandboxFactory` 装配。
- `JudgeAdversarialIT` 的子进程用例按后端生成 Windows / Linux 程序。
- 更新 D-007、spec、README、沙箱对抗报告。

**验收**

- 容器后端 `JudgeIT` 8/8、`JudgeAdversarialIT` 4/4、server 全量 75/75 通过。
- 联网 `NETWORK_BLOCKED`、子进程与线程 `PROCESS_LIMIT`、MLE 由堆 OOM 或 OOMKilled 判定。
- 每个用例结束无残留容器（`docker ps -a --filter name=ojs-` 为空）。
- 回退：设置 `OJS_JUDGE_BACKEND=process` 后原进程后端用例仍通过。

**闸门**：需要 Docker Desktop / WSL2 就绪且镜像已存在；未就绪时 `JudgeIT` 按 `Assumptions` 跳过。

---

## 执行顺序

```text
1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10
                          ^              |
                          |              |
                    沙箱就绪后才能跑 4/5/6/8 的实际执行用例
```
