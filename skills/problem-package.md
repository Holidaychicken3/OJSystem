# 技能：题目包校验（problem-package）

## 1　责任

在题目发布前，校验题目包（题面元数据、测试数据、校验器、可选生成器与参考解、限制配置）的完整性、一致性与资源可行性，产出可直接驱动界面提示的检查报告。**只做机器能判定的事，不判定题目与参考解的逻辑正确性。**

## 2　调用方与触发时机

| 调用方 | 时机 | 用途 |
| --- | --- | --- |
| 出题向导 第 3 步 | 教师上传数据 / 脚本后 | 配对、命名、编码、大小校验 |
| 出题向导 第 3 步 | 导入模式上传完成 | 校验器一致性检查 |
| 出题向导 第 4 步 | 模式 B 点击“体检” | 生成输入 + 资源体检 |
| 出题向导 第 5 步 | 点击“发布”前 | 汇总所有检查，决定是否允许发布 |

## 3　输入契约

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `problemId` / `versionId` | string | 是 | 校验对象 |
| `dataSource` | enum | 是 | `IMPORTED` / `GENERATED`，决定后续分支 |
| `caseFiles` | list | 导入必填 | 文件名、字节数、SHA-256、编码探测结果；名为 `case<n>.in` / `case<n>.out` |
| `validatorSource` | path | 是 | 单个 `.java`，≤ 256 KB，可编译且含 `main` |
| `generatorSource` | path | 模式 B 必填 | 同上；运行参数为 `java <mainClass> <seed> <caseNo>` |
| `referenceSource` | path | 模式 B 必填 | 同上 |
| `limits` | object | 是 | `timeLimitMs`、`memoryLimitMb`、`outputLimitBytes` |
| `caseCount` / `seed` | int | 模式 B 必填 | `1..50`、非负整数 |
| `submittedBy` | userId | 是 | 记录检查发起人 |

当前裁定（R-01/R-02/R-03，2026-12-04 已执行）：

- **R-01 用例命名与大小**：严格 `case<n>.in` / `case<n>.out`，`n` 从 1 开始、不补零（`case01.in` 非法）；单文件 ≤ 10 MB，用例数 1..50；严格 UTF-8；文件名禁止 `..` 与目录分隔符；任一条失败整批不落库，单次导入请求总量上限 64 MB。
- **R-02 脚本格式**：仅单个 `.java`、≤ 256 KB、严格 UTF-8、禁止 `package`；要求可编译且包含 `public static void main`，**不强制** `public class Main`；入口类优先同名类，否则要求唯一含 `main` 的类，多个入口拒绝；三角色分目录独立编译，编译失败不保存。
- **R-03 生成器传参**：`java <mainClass> <seed> <caseNo>`；同源码同种子可复现；单用例 10 s / 256 MB / 输出 10 MB + 1；任一用例失败终止整批且不写入用例。

## 4　输出契约

```text
{
  "versionId": "...",
  "passed": false,
  "dataSource": "IMPORT",
  "checks": [
    {"name": "PAIRING", "passed": false, "errors": [
      {"code": "PAIR_MISSING", "file": "case3.out", "message": "缺少与 case3.in 配对的输出文件"}
    ]}
  ],
  "cases": [
    {"caseId": 1, "status": "PASS", "timeMs": 12, "rssPeakMb": 40},
    {"caseId": 7, "status": "TIME_LIMIT", "timeMs": 1500, "limitMs": 1000}
  ],
  "dataHash": "sha256:...",
  "notes": ["时间与内存限制未经实测"]
}
```

- `passed=false` 时**必须**为空 `cases` 或仅含失败用例的实测值，且上游不得固化数据、不得发布。

## 5　边界（不做什么）

1. 不判断题面是否清晰、样例是否有代表性、算法是否正确。
2. 不自动判定参考解与校验器逻辑正确性（需求 8.1 第 14 条）；只报告“被校验器拒绝”这一事实。
3. 不修改教师上传文件，不覆盖已发布版本，不自动新建版本。
4. 不生成题面、不生成知识点标签、不翻译。
5. 不执行任何非沙箱代码；所有脚本运行必须经 [judge-sandbox.md](judge-sandbox.md)。
6. 导入模式不做资源体检，不伪造“已验证”结论（FR-T-06.3、FR-T-08.5）。
7. 不写业务表，只返回报告；落库由出题服务负责（原子提交）。

## 6　失败处理

| 错误码 | 触发条件 | 阻断发布 | 提示要求 |
| --- | --- | --- | --- |
| `PAIR_MISSING` | `.in` 无对应 `.out` | 是 | 列出缺失文件名 |
| `PAIR_EXTRA` | `.out` 无对应 `.in` 或存在多余文件 | 是 | 列出多余文件名 |
| `NAME_INVALID` | 不符合 `case<n>.in/.out`（`n` 从 1 开始、不补零）、含路径分隔符或 `..` | 是 | 给出规范示例 |
| `EMPTY_FILE` | 0 字节 | 是 | 指出文件 |
| `ENCODING_INVALID` | 非 UTF-8 | 是 | 指出文件与检测结果 |
| `TOO_LARGE` | 单输入 > 10 MB 或脚本 > 256 KB | 是 | 给出实测与上限 |
| `CASE_COUNT_INVALID` | 用例数不在 1..50 | 是 | 给出实测与范围 |
| `SCRIPT_MISSING` | 模式 B 缺生成器/参考解/校验器 | 是 | 指出缺失角色 |
| `SCRIPT_COMPILE_ERROR` | 任一脚本编译失败 | 是 | 文件 + 行号 + 消息 |
| `SCRIPT_INVALID` | 非 `.java`、含 `package`、无 `main` 或多个入口类歧义（不强制 `public class Main`） | 是 | 说明规则 |
| `VALIDATOR_REJECT` | 某组期望输出被校验器拒绝 | 是 | “第 k 组数据与校验器可能不一致” |
| `VALIDATOR_TIMEOUT` | 单组校验超 10 秒 | 是 | 用例编号与实测耗时 |
| `GENERATOR_TIMEOUT` / `GENERATOR_ERROR` | 生成失败 | 是 | 用例编号、退出码、stderr 尾部 |
| `REF_TIMEOUT` / `REF_MEM_EXCEEDED` / `REF_RUNTIME_ERROR` | 参考解体检失败 | 是 | 用例编号、实测值、限制值 |
| `SYSTEM_ERROR` | 沙箱或存储不可用 | 是 | 保留现场，可重试；不产生“检查通过”结论 |

报告生成后无论通过与否都要落一条结构化日志（`event=PROBLEM_CHECK`，含 `versionId`、`passed`、错误码列表）。
