# S4 验证检查清单（checklist）

- 对应规格：[spec.md](spec.md)
- 更新日期：2026-12-04

## 构建与回归

- [x] `mvn -q -DskipTests compile` 成功（S4 主代码）
- [x] `mvn -q -DskipTests test-compile` 成功（S4 测试）
- [x] `mvn clean test` 成功：common 11 + server 75 + client 4，沙箱就绪后沙箱用例实际执行（未跳过）
- [x] `JudgeStateMachineTest` 全部合法/非法流转通过
- [x] `CheckersTest` 精确匹配与浮点容差通过
- [x] `SubmissionServiceTest` 空码/超限/package/重复/查询通过
- [x] `JudgeQueueIT` FIFO、并发领取、重置、条件更新通过
- [x] `JudgeApiIT` 提交/查询/401/404/409 通过

## 沙箱环境

- [x] 默认容器后端：Docker Desktop 4.101.0 / engine 29.10.1（WSL2），镜像 `eclipse-temurin:17-jdk` 已存在
- [x] `SandboxReadiness.check()` 在容器后端校验 `docker version` 与镜像，返回 `SANDBOX_READY`（否则 JudgeIT 会被 `Assumptions` 跳过）
- [x] 回退进程后端仍可用：jlink 独立运行时 `%USERPROFILE%\.ojsystem\sandbox-jre`、防火墙规则 `OJS-SANDBOX-OUTBOUND`

## 实际执行

- [x] `JudgeIT`（容器后端）：AC / WA / CE / TLE / MLE / RE / OUTPUT_LIMIT / NO_MAIN / 浮点（8 个用例通过）
- [x] `JudgeAdversarialIT`（容器后端）：联网 `NETWORK_BLOCKED`、越界写、200 线程 `PROCESS_LIMIT`、子进程 `PROCESS_LIMIT`（4 个用例通过）
- [x] server 全量 75 个用例在 `OJS_JUDGE_BACKEND=container` 下通过
- [x] 结束后无残留容器（`docker ps -a --filter name=ojs-` 为空）
- [x] 判题临时目录已清理（无 `%TEMP%\oj-judge-*`）
- [x] 对抗测试记录写入 [docs/sandbox-adversarial-report.md](../docs/sandbox-adversarial-report.md)
