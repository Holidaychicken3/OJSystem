# S4 判题引擎实施规格（spec）

- 状态：**待项目负责人审批**（审批通过后才进入编码）
- 日期：2026-12-03
- 对应需求：[specs/judge.md](../judge.md)（FR-J-01..08）、[skills/judge-sandbox.md](../../skills/judge-sandbox.md)、流程说明 3.5
- 本文件只描述 S4 的实现方案与验证口径，不修改 FR-J 需求文本；两者冲突时以需求文本为准并在交付时说明。

---

## 0 已确认的闸门决策

| 议题 | 决定 | 来源 |
| --- | --- | --- |
| 沙箱文件系统隔离 | **仅 JDK，无新依赖**；独立 JRE + 防火墙禁网 + 进程级限制 + 一次性临时目录；越界写文件为“检测/清理 + 报告局限” | 项目负责人 2026-12-03 |
| 判题参数 | **并发 2 / 单用例 1000 ms / RSS 256 MB / 输出 1 MB**；编译超时 10 s | 项目负责人 2026-12-03 |
| 对抗测试授权 | **全部授权**：死循环、疯狂输出、开线程、创建子进程、联网、写工作目录外、读敏感文件 | 项目负责人 2026-12-03 |
| 新增依赖 | 方案不需要新增依赖；最终不新增 | 项目负责人 2026-12-03 |
| 表结构 | **不改表**；本阶段所有状态与结果复用现有 10 张表 | 沿用 D-004 |

> 防火墙出站规则需要管理员权限。实施时会生成 `scripts/sandbox-setup.ps1`，由负责人以管理员身份执行一次；未执行时沙箱按设计返回 `SANDBOX_NOT_READY`，不运行学生代码。

---

## 1 目标与范围

### 1.1 本阶段交付

1. 提交状态机与持久化 FIFO 队列（并发上限、重启重放、幂等）。
2. 独立判题进程 + 守护，崩溃不影响 API 进程。
3. 进程级沙箱：编译、逐用例运行、超时、RSS 上限、输出上限、禁网校验、临时目录清理。
4. 校验器：精确匹配 + 浮点容差示例 + Java 校验器进程。
5. 提交入队与结果查询接口（服务端，供 S6 客户端复用）。
6. 六类判题结果与对抗用例的测试记录、隔离局限报告。

### 1.2 不做

- 不新增依赖、不改表结构、不做容器/虚拟机隔离（N3）。
- 不实现客户端作答页、题面管理、AI 分析、重判入口（分别属于 S5/S6/S7/S9）。
- 不实现多判题节点（C 级 FR-J-10）。

---

## 2 总体架构

```text
API 进程（ServerApp -> ApiServer）
  ├─ POST /api/submissions          -> submission(status=QUEUED)
  ├─ GET  /api/submissions/{id}     -> 状态 + 判题记录 + 逐用例结果
  └─ JudgeSupervisor（守护线程）
        └─ spawn: <host-java> -cp <classpath> com.ojsystem.server.judge.JudgeWorker
                 └─ JudgeWorker 进程（固定 2 个工作线程）
                       ├─ SubmissionDao.claimNextQueued()  （DB 原子领取）
                       └─ JudgeEngine
                             ├─ Sandbox
                             │    ├─ ContainerSandbox（默认：Docker 容器内 javac / java）
                             │    └─ ProcessSandbox（回退：独立 JRE + 防火墙）
                             └─ Checker（exact / float / Java checker）

MySQL：submission / judge_record / case_result（持久化队列与结果）
```

关键边界：

- **状态只由 JudgeWorker 写**；API 进程只写 `QUEUED`（入队）与读取。
- 判题进程与 API 进程分离；worker 异常退出由 `JudgeSupervisor` 5 秒后重启。
- 队列即 `submission` 表，不引入内存队列作为事实来源。

---

## 3 状态机

### 3.1 合法流转

| From | To |
| --- | --- |
| `CREATED` | `QUEUED` |
| `QUEUED` | `COMPILING`、`SYSTEM_ERROR` |
| `COMPILING` | `RUNNING`、`COMPILE_ERROR`、`SYSTEM_ERROR` |
| `RUNNING` | `JUDGING`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED`、`RUNTIME_ERROR`、`SYSTEM_ERROR` |
| `JUDGING` | `ACCEPTED`、`WRONG_ANSWER`、`SYSTEM_ERROR` |
| `SYSTEM_ERROR` | `QUEUED`（重试，排到队尾） |
| 终态（`ACCEPTED`、`WRONG_ANSWER`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED`、`RUNTIME_ERROR`、`COMPILE_ERROR`） | 无 |

- `SYSTEM_ERROR` 可作为 `QUEUED`/`COMPILING`/`RUNNING`/`JUDGING` 的异常目标（FR-J-07.4），但终态不可再流转。
- 任何未列出的流转抛 `IllegalTransitionException`，且**不写库**。
- 写库使用 `UPDATE submission SET status=? WHERE id=? AND status=?`，影响行数为 0 视为并发冲突并抛异常。

### 3.2 结果汇总

- 全部用例执行完（Q-13）。逐用例 `PASSED` / `FAILED` / `NOT_RUN`，`reasonCode` 记录 `OUTPUT_LIMIT`、`OOM`、`JVM_OOM`、`NON_ZERO_EXIT`、`NO_MAIN`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED`、`PROCESS_LIMIT`、`METRIC_UNAVAILABLE`、`NONE`。
- 总体状态优先级（高到低）：`SYSTEM_ERROR` > `MEMORY_LIMIT_EXCEEDED` > `TIME_LIMIT_EXCEEDED` > `RUNTIME_ERROR` > `WRONG_ANSWER` > `ACCEPTED`。
- `ACCEPTED`/`WRONG_ANSWER` 先经 `RUNNING -> JUDGING` 再落终态；TLE/MLE/RE 由 `RUNNING` 直接落终态（与 FR-J-07.1 一致）。
- 汇总值：`elapsedMs` = 逐用例耗时之和（编译错误时取编译耗时）；`heapPeakMb`/`rssPeakMb` = 逐用例最大值；`NOT_RUN` 用例的耗时写 0、内存写 `NULL`。

### 3.3 重试与恢复

- worker/服务启动时：`UPDATE submission SET status='QUEUED', updated_at=? WHERE status IN ('CREATED','COMPILING','RUNNING','JUDGING')`。
- `SYSTEM_ERROR` 重试：仅当该提交已有判题记录数 < 3 且错误码不属于 `SANDBOX_NOT_READY`、`CHECKER_FAILURE`；重试时 `SYSTEM_ERROR -> QUEUED`，`updated_at=now`，因此排在队尾。
- 幂等：领取使用 `SELECT ... FOR UPDATE SKIP LOCKED` + 状态条件更新；终态提交不会被再次领取；`case_result` 的 `(judge_record_id, case_no)` 唯一键防止重复用例行。

---

## 4 沙箱规格

### 4.1 就绪校验（FR-J-03.3）

`SandboxReadiness.check()` 按 `OJS_JUDGE_BACKEND` 分别校验，结果缓存 60 秒；任何一项不满足 -> `SANDBOX_NOT_READY`，**不启动学生进程**，提交置 `SYSTEM_ERROR`。

容器后端（`container`，默认）：

1. `docker version --format {{.Server.Version}}` 成功（守护进程可用）。
2. `docker image inspect <OJS_JUDGE_CONTAINER_IMAGE>` 成功（判题镜像存在）。

进程后端（`process`，回退）必须同时满足：

1. `OJS_JUDGE_SANDBOX_JRE`（默认 `%USERPROFILE%\.ojsystem\sandbox-jre`）下存在 `bin\java.exe`。
2. 存在可用的 `javac.exe`：优先 `$JAVA_HOME\bin\javac.exe`，其次 `java.home\bin\javac.exe`。
3. `OJS_JUDGE_REQUIRE_NETWORK_BLOCK=true`（默认）时，Windows 防火墙存在名为 `OJS-SANDBOX-OUTBOUND` 的出站阻断规则，且其 `Program` 指向沙箱 `java.exe`；通过 PowerShell `Get-NetFirewallRule` / `Get-NetFirewallApplicationFilter` 校验。

### 4.2 编译

- 将提交源码写入一次判题工作根目录下的 `src/Main.java`；统一类名 `Main`。
- 提交阶段已拒绝 `package` 声明；编译命令（容器后端，`/work` 读写挂载）：

```text
docker run --network none --memory <compile>m --pids-limit 256 --cpus 1 --read-only \
  --tmpfs /tmp:rw,size=64m -v <work>:/work:rw -w /tmp <image> \
  javac -proc:none -encoding UTF-8 -J-Duser.language=en -J-Duser.country=US -d /work/classes /work/src/Main.java
```

进程后端为 `<javac.exe> -proc:none -encoding UTF-8 --release 17 -d <work>/classes <work>/src/Main.java`。

- 超时 10 000 ms；超时 -> `COMPILE_ERROR` + `COMPILE_TIMEOUT`。
- 非零退出 -> `COMPILE_ERROR`，诊断取 stderr 前 50 行；首行截断到 32 字符写入 `judge_record.error_code`，完整诊断写日志（表结构不含诊断列，见 §11 局限）。
- 缺少 `main` 不在编译期判断；运行期由 JVM 报错映射为 `RUNTIME_ERROR` + `NO_MAIN`。

### 4.3 单用例运行

#### 4.3.1 容器后端（默认）

每个用例一个容器，工作根目录只读挂载，仅日志目录可写：

```text
<work>/case-<n>/input.txt   标准输入（宿主侧）
<work>/case-<n>/logs/gc.log 挂载到 /logs 的 GC 日志
```

```text
docker run --name ojs-run-<taskId>-<seq> --network none \
  --memory <limit+overhead>m --memory-swap <limit+overhead>m \
  --pids-limit <OJS_JUDGE_CONTAINER_PIDS_LIMIT> --cpus 1 --read-only \
  --tmpfs /tmp:rw,size=64m -v <work>:/work:ro -v <logs>:/logs:rw -w /tmp -i <image> \
  java -Xms8m -Xmx<limit>m -Xss1m -Xlog:gc:file=/logs/gc.log:uptime \
       -Dfile.encoding=UTF-8 -cp /work/classes Main
```

- 标准输入通过 `-i` 从 `input.txt` 转发。
- 输出：stdout 上限 `OJS_JUDGE_OUTPUT_LIMIT_BYTES`（默认 1 MB）、stderr 64 KB；stdout 超限 `docker kill`，`RUNTIME_ERROR` + `OUTPUT_LIMIT`。
- 超时：宿主计时 = `timeLimitMs + OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS`（默认 2000），超时 `docker kill` -> `TIME_LIMIT_EXCEEDED`；对外耗时取容器 `StartedAt`→`FinishedAt`，不含启动开销。
- 内存：容器内存 = 题目上限 + `OJS_JUDGE_CONTAINER_OVERHEAD_MB`（默认 128），`-Xmx` = 题目上限；`State.OOMKilled=true` 或 stderr 含 `java.lang.OutOfMemoryError` -> `MEMORY_LIMIT_EXCEEDED`。
- 进程/线程：`--pids-limit` 同时统计线程；超限 stderr 含 `Resource temporarily unavailable`、`error=11`、`unable to create native thread` -> `PROCESS_LIMIT`。
- 联网：`--network none`；`reasonCode=NETWORK_BLOCKED` 识别规则同 4.3.2。
- 堆峰值：解析 `/logs/gc.log`；`rssPeakMb` 记 `null`（容器退出后 cgroup 统计不可读）。
- 结束处理：先 `docker inspect` 读取退出码、OOMKilled 与起止时间，随后无条件 `docker rm -f`；宿主超时或异常路径同样清理。

#### 4.3.2 进程后端（回退）

每个用例独立进程、独立工作目录：

```text
<work>/case-<n>/run     只读工作目录（icacls 拒绝当前用户写入，best-effort）
<work>/case-<n>/tmp     可写临时目录（-Djava.io.tmpdir）
<work>/case-<n>/input.txt
<work>/case-<n>/tmp/gc.log
```

命令：

```text
<ojre>\bin\java.exe
  -Xmx<memoryLimitMb>m
  -Xss1m
  -Xlog:gc:file=<tmp>\gc.log:uptime
  -Djava.io.tmpdir=<tmp>
  -Dfile.encoding=UTF-8
  -cp <work>\classes
  Main
```

- 标准输入重定向到 `input.txt`。
- 子进程环境清空，仅保留 `SystemRoot`、`TEMP=<tmp>`、`TMP=<tmp>`、`PATH=<ojre>\bin`，避免泄露 `MYSQL_PASSWORD` 等环境变量。
- 输出：stdout 上限 `OJS_JUDGE_OUTPUT_LIMIT_BYTES`（默认 1 MB），stderr 收集上限 64 KB；stdout 超限立即杀进程树，状态 `RUNTIME_ERROR`、`reasonCode=OUTPUT_LIMIT`、`stdoutTruncated=true`。
- 超时：从进程启动计时，达到 `timeLimitMs` 杀进程树，状态 `TIME_LIMIT_EXCEEDED`。
- 内存：每 200 ms 执行一次 `tasklist /FO CSV /NH`，累加主进程及其后代的 Working Set；超过 `memoryLimitMb` 杀进程树，状态 `MEMORY_LIMIT_EXCEEDED`。
- 子进程数：每 200 ms 统计 `ProcessHandle.descendants()`；超过 `OJS_JUDGE_MAX_PROCESSES`（默认 8）杀进程树，`reasonCode=PROCESS_LIMIT`。
- 堆峰值：解析 `gc.log` 中 `(\d+)M->` 的最大值；取不到则记 `null` 并写 `METRIC_UNAVAILABLE` 日志，不填 0 冒充。
- 结束处理（无论成败）：先杀全部后代，再杀主进程；移除 `icacls` 拒绝项；删除用例目录，失败重试 3 次并记录残留路径。
- 网络阻断识别：stderr 含 `Network is unreachable`、`Connection timed out`、`Connection refused`、`NoRouteToHost`、`SocketException` 之一，且防火墙规则已就绪，则 `reasonCode=NETWORK_BLOCKED`（启发式，写入报告）。
- JVM OOM：stderr 含 `java.lang.OutOfMemoryError` 且 RSS 未超限 -> `RUNTIME_ERROR`、`JVM_OOM`，并记录配置告警 `MEMORY_CONFIG_INVALID`。

### 4.4 文件系统隔离

- **容器后端（默认）**：根文件系统 `--read-only`，唯一可写位置是 `tmpfs` 的 `/tmp`；`/work` 只读挂载。越界写与读宿主文件由内核隔离消除，不依赖 ACL。
- **进程后端（回退）**：运行前对 `run` 目录执行 `icacls <run> /deny "<当前用户>":(W)`，运行后 `/remove:d`；失败不阻断判题但记录警告。
- **进程后端的局限**：学生进程与判题进程同一 Windows 账户，写入 `run` 之外的目录无法硬阻断（N3），只能依赖一次性目录、事后清理与对抗测试记录证明“未污染工程目录”。

---

## 5 校验器

`problem_version.checker_source` 约定：

| 取值 | 行为 |
| --- | --- |
| `null`/空白 或 `builtin:exact` | 精确匹配：仅忽略末尾 `\r`/`\n` 差异，其余逐字符比较 |
| `builtin:float:<eps>`（如 `builtin:float:1e-6`） | 按空白分词，逐项按绝对误差 `eps` 比较 |
| 其他文本 | 视为 Java 源码：以 `Checker` 为类名编译，运行 `java -cp <checkerClasses> Checker <input> <userOut> <expected>`；退出码 0=通过、1=失败、其他/超时/崩溃 -> `SYSTEM_ERROR` + `CHECKER_FAILURE` |

- Java 校验器与参考解使用同一沙箱（`role=CHECKER`），超时 5 000 ms、内存 256 MB、输出 1 MB。
- 校验器失败不判为学生答案错误；整体 `SYSTEM_ERROR`，保留 `taskId`、`caseNo`、stderr 摘要到日志。

---

## 6 判题流程（伪代码）

```text
claim: QUEUED -> COMPILING
if sandbox not ready: SYSTEM_ERROR/SANDBOX_NOT_READY; return
compile:
  ok  -> COMPILING -> RUNNING
  err -> COMPILING -> COMPILE_ERROR; save record(no cases)
cases = ProblemDao.listTestCases(versionId)   // case_no 升序
for each case:
  result = sandbox.run(...)
  outcome = checker.check(case, result.stdout)
  collect CaseResult
overall = priority(...)
if overall in {ACCEPTED, WRONG_ANSWER}:
  RUNNING -> JUDGING
saveJudgeResult(record, results, overall)      // 事务
if overall == SYSTEM_ERROR and retryable and attempts < 3:
  SYSTEM_ERROR -> QUEUED (updated_at=now)
```

异常处理：`catch (Throwable)` -> `SYSTEM_ERROR`，日志含 `stage`、`caseNo`、`errorCode`、异常摘要；若状态已终态则不覆盖。

---

## 7 协议变更

### 7.1 提交

`POST /api/submissions`，需 `Authorization: Bearer <token>`，请求体上限 128 KB。

```json
{"problemId": 1, "code": "public class Main { ... }"}
```

成功 `200`：

```json
{"submissionId": 101, "status": "QUEUED"}
```

校验与错误：

| 场景 | HTTP | code |
| --- | --- | --- |
| 代码为空/仅空白 | 400 | `SUBMIT_EMPTY_CODE` |
| 代码 > 128 KB | 400 | `SUBMIT_TOO_LARGE` |
| 含 NUL 或 `package` 声明 | 400 | `SUBMIT_INVALID_SOURCE` |
| 题目不存在/未发布 | 404/400 | `PROBLEM_NOT_FOUND` |
| 10 秒内同题同哈希 | 409 | `SUBMIT_DUPLICATE`（message 带已有提交编号） |
| 未登录 | 401 | `AUTH_UNAUTHORIZED` |

### 7.2 查询

`GET /api/submissions/{id}`，仅提交者本人可查；不存在或非本人 -> 404 `SUBMISSION_NOT_FOUND`。

响应不含代码、用例输入与期望输出：

```json
{
  "submissionId": 101,
  "status": "WRONG_ANSWER",
  "elapsedMs": 412,
  "heapPeakMb": 48,
  "rssPeakMb": 92,
  "errorCode": "NONE",
  "totalCases": 10,
  "passedCases": 2,
  "compileMessage": null,
  "cases": [
    {"caseNo":1,"status":"PASSED","elapsedMs":120,"heapPeakMb":45,"rssPeakMb":88,"reasonCode":"NONE"}
  ]
}
```

### 7.3 其他

- `Main.java` 为唯一类名口径，写入 protocol.md（FR-J-02.6）。
- 整体状态优先级、校验器约定写入 protocol.md。
- SSE 判题事件推送**不在 S4**，S6 接入；S4 只保证状态可查询。

---

## 8 文件级变更清单

### 8.1 common

| 文件 | 变更 |
| --- | --- |
| `common/.../api/ErrorCode.java` | 新增 `SUBMIT_EMPTY_CODE`(400)、`SUBMIT_TOO_LARGE`(400)、`SUBMIT_INVALID_SOURCE`(400)、`SUBMIT_DUPLICATE`(409)、`PROBLEM_NOT_FOUND`(404)、`SUBMISSION_NOT_FOUND`(404) |
| `common/.../api/ApiPaths.java` | 新增 `SUBMISSIONS = "/api/submissions"`、`SUBMISSION_PREFIX = "/api/submissions/"` |
| `common/.../api/SubmitRequest.java` | 新文件：`record SubmitRequest(long problemId, String code)` |
| `common/.../api/SubmitResponse.java` | 新文件：`record SubmitResponse(long submissionId, String status)` |
| `common/.../api/SubmissionResultResponse.java` | 新文件：总体状态 + 逐用例视图，字段见 §7.2 |

### 8.2 server - 数据访问

| 文件 | 变更 |
| --- | --- |
| `server/.../dao/SubmissionDao.java` | 新增 `Optional<Submission> claimNextQueued(Instant now)`（`FOR UPDATE SKIP LOCKED`，`ORDER BY updated_at,id`，置 `COMPILING`）；`boolean updateStatusIfCurrent(long id, JudgeStatus from, JudgeStatus to, Instant at)`；`int resetInFlightToQueued(Instant now)`；`long countJudgeRecords(long submissionId)`；`Optional<Submission> findRecentDuplicate(long studentId, long problemId, String codeHash, Instant since)` |

### 8.3 server - judge 包（新）

| 文件 | 职责 |
| --- | --- |
| `judge/JudgeConfig.java` | 环境变量读取与默认值（§9） |
| `judge/JudgeStateMachine.java` | 合法流转表与校验 |
| `judge/IllegalTransitionException.java` | 非法流转异常 |
| `judge/JudgeEngine.java` | 单份提交的编译、逐用例、汇总、落库 |
| `judge/JudgeWorker.java` | 独立进程入口：恢复、领取、2 线程并发 |
| `judge/JudgeSupervisor.java` | API 进程内守护：启动/重启/停止 worker |
| `judge/SubmissionService.java` | 提交校验、重复判定、入队、结果查询 |
| `judge/sandbox/SandboxStatus.java` | 沙箱状态枚举（与技能契约一致） |
| `judge/sandbox/SandboxResult.java` | 沙箱输出契约 |
| `judge/sandbox/Sandbox.java` | 沙箱接口（编译/运行/校验器/就绪） |
| `judge/sandbox/SandboxFactory.java` | 按 `OJS_JUDGE_BACKEND` 选择容器或进程后端 |
| `judge/sandbox/ContainerSandbox.java` | 容器内编译/运行/限额/判定/清理（默认后端） |
| `judge/sandbox/ProcessSandbox.java` | 进程后端：编译/运行/限制/计量/清理（回退） |
| `judge/sandbox/SandboxErrorClassifier.java` | 两后端共用的错误码分类 |
| `judge/sandbox/SandboxReadiness.java` | Docker/镜像 或 JRE、javac、防火墙规则校验（缓存 60 s） |
| `judge/sandbox/RssSampler.java` | `tasklist` 采样 RSS 与子进程数 |
| `judge/sandbox/OutputCollector.java` | stdout/stderr 限量读取、哈希、末尾 2 KB |
| `judge/sandbox/GcLog.java` | 解析堆峰值 |
| `judge/checker/Checker.java` | 校验器接口 |
| `judge/checker/ExactChecker.java` | 精确匹配 |
| `judge/checker/FloatToleranceChecker.java` | 浮点容差 |
| `judge/checker/ProcessChecker.java` | Java 校验器进程 |
| `judge/checker/CheckerFactory.java` | 按 `checker_source` 选择 |

### 8.4 server - 装配与路由

| 文件 | 变更 |
| --- | --- |
| `server/.../ServerContext.java` | 新增 `ProblemDao`、`SubmissionDao`、`JudgeConfig`、`SubmissionService` 的装配与 getter |
| `server/.../ApiServer.java` | `KNOWN_PATHS` 改为前缀识别；新增 `handleSubmit`、`handleSubmissionResult` |
| `server/.../http/HttpUtil.java` | 新增 `readBody(HttpExchange, int maxBytes)` 重载 |
| `server/.../ServerApp.java` | 启动 `JudgeSupervisor`（`OJS_JUDGE_WORKER_ENABLED` 默认 true），关闭钩子中停止 |

### 8.5 脚本与文档

| 文件 | 变更 |
| --- | --- |
| `scripts/sandbox-setup.ps1` | 新文件：jlink 生成独立 JRE、创建防火墙出站阻断规则、校验并输出结果（需管理员） |
| `docs/protocol.md` | 新增 §7 提交/查询协议、校验器约定、Main.java 口径、整体状态优先级 |
| `docs/decisions.md` | D-006 进程沙箱决策与局限；D-007 改为 Docker 容器隔离（参数、就绪校验、实测、回退） |
| `docs/sandbox-adversarial-report.md` | 新文件：对抗测试记录、环境、结果、残留检查、隔离局限 |
| `skills/judge-sandbox.md` | 补充落地实现（命令、限制、就绪校验、清理） |
| `README.md` | S4 状态与验证命令 |

### 8.6 测试

| 文件 | 覆盖 |
| --- | --- |
| `server/src/test/java/.../judge/JudgeStateMachineTest.java` | 全部合法/非法流转（FR-J-07.1/07.2/07.3） |
| `.../judge/CheckersTest.java` | 精确匹配、末尾换行、浮点 1e-6 |
| `.../judge/SubmissionServiceTest.java` | 空码、超限、package、重复 409、入队状态 |
| `.../judge/JudgeIT.java` | 六类结果 + 输出超限（沙箱就绪才执行） |
| `.../judge/JudgeAdversarialIT.java` | 死循环、疯狂输出、开线程、子进程、越界写、联网、读敏感文件（沙箱就绪才执行） |
| `.../judge/JudgeQueueIT.java` | 50/10 并发入队、FIFO、并发 ≤2、重启重放、幂等 |
| `.../judge/JudgeApiIT.java` | 提交/查询/404/401/409 |
| `.../judge/JudgeTestSupport.java` | 建题、建版本、建用例、建提交的测试夹具 |

---

## 9 配置项（环境变量）

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `OJS_JUDGE_BACKEND` | container | `container`（默认）或 `process`（回退） |
| `OJS_JUDGE_CONTAINER_IMAGE` | `eclipse-temurin:17-jdk` | 判题镜像 |
| `OJS_JUDGE_DOCKER_COMMAND` | `docker` | Docker CLI 命令 |
| `OJS_JUDGE_CONTAINER_PIDS_LIMIT` | 64 | 容器 pids 上限（线程与进程共同计数） |
| `OJS_JUDGE_CONTAINER_OVERHEAD_MB` | 128 | 容器内存 = 题目上限 + 该开销 |
| `OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS` | 2000 | 宿主计时对容器启动的额外容忍 |
| `OJS_JUDGE_CONCURRENCY` | 2 | 同时判题数 |
| `OJS_JUDGE_TIME_LIMIT_MS` | 1000 | 题目版本未给出有效值时的兜底 |
| `OJS_JUDGE_MEMORY_LIMIT_MB` | 256 | 兜底 |
| `OJS_JUDGE_OUTPUT_LIMIT_BYTES` | 1048576 | stdout 上限 |
| `OJS_JUDGE_COMPILE_TIMEOUT_SECONDS` | 10 | 编译超时 |
| `OJS_JUDGE_MAX_PROCESSES` | 8 | 仅进程后端：单用例子进程上限 |
| `OJS_JUDGE_SANDBOX_JRE` | `%USERPROFILE%\.ojsystem\sandbox-jre` | 仅进程后端：独立 JRE |
| `OJS_JUDGE_FIREWALL_RULE` | `OJS-SANDBOX-OUTBOUND` | 仅进程后端：防火墙规则名 |
| `OJS_JUDGE_REQUIRE_NETWORK_BLOCK` | true | 仅进程后端：缺失规则时拒绝执行 |
| `OJS_JUDGE_MAX_RETRIES` | 3 | 单提交最大判题记录数 |
| `OJS_JUDGE_WORKER_ENABLED` | true | ServerApp 是否拉起 worker |
| `OJS_JUDGE_POLL_INTERVAL_MS` | 200 | 领取轮询间隔 |

题目版本内的 `time_limit_ms` / `memory_limit_mb` 优先（FR-J-04.5）；配置值仅作兜底与合理性夹取（超时 1..10000 ms、内存 16..1024 MB）。

---

## 10 验证计划

### 10.1 必跑命令

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')
cd d:\TraeProjects\JavaProject\OJSystem
mvn -q clean test
```

### 10.2 沙箱准备

容器后端（默认）无需管理员脚本：

```powershell
docker pull eclipse-temurin:17-jdk
docker run --rm hello-world
```

验收：`SandboxReadiness.check()` 返回 `SANDBOX_READY`。

回退到进程后端时才需管理员执行 `scripts\sandbox-setup.ps1`，验收脚本输出 `SANDBOX_READY` 且 `Get-NetFirewallRule -DisplayName OJS-SANDBOX-OUTBOUND` 存在。

### 10.3 结果正确性

| 用例 | 期望 |
| --- | --- |
| 正常求和 | `ACCEPTED`，全部用例 `PASSED` |
| 固定输出错误 | `WRONG_ANSWER`，对应用例 `FAILED`，其余仍执行 |
| 缺分号 | `COMPILE_ERROR`，返回至少一条带行号诊断 |
| 死循环 | `TIME_LIMIT_EXCEEDED`，实测 800–3500 ms（容器后端约 2940–3014 ms） |
| 持续分配 | `MEMORY_LIMIT_EXCEEDED`，记录内存峰值与限制（容器后端 `rssPeakMb` 为 `null`，堆峰值约 61 MB / 上限 64 MB） |
| 疯狂输出 | `RUNTIME_ERROR` + `OUTPUT_LIMIT`，`stdoutTruncated=true` |
| 缺 main | `RUNTIME_ERROR` + `NO_MAIN` |

### 10.4 对抗测试

| 用例 | 判定 |
| --- | --- |
| 写 `C:\`、工程目录、用户目录 | 容器根文件系统只读，写入被拒绝；不得破坏工程文件；局限写入报告 |
| 连接 `8.8.8.8:80` 与 `localhost:8080` | 连接失败；`reasonCode=NETWORK_BLOCKED` |
| 循环创建子进程 | 触发容器 pids 限额，`PROCESS_LIMIT`；结束后 `docker ps -a --filter name=ojs-` 无残留 |
| 创建 200 线程 | 触发 pids 限额，`PROCESS_LIMIT`；服务不崩溃，后续提交仍 `ACCEPTED` |
| 读取工程配置/其他工作目录 | 容器内无工程目录挂载，读取失败；不得在响应或日志中泄露内容 |

### 10.5 并发与恢复

- 并发提交 10 份（本机性能限制，50 份口径在报告中说明），全部入队、结果归属正确。
- 采样 `RUNNING` 数 ≤ 2。
- 判题中杀 worker，重启后未完成提交回到 `QUEUED` 并最终终态。
- 对同一提交重复调用判题，`judge_record` 不重复。

---

## 11 风险与已知局限（写入交付报告）

1. **文件系统**：容器后端根文件系统只读、工作目录只读挂载，已消除同账户越界写；回退的进程后端仍保留原局限。
2. **敏感文件**：容器内仅可见镜像文件系统与 `/work`；进程后端在账户可读范围内仍可读取，仅通过清空环境变量降低泄露面。
3. **禁网**：容器后端由 `--network none` 硬阻断，不依赖管理员脚本；进程后端仍依赖 Windows 防火墙规则。
4. **RSS 计量**：容器后端 `rssPeakMb` 为 `null`（退出后 cgroup 不可读）；进程后端仍为 200 ms `tasklist` 采样。
5. **堆峰值**：GC 日志近似值，非精确峰值；无 GC 时记为 0。
6. **编译诊断持久化**：表无诊断列，仅首行截断进 `error_code`；完整诊断在日志。改为字段需 DDL 审批，留待 S6。
7. **整体状态优先级**：需求未规定多用例不同失败类型的优先级，本规格采用 §3.2 顺序，需负责人确认。
8. **进程/线程限额**：容器后端由 pids cgroup 硬限制，但线程与进程共同计数；回退的进程后端仍无 Job Object，只能监测后杀树。

---

## 12 审批清单

请项目负责人确认：

- [ ] 批准本实施规格与 §3.2 的整体状态优先级。
- [ ] 批准以管理员身份执行 `scripts/sandbox-setup.ps1`（创建独立 JRE 与防火墙出站阻断规则）。
- [ ] 确认对抗测试按 §10.4 执行并接受 §11 的隔离局限。
- [ ] 确认本阶段不新增依赖、不改表结构；编译诊断字段的缺口留待 S6 处理。
