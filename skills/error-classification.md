# 技能：错误分层（error-classification）

## 1　责任

把一次判题的信号（总体状态、编译诊断、异常类型、逐用例通过情况、耗时与内存）映射为**唯一的一级错误分类**。

Q-14 已确认（2026-11-21）：本技能只产出**单条提交的标签**，用于学生自查清单、错误分布统计与人工抽检；**不直接决定讲题队列**。讲题队列由 [specs/teaching-analysis.md](../specs/teaching-analysis.md) FR-L-03 按“学生级失败率（仅 WA/TLE/MLE）”计算。错误类型的语义总结由教师手动触发的 [ai-analysis.md](ai-analysis.md)「教学错误类型总结」完成，不属于本技能。

## 2　调用方与触发时机

| 调用方 | 时机 | 用途 |
| --- | --- | --- |
| 判题状态机 | 提交进入终态后 | 生成分类结果并落库 |
| 教学分析聚合 | 按题目/知识点/班级统计时 | 汇总分类分布 |
| 讲题队列（FR-L-03） | 教师端查询时 | 仅作为明细标签；队列归属由**学生级失败率**计算，不由单条分类决定 |

## 3　输入契约

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `submissionId` | string | 是 | 幂等标识 |
| `verdict` | enum | 是 | 12 个总体状态之一 |
| `caseResults` | list | 是 | `caseId`、`status`（`PASSED`/`FAILED`/`NOT_RUN`）、`timeMs`、`rssPeakMb`、`reasonCode` |
| `totalCases` | int | 是 | 1..50 |
| `compileDiagnostics` | list | 否 | 行号 + 消息 |
| `runtimeException` | string | 否 | 异常全限定名，如 `java.lang.NullPointerException` |
| `thresholds` | object | 是 | `massFailRatio`（默认 0.6）、`timeoutRatio`（默认 0.2）、`caseTimeoutMs` |

`caseResults` 为空或字段缺失时，不得推断，按 `UNKNOWN` 处理。

## 4　输出契约

```text
{
  "submissionId": "...",
  "level": "BASIC" | "ESSENTIAL" | "UNKNOWN",
  "category": "COMPILE_ERROR" | "SYNTAX" | "NULL_POINTER" | "INDEX_OUT_OF_BOUNDS"
            | "ARITHMETIC" | "RUNTIME_OTHER" | "FORMAT" | "BOUNDARY"
            | "PARTIAL_FAIL" | "MASS_FAIL" | "TIMEOUT" | "MEMORY" | "UNKNOWN",
  "target": "SELF_CHECK" | "OBSERVE" | "MANUAL",
  "ruleId": "R-03",
  "reason": "通过率 3/10 低于 0.6",
  "metrics": {"passRate": 0.3, "timeoutCases": 0, "failedCases": 7}
}
```

- `target` 与 `category` 的对应关系见下表，二者不允许组合出表外结果。`OBSERVE` 只表示“进入观察/候选标签”，**不等于**进入讲题队列。

| category | level | target |
| --- | --- | --- |
| `COMPILE_ERROR` / `SYNTAX` | BASIC | SELF_CHECK |
| `NULL_POINTER` / `INDEX_OUT_OF_BOUNDS` / `ARITHMETIC` / `RUNTIME_OTHER` | BASIC | SELF_CHECK |
| `FORMAT` / `BOUNDARY` / `PARTIAL_FAIL` | BASIC | SELF_CHECK |
| `MASS_FAIL` / `TIMEOUT` / `MEMORY` | ESSENTIAL | OBSERVE（候选标签，不单独决定讲解） |
| `UNKNOWN` | UNKNOWN | MANUAL |

## 5　边界（不做什么）

1. 不改判题结果、不改提交状态、不改逐用例数据。
2. 不做二级或三级细分（本轮只做一级分类，FR-L-01）；不做知识点归因。
3. 不评价代码质量、不生成修改建议（那是 [ai-analysis.md](ai-analysis.md) 的职责）。
4. 不把基础错误推入讲题队列，也不把本质问题推给学生自查清单。
5. **不直接决定讲题队列**：单条 WA/TLE/MLE 只作为明细与观察标签；是否建议讲解由 FR-L-03 的学生级失败率（≥30%）判定，编译错误与运行异常不计入失败率。
6. 不做 AI 语义总结：错误类型的自然语言归纳由教师手动触发的 AI 总结能力完成（[ai-analysis.md](ai-analysis.md)），本技能只输出枚举标签。
7. 不做跨提交的语义聚类，只做单条分类 + 上层聚合。
8. 规则表版本化：修改阈值或规则必须升版本号并同步 [specs/teaching-analysis.md](../specs/teaching-analysis.md)，历史结果按当时规则版本解释。

## 6　失败处理

| 情况 | 输出 | 说明 |
| --- | --- | --- |
| 多规则同时命中 | 按优先级取一条 | `TIMEOUT`/`MEMORY` > `MASS_FAIL` > 异常类 > `COMPILE_ERROR` > `PARTIAL_FAIL` |
| `caseResults` 缺失 | `UNKNOWN` + `MANUAL` | 不猜，计入人工抽检 |
| `verdict=SYSTEM_ERROR` | `UNKNOWN` + `MANUAL` | 系统错误不是学生问题 |
| 通过率为 0（0/10） | `MASS_FAIL` | 属于本质问题候选，规则表明确 |
| 用例全部 `NOT_RUN` | `UNKNOWN` + `MANUAL` | 数据不足 |
| 阈值配置非法（≤0 或 >1） | 拒绝分类，返回 `SYSTEM_ERROR` 并记日志 | 配置错误不能静默用默认值 |
| 同一提交重复分类 | 返回相同结果（幂等） | 以 `submissionId` + 规则版本为键 |

## 7　规则表（与规格同步）

| ruleId | 条件 | category | target |
| --- | --- | --- | --- |
| R-01 | `verdict=COMPILE_ERROR` | `COMPILE_ERROR` | SELF_CHECK |
| R-02 | 异常含 `NullPointerException` | `NULL_POINTER` | SELF_CHECK |
| R-03 | 异常含 `IndexOutOfBoundsException` / `ArrayIndexOutOfBoundsException` | `INDEX_OUT_OF_BOUNDS` | SELF_CHECK |
| R-04 | 异常含 `ArithmeticException` | `ARITHMETIC` | SELF_CHECK |
| R-05 | `verdict=RUNTIME_ERROR` 且无上述异常 | `RUNTIME_OTHER` | SELF_CHECK |
| R-06 | `verdict=TIME_LIMIT_EXCEEDED` | `TIMEOUT` | OBSERVE |
| R-07 | `verdict=MEMORY_LIMIT_EXCEEDED` | `MEMORY` | OBSERVE |
| R-08 | `verdict=WRONG_ANSWER` 且 `passRate < massFailRatio` | `MASS_FAIL` | OBSERVE |
| R-09 | `verdict=WRONG_ANSWER` 且 `passRate ≥ massFailRatio` 且存在失败用例 | `PARTIAL_FAIL` | SELF_CHECK |
| R-10 | 其他/数据不足 | `UNKNOWN` | MANUAL |
