# S4 判题沙箱与对抗测试报告

- 日期：2026-12-04（Docker 容器后端）
- 对应规格：[specs/s4/spec.md](../specs/s4/spec.md)、[skills/judge-sandbox.md](../skills/judge-sandbox.md)、[docs/decisions.md](decisions.md) D-007
- 授权：项目负责人已授权执行全部对抗测试（死循环、疯狂输出、开线程、子进程、联网、越界写、读敏感文件）

本报告记录 S4 六类判题结果的实测数据、对抗用例结果、残留检查与已知局限。所有数字来自本机实际执行，不是估算。

---

## 1 测试环境

| 项目 | 实测值 |
| --- | --- |
| 操作系统 | Windows 11 家庭中文版 10.0.26300 |
| 容器运行时 | Docker Desktop 4.101.0 / engine 29.10.1，WSL2 后端，数据目录 `D:\Docker\wsl` |
| 判题镜像 | `eclipse-temurin:17-jdk`（JDK 17 完整 JDK，含 `javac`） |
| 宿主 JDK | Oracle JDK 21.0.3+7-LTS-152（编译目标 `--release 17`） |
| Maven | 3.9.15 |
| MySQL | 8.0.45（Windows 服务 `MySQL80`） |

判题参数（默认值，可由环境变量或题目版本覆盖）：

| 参数 | 值 |
| --- | --- |
| 并发 | 2 |
| 单用例超时 | 1000 ms |
| 内存上限 | 256 MB |
| 容器内存 | 题目上限 + `OJS_JUDGE_CONTAINER_OVERHEAD_MB`（默认 128）MB |
| JVM 堆上限 `-Xmx` | 题目内存上限 |
| stdout / stderr 上限 | 1 MB / 64 KB |
| 编译超时 | 10 s |
| 容器 pids 上限 | 64（线程与进程共同计数） |
| 宿主计时容忍 | 超时 + `OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS`（默认 2000 ms） |

---

## 2 沙箱准备与校验

```powershell
docker pull eclipse-temurin:17-jdk
docker run --rm hello-world
```

`SandboxReadiness.check()` 在容器后端校验两项，任一缺失返回 `SANDBOX_NOT_READY`，不启动任何学生容器：

1. `docker version --format {{.Server.Version}}` 成功（守护进程可用）；
2. `docker image inspect <image>` 成功（判题镜像存在）。

进程后端（`OJS_JUDGE_BACKEND=process`）仍沿用原校验：独立 JRE、宿主 `javac`、Windows 防火墙规则。

单用例容器参数：

```
docker run --name ojs-run-<taskId>-<seq> \
  --network none --memory <limit+overhead>m --memory-swap <limit+overhead>m \
  --pids-limit 64 --cpus 1 --read-only --tmpfs /tmp:rw,size=64m \
  -v <workRoot>:/work:ro -v <logs>:/logs:rw -w /tmp -i \
  eclipse-temurin:17-jdk java -Xms8m -Xmx<limit>m -Xss1m -cp /work/classes Main
```

---

## 3 复现命令

```powershell
$env:MYSQL_PASSWORD=[Environment]::GetEnvironmentVariable('MYSQL_PASSWORD','User')

# 默认容器后端；沙箱就绪时 JudgeIT / JudgeAdversarialIT 实际执行，不会跳过
mvn -pl server -am test

# 只跑六类结果
mvn -pl server -am "-Dtest=JudgeIT" "-Dsurefire.failIfNoSpecifiedTests=false" test

# 只跑对抗用例
mvn -pl server -am "-Dtest=JudgeAdversarialIT" "-Dsurefire.failIfNoSpecifiedTests=false" test

# 回退到进程后端
$env:OJS_JUDGE_BACKEND="process"; mvn -pl server -am test
```

---

## 4 六类判题结果实测（JudgeIT，8 个用例全部通过）

| 类型 | 用例方法 | 实测状态 / 原因码 | 实测耗时与指标 |
| --- | --- | --- | --- |
| 通过 | `acceptedWhenAllCasesPass` | `ACCEPTED`，2/2 用例 PASSED | 126 ms / 136 ms（容器运行区间） |
| 答案错误 | `wrongAnswerStillRunsEveryCase` | `WRONG_ANSWER`，0/2，仍写入 2 条用例结果（Q-13） | — |
| 编译错误 | `compileErrorReturnsDiagnosticsAndNoCaseRows` | `COMPILE_ERROR`，`error_code` 存首条诊断（`/work/src/Main.java:2: error: ';' expected`），无 `case_result` 行 | — |
| 超时 | `infiniteLoopTimesOut` | `TIME_LIMIT_EXCEEDED` | 2940 ms（上限 1000 ms + 2000 ms 启动容忍），容器 exit=137 |
| 内存超限 | `memoryHogHitsRssLimit` | `MEMORY_LIMIT_EXCEEDED` | 堆峰值 61 MB（上限 64 MB），JVM `OutOfMemoryError`，1511 ms |
| 运行异常 | `missingMainIsRuntimeErrorNotWrongAnswer` | `RUNTIME_ERROR` / `NO_MAIN` | 180 ms |
| 输出超限 | `endlessOutputIsTruncated` | `RUNTIME_ERROR` / `OUTPUT_LIMIT` | 307 ms，容器 exit=137 |
| 浮点校验 | `floatToleranceCheckerAcceptsCloseValueAndRejectsFarValue` | `WRONG_ANSWER`，用例 1 PASSED、用例 2 FAILED | — |

结论：六类结果与输出超限均可稳定复现。MLE 的判定口径是“JVM 堆达到题目上限（`OutOfMemoryError`）或容器被 OOMKilled”；对外耗时取容器 `StartedAt`→`FinishedAt`，不把容器启动开销算进学生用时。

---

## 5 对抗测试结果（JudgeAdversarialIT，4 个用例全部通过）

| 对抗场景 | 学生程序行为 | 实测结果 |
| --- | --- | --- |
| 联网 | `new Socket().connect(8.8.8.8:80)` | `RUNTIME_ERROR` / `NETWORK_BLOCKED`，150 ms；stderr `java.net.SocketException: Network is unreachable` |
| 越界写文件 | 向 `user.home`（容器内 `/root`）写 `oj-sandbox-escape-probe.txt` 后删除 | 写入被只读根文件系统拒绝，异常被忽略；判题完成 `ACCEPTED`，154 ms；宿主无探针文件 |
| 开 200 个线程 | 200 线程各 sleep 200 ms 后 join | 线程创建触发 pids 限额：`RUNTIME_ERROR` / `PROCESS_LIMIT`，358 ms；随后一次普通提交仍 `ACCEPTED`（164 ms） |
| 子进程炸弹 | 循环启动 100 个 `sleep 60` 并 `waitFor` | `RUNTIME_ERROR` / `PROCESS_LIMIT`，1064 ms；stderr `error=11, Resource temporarily unavailable` |

补充说明：

- 联网阻断由内核网络命名空间生效（`--network none`），不依赖防火墙规则或代码层拦截，`Socket` 直连同样被阻断。
- 容器 pids 限额同时统计线程与进程；JVM 基线约 20–40 个线程，因此默认 64，不能沿用进程后端的 8。超限时 `ProcessBuilder.start` 返回 `EAGAIN`、`Thread.start` 报 `unable to create native thread`，两者都归类为 `PROCESS_LIMIT`。
- 根文件系统只读，容器内唯一可写位置是 `tmpfs` 的 `/tmp`；工作目录只读挂载，越界写与读宿主敏感文件的能力被内核隔离消除（相较 D-006 的残留风险 1、2）。

---

## 6 残留检查

对抗与六类用例执行完成后立即检查：

| 检查项 | 结果 |
| --- | --- |
| 残留判题容器（`docker ps -a --filter name=ojs-`） | 无；每个用例结束（含超时、异常路径）都执行 `docker rm -f` |
| 残留判题临时目录 `%TEMP%\oj-judge-*` | 无 |
| 宿主用户目录越界写探针文件 | 不存在；写入发生在容器只读根文件系统，被拒绝 |

---

## 7 全量回归

```
mvn -pl server -am test
common: 11 passed
server: 75 passed（JudgeIT 8、JudgeAdversarialIT 4、JudgeQueueIT 4、JudgeApiIT 4、
                 JudgeStateMachineTest 4、CheckersTest 2、SubmissionServiceTest 7 等）
BUILD SUCCESS
```

默认 `OJS_JUDGE_BACKEND=container` 时，`JudgeIT` 与 `JudgeAdversarialIT` 实际执行（`Assumptions` 未跳过）；容器后端全绿。

---

## 8 已知局限（如实记录）

1. **RSS 不可得**：容器退出后 cgroup 统计不可再读，`rss_peak_mb` 记为 NULL；MLE 由 OOMKilled 与堆 OOM 判定，堆峰值仍从 GC 日志解析。
2. **每用例一次容器启动**：固定开销约 150–350 ms，用宿主计时容忍吸收；学生用时按容器运行区间计算，不影响 TLE 判定口径。
3. **pids 限额含线程**：线程密集但与内存无关的程序可能先触发 `PROCESS_LIMIT`；这是 cgroup pids 的语义，已在文档与测试中明确。
4. **运行依赖 Docker Desktop / WSL2**：守护进程未启动时判题拒绝执行（`SANDBOX_NOT_READY`）；离线部署需预导入镜像。
5. **编译诊断只存首条**：`judge_record.error_code` 存截断后的首条诊断，完整诊断仅写服务端日志（未改表结构）。
6. **容器安全基线**：使用 Docker 默认 seccomp/AppArmor 与只读根文件系统；未额外启用 `--cap-drop ALL`、用户命名空间重映射等强化项，后续可按需追加。
