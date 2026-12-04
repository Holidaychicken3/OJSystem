# 技能：判题沙箱（judge-sandbox）

## 1　责任

在受限进程中完成“编译一次代码”或“运行一个用例”，返回可判定的观测结果（状态、耗时、内存、输出摘要）。**只负责执行与观测，不负责判定对错。**

## 2　调用方与触发时机

| 调用方 | 时机 | 用途 |
| --- | --- | --- |
| 判题状态机 | 提交进入 `COMPILING` | 编译学生代码 |
| 判题状态机 | 提交进入 `RUNNING` 后每个用例 | 运行学生代码 |
| 题目包校验 | 资源体检（仅模式 B） | 运行参考解、校验器、输入生成器 |

调用方必须已完成权限与版本校验；沙箱不判断“这份代码是谁的、该不该跑”。

## 3　输入契约

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `taskId` | string | 是 | 一次执行的任务标识，用于日志追踪 |
| `role` | enum | 是 | `STUDENT` / `REFERENCE` / `CHECKER` / `GENERATOR`，仅用于日志与限制档位，不改变隔离强度 |
| `sourceFile` | path | 编译阶段必填 | 单个 `.java` 文件，≤ 256 KB，不含 `package` |
| `classFile` / `classDir` | path | 运行阶段必填 | 编译产物目录，只读挂载 |
| `inputFile` | path | 运行阶段必填 | 单个用例输入，≤ 10 MB |
| `timeLimitMs` | int | 是 | 1..10000 |
| `memoryLimitMb` | int | 是 | 16..1024。容器后端：JVM `-Xmx` 等于该值，容器内存为该值加运行开销，堆 OOM 或容器 OOMKilled 均判超限；进程后端：作为 RSS 上限（Q-06），堆峰值只计量 |
| `outputLimitBytes` | int | 是 | 默认 1048576 |
| `stage` | enum | 是 | `COMPILE` / `RUN` / `CHECK` |

## 4　输出契约

```text
{
  "taskId": "...",
  "status": "COMPILED" | "COMPILE_ERROR" | "OK" | "TIME_LIMIT_EXCEEDED"
          | "MEMORY_LIMIT_EXCEEDED" | "RUNTIME_ERROR" | "SYSTEM_ERROR" | "SANDBOX_NOT_READY",
  "exitCode": 0,
  "elapsedMs": 123,
  "heapPeakMb": 45,
  "rssPeakMb": 78,
  "stdoutHash": "sha256:...",
  "stdoutTruncated": false,
  "stdoutTail": "最后 2 KB",
  "stderrTail": "最后 2 KB",
  "reasonCode": "NONE" | "OUTPUT_LIMIT" | "OOM" | "JVM_OOM" | "NON_ZERO_EXIT" | "NO_MAIN" | "COMPILE_TIMEOUT" | "NETWORK_BLOCKED",
  "diagnostics": ["Main.java:12: error: ';' expected"]
}
```

- `status` 与判题总体状态不是同一套枚举：调用方负责把 `OK`/`COMPILE_ERROR`/超时等映射为提交状态（见 [specs/judge.md](../specs/judge.md)）。
- `heapPeakMb`、`rssPeakMb` 取不到时返回 `null`，并置 `reasonCode` 附带 `METRIC_UNAVAILABLE`，不得填 0（FR-J-06.5）。容器后端的 `rssPeakMb` 恒为 `null`（容器退出后 cgroup 不可读）。

## 5　边界（不做什么）

1. 不判断输出是否正确（由校验器负责），不做精确匹配或浮点容差。
2. 不读写业务数据库，不推送事件，不修改提交状态。
3. 不重试学生代码；只有 `SYSTEM_ERROR` 由上游队列决定是否重试。
4. 不解析题面、不管理题目包、不生成测试数据。
5. 不执行非 Java 代码，不执行带 `package` 的多文件工程（本轮单文件）。
6. **禁网为硬阻断（Q-05）**：默认在 Docker 容器内运行，`--network none` 由内核网络命名空间阻断；启动前校验 Docker 守护进程与镜像，缺失则拒绝执行。回退的进程后端按独立 JRE 的 `java.exe` 路径配置 Windows 防火墙规则并校验。不得把“未配置隔离”当成已隔离。
7. 不为“教师代码”放宽任何限制（FR-T-08.6）。

## 6　失败处理

| 情况 | 输出 | 重试 | 上游动作 |
| --- | --- | --- | --- |
| `javac` 失败 | `COMPILE_ERROR` + `diagnostics`（截取前 50 行） | 否 | 提交置 `COMPILE_ERROR` |
| 编译超过 10 秒 | `COMPILE_ERROR` + `COMPILE_TIMEOUT` | 否 | 提交置 `COMPILE_ERROR` |
| 运行超时 | `TIME_LIMIT_EXCEEDED`，先杀进程树再回报 | 否 | 提交置超时，继续下一份 |
| RSS 超限或 JVM OOM | `MEMORY_LIMIT_EXCEEDED` / `RUNTIME_ERROR`+`JVM_OOM` | 否 | 仅 RSS 判超限；堆峰值只计量（Q-06） |
| 出站连接被隔离阻断 | 运行继续或按异常返回，`reasonCode=NETWORK_BLOCKED` | 否 | 记录 `NETWORK_BLOCKED`，不视为学生代码错误 |
| Docker/镜像（容器后端）或防火墙规则/独立 JRE（进程后端）缺失 | `SANDBOX_NOT_READY` | 否 | 拒绝执行，提交置 `SYSTEM_ERROR`，记录 `SANDBOX_NOT_READY`，交运维 |
| 输出超限 | 截断输出，`RUNTIME_ERROR` + `OUTPUT_LIMIT` | 否 | 记录原因码，不新增终态 |
| 非零退出/未捕获异常 | `RUNTIME_ERROR` + `stderrTail` | 否 | 逐用例结果记 `FAILED` |
| 无法创建临时目录、无法杀进程、沙箱自身异常 | `SYSTEM_ERROR` | 上游最多 2 次 | 保留现场，交 FR-O-03 恢复与重放 |
| 执行结束 | 无论成败 | — | **必须**清理临时工作目录并校验无残留进程 |

## 7　验收要点

- 六类判题结果可复现（通过、答案错误、编译错误、超时、内存超限、运行异常），另加输出超限。
- 对抗用例集齐全：死循环、疯狂输出、创建线程、创建子进程、写工作目录之外、尝试联网（须被阻断并记录 `NETWORK_BLOCKED`）、读取敏感文件。
- 部署前置条件：Docker Desktop（WSL2）已启动且 `eclipse-temurin:17-jdk` 镜像存在；回退到进程后端时才需要独立 JRE 与防火墙规则（需管理员权限）。缺失时启动校验必须报 `SANDBOX_NOT_READY`。
- 每次执行在日志中可见 `taskId`、`stage`、`elapsedMs`、`rssPeakMb`、`reasonCode`（字段见 [ops-log.md](ops-log.md)）。

---

## 8 S4 落地实现（2026-12-04，D-007 容器后端为默认）

### 8.1 后端选择

- `judge/sandbox/Sandbox` 为统一接口；`SandboxFactory` 按 `OJS_JUDGE_BACKEND` 选择实现：
  - `container`（默认）：`ContainerSandbox`
  - `process`（回退）：`ProcessSandbox`
- `JudgeEngine`、`CheckerFactory` 只依赖接口；切换后端不改代码。

### 8.2 容器后端（默认）

- 编译与运行都在 `eclipse-temurin:17-jdk` 容器内完成；镜像与 Docker 命令可配置。
- 就绪校验：`docker version` 与 `docker image inspect <image>`，缓存 60 秒；失败 -> `SANDBOX_NOT_READY`。
- 单用例命令：

```text
docker run --name ojs-run-<taskId>-<seq> --network none \
  --memory <limit+overhead>m --memory-swap <limit+overhead>m \
  --pids-limit <pids> --cpus 1 --read-only --tmpfs /tmp:rw,size=64m \
  -v <work>:/work:ro -v <logs>:/logs:rw -w /tmp -i <image> \
  java -Xms8m -Xmx<limit>m -Xss1m -Xlog:gc:file=/logs/gc.log:uptime \
       -Dfile.encoding=UTF-8 -cp /work/classes Main
```

- 编译时 `/work` 读写挂载，`javac -proc:none -encoding UTF-8 -d /work/classes /work/src/Main.java`。
- 判定：容器退出码；`State.OOMKilled` 或 stderr `java.lang.OutOfMemoryError` -> `MEMORY_LIMIT_EXCEEDED`；
  `--pids-limit` 超限（`Resource temporarily unavailable` / `error=11` / `unable to create native thread`）-> `PROCESS_LIMIT`；
  `Network is unreachable` 等 -> `NETWORK_BLOCKED`。
- 计时：宿主超时 = 时限 + `OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS`；对外耗时取容器 `StartedAt`→`FinishedAt`。
- 结束：`docker inspect` 后无条件 `docker rm -f`；超时用 `docker kill`。
- 堆峰值取挂载出来的 GC 日志；`rssPeakMb` 为 `null`。

### 8.3 进程后端（回退）

- 用宿主 JDK 的 `jlink` 生成 `%USERPROFILE%\.ojsystem\sandbox-jre`，安装脚本
  [scripts/sandbox-setup.ps1](../scripts/sandbox-setup.ps1) 需管理员权限。
- 学生代码用该副本的 `bin\java.exe` 运行；编译用宿主 `javac.exe`。
- 防火墙规则 `OJS-SANDBOX-OUTBOUND`（出站、Block、Profile=Any，`Program` 指向沙箱 `java.exe`），
  `SandboxReadiness` 通过 PowerShell 校验；结果缓存 60 秒。
- 运行参数：`-Xmx<2×limit>m -Xss1m -Xlog:gc:file=../tmp/gc.log:uptime -Djava.io.tmpdir=<tmp>`，
  工作目录 `run` 用 `icacls` 拒绝写入（best-effort），环境变量清空。
- 每 200 ms `tasklist` 采样 RSS、每 100 ms 统计后代进程数；超限杀进程树。
- 结束顺序：杀后代 -> 杀主进程 -> 移除 ACL -> 删除用例目录（重试 3 次）。

### 8.4 已知局限

1. 容器后端 `rssPeakMb` 为 `null`；内存超限由 OOMKilled 与堆 OOM 判定。
2. 每用例一次容器启动（约 150–350 ms），已由启动容忍吸收，不影响学生用时口径。
3. `--pids-limit` 同时统计线程与进程，线程密集程序可能先触发 `PROCESS_LIMIT`。
4. 运行依赖 Docker Desktop / WSL2；离线部署需预导入镜像。
5. 进程后端仍保留原局限（同账户越界读写、采样粒度、非硬上限），仅在回退时使用。

