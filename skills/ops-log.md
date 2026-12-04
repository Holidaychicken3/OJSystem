# 技能：运维日志（ops-log）

## 1　责任

为服务端所有模块提供统一的结构化日志能力：固定字段、可解析、可按提交编号串起一次完整判题，并支持健康检查与故障恢复的现场留存。**它是排障入口，不是监控系统。**

## 2　调用方与触发时机

| 调用方 | 时机 | 事件示例 |
| --- | --- | --- |
| 提交入队 | 提交创建 | `SUBMIT_ENQUEUED` |
| 判题状态机 | 每次状态流转 | `JUDGE_STATE_CHANGED` |
| 沙箱 | 编译、每个用例执行结束 | `COMPILE_FINISHED`、`CASE_FINISHED`、`NETWORK_BLOCKED`、`SANDBOX_NOT_READY` |
| 判题汇总 | 一次判题结束 | `JUDGE_FINISHED` |
| 出题服务 | 检查、固化、发布、审批 | `PROBLEM_CHECK`、`PROBLEM_PUBLISHED`、`APPROVAL_RECORDED` |
| 分析服务 | 学生分析任务结束 | `ANALYSIS_FINISHED` |
| 分析服务 | 教师手动触发教学错误类型总结 | `AI_SUMMARY_STARTED`、`AI_SUMMARY_FINISHED` |
| 队列 / 守护 | 队列变化、崩溃与恢复 | `QUEUE_CHANGED`、`JUDGE_CRASHED`、`JUDGE_RESTARTED`、`WORKER_STARTED`、`WORKER_STOPPED` |
| 管理操作 | 登录、配置变更、用户维护 | `LOGIN_SUCCEEDED`、`CONFIG_CHANGED`、`USER_CREATED` |

## 3　输入契约

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| `event` | string | 是 | 大写下划线事件名，取值受控（新增需登记到本节） |
| `level` | enum | 是 | `INFO` / `WARN` / `ERROR` |
| `submissionId` | string | 判题链路必填 | 串联键 |
| `problemId` / `problemVersion` | string | 判题与出题必填 | 版本必须记录 |
| `caseId` | int | 用例级事件必填 | 用例编号 |
| `phase` | enum | 判题链路必填 | `QUEUE` / `COMPILE` / `RUN` / `CHECK` / `SUMMARY` |
| `elapsedMs` | int | 有耗时的阶段必填 | 非负 |
| `heapPeakMb` / `rssPeakMb` | int | 用例级事件必填 | 取不到填 `null` |
| `errorCode` | string | 异常时必填 | 与规格中的错误码一致 |
| `queueSize` | int | 队列变化时必填 | 变化后的长度 |
| `userId` | string | 涉及用户时必填 | 内部编号，禁止姓名/学号原文 |
| `workerId` | string | 判题与沙箱事件必填 | 独立判题进程标识（Q-07），用于定位崩溃或沙箱未就绪的节点 |
| `modelId` | string | AI 总结/分析事件必填 | 模型标识，不含 prompt 全文 |

## 4　输出契约

一行一条 JSON（或固定 `key=value`，二者择一后不得混用），至少包含：

```text
{"ts":"2026-11-21T10:00:00.123+08:00","level":"INFO","event":"CASE_FINISHED",
 "submissionId":"S-1001","problemId":"P-7","problemVersion":"v3","caseId":4,
 "phase":"RUN","status":"PASSED","elapsedMs":37,"heapPeakMb":42,"rssPeakMb":68,
 "errorCode":"NONE","traceId":"..."}
```

派生能力：

1. **按提交编号追踪**：`grep '"submissionId":"S-1001"'` 即可得到入队、编译、逐用例、汇总的完整时间线（FR-O-02.1/02.2）。
2. **按阶段统计**：从 `CASE_FINISHED` 聚合平均耗时、内存峰值。
3. **队列观察**：`QUEUE_CHANGED` 含 `queueSize`，可画出积压曲线。
4. **恢复核查**：`JUDGE_CRASHED` → `JUDGE_RESTARTED` → 重放提交清单，用于 FR-O-03.6。
5. **AI 总结可追溯**：教师触发后由 `AI_SUMMARY_STARTED` → `AI_SUMMARY_FINISHED` 成对出现，记录 `problemId`、`problemVersion`、提交数量、成功/失败数与 `modelId`，用于核对“未点击不调用模型”。

### 4.1　关键事件必填字段

| 事件 | 额外必填 |
| --- | --- |
| `SANDBOX_NOT_READY` | `workerId`、`errorCode`（如 `FIREWALL_RULE_MISSING`、`JRE_COPY_MISSING`） |
| `NETWORK_BLOCKED` | `submissionId`、`caseId`、`workerId`、`reasonCode=NETWORK_BLOCKED` |
| `AI_SUMMARY_STARTED/FINISHED` | `problemId`、`problemVersion`、`modelId`、提交数、成功数、失败数 |
| `JUDGE_CRASHED` / `JUDGE_RESTARTED` | `workerId`、重放提交数 |

## 5　边界（不做什么）

1. 不记录明文密码、会话令牌、密钥、数据库连接串。
2. 不记录学生姓名、学号、邮箱、IP 原文；用户一律用内部 `userId`。
3. 不记录隐藏用例的输入与期望输出全文；只记录用例编号、哈希、状态。
4. 不记录学生源码全文（可按配置记录 SHA-256 与长度）；异常诊断只截取必要片段。
5. 不做日志远程集中采集、不做可视化面板（非目标 N13）。
6. 不承担告警推送与值班通知（FR-O-04 为 C 级，本轮不实现）。
7. 不改业务数据、不触发重试；日志失败不能改变判题结论。

## 6　失败处理

| 情况 | 处理 |
| --- | --- |
| 日志初始化失败（目录不可写、配置错误） | 启动失败并打印明确错误，**不得静默降级为无日志运行** |
| 磁盘写满 / 超过总大小上限 | 按滚动策略删除最旧文件；删除前写一条 `LOG_RETENTION_DROP` 记录删除范围 |
| 单条日志序列化失败（字段含非法字符） | 转义后输出；仍失败则写 `LOG_SERIALIZE_FAILED` 与事件名，不抛异常中断业务 |
| 时钟回拨或漂移 | 记录 `CLOCK_SKEW`（检测到的时间差），排序以 `ts` + 自增序号为准 |
| 日志字段缺失（调用方漏传） | 输出 `"fieldMissing":["caseId"]`，计入 `WARN`，便于修正埋点 |
| 日志保留不足 7 天 | 视为配置缺陷，按 NFR-PERF-09 修复配置；Q-10 已确认以**配置核查**验收（`maxHistory` ≥ 7 + 总大小上限 + 按天滚动），不以“开发期没跑够 7 天”为由跳过 |

## 7　验收要点

- 一次完整判题的日志可只凭 `submissionId` 还原，字段齐全（FR-O-02.1）。
- 健康检查与日志配合可区分 `judge` / `db` / `queue` 三类故障（NFR-REL-07.1）。
- 日志中不存在个人信息与隐藏数据（NFR-SEC-06、FR-O-02.5）。
- 轮转与保留配置可在配置文件中直接核对（NFR-PERF-09.1，Q-10 配置核查口径）。
- `SANDBOX_NOT_READY` 与 `NETWORK_BLOCKED` 可被检索，用于证明硬阻断生效（Q-05）。
