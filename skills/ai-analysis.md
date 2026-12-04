# 技能：AI 分析（ai-analysis）

## 1　责任

在学生主动触发后，把题面、代码与判题结果组装为受控上下文，调用大模型，校验并缓存“缺陷定位与修改建议”。**它不参与判题，不改变判题结果，也不提供标准答案。**

## 2　调用方与触发时机

| 调用方 | 时机 | 用途 |
| --- | --- | --- |
| 学生端分析入口 | 学生点击“查看 AI 分析” | 创建分析任务 |
| 分析队列 worker | 任务出队 | 执行一次模型调用 |
| 缓存层 | 任务创建前 | 命中则直接返回 |

禁止由判题流程、定时任务、页面加载自动触发（FR-A-01）。

## 3　输入契约

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `submissionId` | string | 是 | 提交编号，作为缓存键一部分 |
| `codeHash` | string | 是 | 源码 SHA-256，缓存键另一部分 |
| `problemVersionId` | string | 是 | 用于组装题面与限制 |
| `problemStatement` | string | 是 | 截断至 4000 字符 |
| `sourceCode` | string | 是 | ≤ 64 KB；超限截断并标注 |
| `verdict` | enum | 是 | 判题总体状态（不接受 `ACCEPTED`） |
| `caseSummary` | list | 是 | 仅用例编号、状态、耗时、内存、`reasonCode`；**不含**输入与期望输出 |
| `compileDiagnostics` | list | 否 | 编译失败时提供（前 20 条） |
| `runtimeException` | string | 否 | 异常类型与首行栈 |
| `model` | object | 是 | `endpoint`、`name`、`timeoutMs`（默认 60000）、`maxRetries`（默认 1） |

## 4　输出契约

```text
{
  "status": "SUCCEEDED" | "FAILED" | "TIMEOUT" | "NOT_APPLICABLE",
  "parseStatus": "OK" | "DEGRADED_TEXT" | "FAILED",
  "defects": [
    {"lineStart": 12, "lineEnd": 12,
     "type": "NULL_POINTER",
     "reason": "未判空即调用方法",
     "suggestion": "先判断引用是否为 null，或使用 Optional"}
  ],
  "summary": "一句话概述",
  "rawText": "降级时保留原文",
  "modelId": "provider/model",
  "elapsedMs": 4200,
  "cached": false,
  "errorCode": "NONE" | "MODEL_TIMEOUT" | "MODEL_UNAVAILABLE" | "PARSE_FAILED" | "EMPTY_RESULT" | "LEAK_BLOCKED"
}
```

约束：

- `defects[].type` 必须属于固定枚举（见 [specs/ai-analysis.md](../specs/ai-analysis.md) FR-A-04.2）。
- `lineStart`/`lineEnd` 必须落在源码行数范围内；越界项整条丢弃并计入 `parseStatus=DEGRADED_TEXT`。
- `parseStatus=DEGRADED_TEXT` 时 `defects` 为空，`rawText` 必填。

## 5　边界（不做什么）

1. 不自动触发，不在判题链路内调用，不阻塞判题。
2. 不发送姓名、学号、班级、邮箱、IP；不发送隐藏用例输入与期望输出（NFR-SEC-06）。
3. 不输出完整正确解法；示例片段不超过 5 行（评审项）。
4. 不修改学生代码，不写回提交记录，不改变判题状态。
5. 不保证结论正确；界面必须让用户知道这是 AI 建议。
6. 不做无限重试；自动重试 ≤ 1 次，之后等学生手动触发。
7. 本轮不采集“有用/无用”反馈（Q-01），不提供教师复核界面。
8. 不做多轮对话、不做追问、不保留会话历史。

## 6　失败处理

| 情况 | 输出 | 上游动作 |
| --- | --- | --- |
| 命中缓存 | `status=SUCCEEDED`、`cached=true` | 直接展示，不调用模型 |
| 模型 60 秒无响应 | `TIMEOUT` + `MODEL_TIMEOUT` | 提示“分析超时，可稍后重试”；判题不受影响 |
| 连接失败 / 5xx / 401 | `FAILED` + `MODEL_UNAVAILABLE` | 自动重试 1 次，仍失败则提示不可用 |
| 返回非 JSON 或缺字段 | `SUCCEEDED` + `parseStatus=DEGRADED_TEXT` | 展示纯文本并标注“仅供参考” |
| 返回空内容 | `FAILED` + `EMPTY_RESULT` | 提示无结果，可重试 |
| 输出含期望输出原文或完整题解 | 丢弃该结果，`LEAK_BLOCKED` | 展示“结果不可用”，记录审计 |
| 缓存写入失败 | 返回本次结果 | 记错误日志，不影响展示 |
| 提交为 `ACCEPTED` | `NOT_APPLICABLE` | 界面不展示入口 |

所有失败均写结构化日志：`submissionId`、`errorCode`、`elapsedMs`、`modelId`，不含个人信息与源码全文。

---

## 7　模式 B：教学错误类型总结（FR-L-06，教师手动）

来源 Q-14：错误类型由 AI 总结，**教师手动触发**。用于教师备课，不改变 FR-L-03 的失败率与队列归属。

| 项 | 内容 |
| --- | --- |
| 触发 | 教师点击“生成讲题分析”；**不自动**，不随队列加载触发 |
| 调用方 | 教师端讲题队列（FR-T-14 展示、FR-L-03 供数） |
| 权限 | 仅教师（本人题目）与管理员；学生 403 |

**输入**

| 字段 | 必填 | 约束 |
| --- | --- | --- |
| `problemVersionId` | 是 | 题目版本，缓存键第一部分 |
| `submissionIds` | 是 | 只允许该版本下 `WRONG_ANSWER` / `TIME_LIMIT_EXCEEDED` / `MEMORY_LIMIT_EXCEEDED` 的提交 |
| `statementSummary` | 是 | 题面摘要（截断 2000 字符），不含隐藏用例 |
| 每项提交 | 是 | `submissionId`、`codeHash`、源码（≤64 KB）、判题状态、失败用例摘要（编号/状态/耗时/内存/原因码） |

**输出**

```text
{
  "status": "SUCCEEDED" | "PARTIAL" | "FAILED",
  "items": [
    {"submissionId": "...", "type": "NULL_POINTER", "reason": "一句话说明", "evidenceLines": [12, 13], "status": "OK"}
  ],
  "cached": false,
  "errorCode": "NONE" | "MODEL_TIMEOUT" | "MODEL_UNAVAILABLE" | "PARSE_FAILED"
}
```

- `type` 取值与 FR-A-04.2 枚举一致；无法判定时标 `UNKNOWN` 并在 `reason` 说明。
- `evidenceLines` 必须落在该提交源码行数范围内。
- 只输出类型、说明与证据行号，**不输出完整正确解法、不输出隐藏用例输入与期望输出**。

**缓存**：键 = `题目版本 + 提交编号 + 代码哈希`；命中不再调用模型。批量中部分失败只重试失败项。

**边界**

1. 仅教师触发，不自动、不定时、不随页面加载。
2. 发送上下文不含学生姓名、学号、班级、邮箱（NFR-SEC-06）。
3. 结果只用于展示，不写回判题记录、不改变 FR-L-03 的失败学生数与失败率。
4. 不做逐句讲解、不做多轮对话、不生成题解。

**失败处理**

| 情况 | 输出 | 上游动作 |
| --- | --- | --- |
| 批量部分超时/失败 | `PARTIAL`，失败项 `status=FAILED` | 展示已完成部分，“重试失败项” |
| 全部失败 | `FAILED` + 对应 `errorCode` | 提示稍后重试，不影响队列与统计 |
| 返回结构不合法 | 该条丢弃并标记 `UNKNOWN` | 记录 `PARSE_FAILED`，不阻塞其余条目 |
| 输出泄露隐藏数据或完整题解 | 丢弃该条，记审计 | 标记“结果不可用” |
| 学生调用 | 403 | 无模型调用 |
