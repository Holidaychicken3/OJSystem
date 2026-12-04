# 通信协议（S3 / S4 / S5 / S6）

已实现登录、会话、SSE 事件通道与断线重连（S3）、提交与判题（S4）、教师端题目管理与出题向导（S5）、学生端题目/提交历史与判题状态推送（S6）。AI 事件与教师界面在后续阶段接入，**事件帧格式已固定**，新增事件类型不需要改协议。

对应规格：FR-S-01、FR-S-12、FR-C-02、FR-C-03、FR-C-04、FR-O-01（健康检查不变）、NFR-COMP-03；S4 见 §7，S5 见 §8。

---

## 1 基础约定

| 项目 | 约定 |
| --- | --- |
| 传输 | HTTP/1.1；SSE 使用分块响应 |
| 服务地址 | 默认 `http://localhost:8080`；客户端可用系统属性 `ojsystem.server.url` 或环境变量 `OJS_SERVER_URL` 覆盖 |
| 字符集 | 请求与响应均为 UTF-8 |
| 请求体 | `application/json; charset=utf-8`，上限 16 KB，超限返回 400 |
| 响应体 | 成功直接返回业务对象；失败统一返回错误对象 |
| 时间 | 所有时间字段为 epoch 毫秒（long），不使用本地时区字符串 |
| 兼容 | 服务端与客户端均忽略未知字段与未知事件类型（NFR-COMP-03.2） |
| 版本标识 | 客户端请求带 `X-OJS-Client-Version: <版本号>`；S3 只记录不拦截，版本闸门在 S9 前定义 |

错误响应：

```json
{"code":"AUTH_BAD_CREDENTIALS","message":"学号或密码错误","timestamp":1764760000000}
```

### 1.1 错误码

| code | HTTP | 含义 | 客户端提示 |
| --- | --- | --- | --- |
| `AUTH_BAD_CREDENTIALS` | 401 | 账号不存在或口令错误 | 学号或密码错误 |
| `ACCOUNT_DISABLED` | 401 | 账号被禁用 | 账号已被禁用，请联系管理员 |
| `AUTH_UNAUTHORIZED` | 401 | 缺少令牌、令牌无效或已过期 | 登录已失效，请重新登录 |
| `PROTOCOL_INVALID_REQUEST` | 400 | 请求体为空、JSON 非法、字段缺失 | 请求格式不正确 |
| `METHOD_NOT_ALLOWED` | 405 | 路径正确但方法不支持 | 客户端版本不匹配 |
| `NOT_FOUND` | 404 | 路径不存在 | 客户端版本不匹配 |
| `SERVICE_UNAVAILABLE` | 503 | 数据库不可用、服务未就绪 | 无法连接服务端 / 服务暂不可用 |
| `INTERNAL_ERROR` | 500 | 未预期异常 | 服务异常，请稍后重试 |

**硬性要求**：服务不可用必须是 5xx + `SERVICE_UNAVAILABLE`，不得返回 401 或提示“学号或密码错误”（FR-S-12.5）。

---

## 2 登录

`POST /api/auth/login`

请求：

```json
{"account":"2026001","password":"********"}
```

成功 `200`：

```json
{
  "token": "3n8...（Base64URL，32 字节随机数）",
  "expiresAt": 1764788800000,
  "user": {"account":"2026001","displayName":"张三","role":"STUDENT","className":"计科2401"}
}
```

失败：

| 场景 | HTTP | code |
| --- | --- | --- |
| 账号或密码为空 | 400 | `PROTOCOL_INVALID_REQUEST` |
| 账号不存在 / 口令错误 | 401 | `AUTH_BAD_CREDENTIALS` |
| 账号禁用 | 401 | `ACCOUNT_DISABLED` |
| 数据库不可用 | 503 | `SERVICE_UNAVAILABLE` |

行为约束：

1. 账号不存在与口令错误返回同一错误码，避免账号枚举；账号不存在时仍执行一次等价耗时的 PBKDF2 校验。
2. 登录成功写审计 `LOGIN_SUCCESS`（内部 `userId`、来源地址、角色），**不写令牌与明文密码**。
3. 登录失败写审计 `LOGIN_FAILED` 与原因码，不写成功记录（FR-S-01.2、FR-X-03.2）。
4. 审计写入失败时按 R-04 默认口径阻断登录并返回 503，不静默放行。
5. 口令使用 PBKDF2-HMAC-SHA256，存储格式 `pbkdf2_sha256$迭代次数$盐$哈希`（Base64URL 无填充），默认 120000 次迭代、16 字节随机盐、256 位输出。

---

## 3 会话

- 令牌通过请求头 `Authorization: Bearer <token>` 传递，**不放入 URL**，避免出现在访问日志。
- 会话保存在服务端内存，默认有效期 480 分钟（环境变量 `OJS_SESSION_TTL_MINUTES`）。服务端重启后全部会话失效，客户端收到 401 后回到登录页。
- 会话过期由服务端按 UTC 判断，过期即从内存移除。
- 同一账号可同时存在多个独立会话；注销其中一个不影响其他会话（FR-C-02.5）。

### 3.1 校验会话

`GET /api/auth/session`

成功 `200`：

```json
{"expiresAt":1764788800000,
 "user":{"account":"2026001","displayName":"张三","role":"STUDENT","className":"计科2401"}}
```

令牌缺失、无效或过期：`401` + `AUTH_UNAUTHORIZED`。

### 3.2 注销

`POST /api/auth/logout`（无请求体）

成功 `200`：`{"ok":true}`

注销时服务端同时移除会话并关闭该令牌的 SSE 连接；用旧令牌再访问受保护接口返回 401（FR-S-01.3、FR-C-02.4）。

### 3.3 客户端会话保持

客户端把 `token`、`expiresAt`、`account` 保存到 `~/.ojsystem/session.json`（不保存密码），启动时先调用 `GET /api/auth/session`：

- `200`：直接进入主界面；
- `401`：清除本地文件并提示“登录已失效，请重新登录”；
- 连接失败：停留在登录页并提示“无法连接服务端”。

---

## 4 SSE 事件通道

### 4.1 建立连接

`GET /api/events`

请求头：

| 头 | 必填 | 说明 |
| --- | --- | --- |
| `Authorization: Bearer <token>` | 是 | 无令牌或无效返回 401 |
| `Accept: text/event-stream` | 否 | 建议携带 |
| `Last-Event-ID: <序号>` | 否 | 重连时携带，用于补发 |

成功响应头：

```
HTTP/1.1 200 OK
Content-Type: text/event-stream; charset=utf-8
Cache-Control: no-cache
Connection: keep-alive
```

连接在客户端关闭、服务端注销、会话过期或队列溢出时结束。

### 4.2 事件帧

带序号的数据事件：

```
id: 12
event: SYSTEM_NOTICE
data: {"id":12,"type":"SYSTEM_NOTICE","timestamp":1764760000000,"data":{"message":"..."}}

```

心跳（**不带 id**，故意不推进 Last-Event-ID）：

```
event: HEARTBEAT
data: {"id":0,"type":"HEARTBEAT","timestamp":1764760000000,"data":{}}

```

控制事件（无 id）：

| type | 含义 | 客户端动作 |
| --- | --- | --- |
| `SESSION_EXPIRED` | 服务端会话已失效 | 清除本地会话，回到登录页 |
| `RESYNC_REQUIRED` | 断线期间序号缺口超出补发窗口 | 重新拉取需要的业务状态（S6 接入），不长期停留中间态 |

`data` 中的 `type` 是权威类型；`event` 字段用于兼容标准 SSE 客户端。未知类型必须忽略并继续读取（FR-C-04.5）。

### 4.3 序号与补发

1. 服务端启动后事件序号从 1 全局递增；心跳不占序号。
2. 每个用户保留最近 100 条带序号事件（内存）。
3. 客户端重连携带 `Last-Event-ID`：
   - 需要的缺口仍在保留窗口内：按序补发；
   - 缺口已被淘汰：先下发 `RESYNC_REQUIRED`，不发过期事件。
4. 补发窗口只在进程内有效；服务端重启后客户端应从业务接口重新获取当前状态（S6 实现状态查询）。

### 4.4 心跳与重连

- 服务端空闲时每 10 秒发送一次 `HEARTBEAT`（环境变量 `OJS_SSE_HEARTBEAT_SECONDS`），满足“间隔 ≤ 15 秒”（FR-C-03.1）。
- 客户端若 25 秒未收到任何字节，视为连接失效并主动关闭后重连。
- 重连退避：1、2、3、4、5 秒，之后固定 5 秒；连续 3 次失败后界面显示“无法连接服务端”并提供“重新连接”按钮（FR-C-03.6）。
- 客户端按 `id` 去重，只接受大于已展示最大序号的事件，避免重连重复展示（FR-C-03.5）。

### 4.5 三态

客户端界面连接状态固定为：

| 状态 | 文案 | 界面 |
| --- | --- | --- |
| `CONNECTING` | 连接中… | 橙色 |
| `CONNECTED` | 已连接 | 绿色 |
| `DISCONNECTED` | 已断开 | 红色 + 重连按钮 |

---

## 5 线程与容量

- 服务端 HTTP 使用可缓存线程池（守护线程）；一个 SSE 连接占用一个线程，符合 S3 单实例规模。
- 每个订阅队列容量 256；队列满表示客户端消费过慢，服务端断开连接，由客户端带 `Last-Event-ID` 重连补发。
- S9 压测后再评估连接池、线程模型与多实例会话存储。

---

## 6 S3 范围与后续

| 规格 | 状态 |
| --- | --- |
| FR-S-01.1..01.5 登录、会话保持、安全退出、审计 | 已实现并有 IT |
| FR-S-12.1/12.5 服务不可用与凭据错误分层 | 已实现并有 IT |
| FR-C-02 连接管理、SSE、多会话 | 已实现并有 IT |
| FR-C-03 心跳、重连、去重、补发 | 已实现并有 IT |
| FR-C-04 事件帧、未知类型忽略 | 帧格式与解析已实现；业务事件在 S6 接入 |
| FR-S-06 判题状态推送 | 待 S5/S6 |
| FR-S-10.2 服务端未启动提示 | 客户端已实现，人工走查待执行 |
| FR-S-10.4 客户端/服务端版本展示 | 已实现 |

未决：R-05（初始密码与重置策略）仍未定，`02_init_data.sql` 的演示账号保持禁用，因此**手工演示登录前需先确定建号方式**。

---

## 7 提交与判题（S4）

### 7.1 提交代码

`POST /api/submissions`，需要 `Authorization: Bearer <token>`，请求体上限 128 KB。

```json
{
  "problemId": 1,
  "code": "public class Main {\n  public static void main(String[] args) { ... }\n}"
}
```

成功 `200`：

```json
{"submissionId": 101, "status": "QUEUED"}
```

校验规则（服务端在入队前完成）：

| 场景 | HTTP | code |
| --- | --- | --- |
| 代码为空或仅空白 | 400 | `SUBMIT_EMPTY_CODE` |
| 代码 UTF-8 字节数 > 128 KB | 400 | `SUBMIT_TOO_LARGE` |
| 含 NUL 字节或 `package` 声明 | 400 | `SUBMIT_INVALID_SOURCE` |
| 题目不存在 / 未发布版本 | 404 | `PROBLEM_NOT_FOUND` |
| 同一学生、同一题目、10 秒内相同代码哈希 | 409 | `SUBMIT_DUPLICATE`（message 带已有提交编号） |
| 未登录或令牌失效 | 401 | `AUTH_UNAUTHORIZED` |
| 请求体 JSON 格式错误 | 400 | `PROTOCOL_INVALID_REQUEST` |

### 7.2 查询判题结果

`GET /api/submissions/{id}`，仅提交者本人可查；不存在或非本人一律返回 404 `SUBMISSION_NOT_FOUND`（避免枚举）。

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
    {"caseNo": 1, "status": "PASSED", "elapsedMs": 120, "heapPeakMb": 45,
     "rssPeakMb": 88, "reasonCode": "NONE"}
  ]
}
```

- 响应**不包含**源码、用例输入与期望输出。
- 尚未产生判题记录时，`elapsedMs`/`heapPeakMb`/`rssPeakMb`/`totalCases`/`passedCases` 为 `null`，`cases` 为空数组。
- 编译错误时 `compileMessage` 为首条诊断的截断文本，完整诊断在服务端日志。

### 7.3 判题口径

- 统一以 `Main.java` 为源文件名、`Main` 为主类名编译运行；提交阶段拒绝 `package` 声明（FR-J-02.6）。
- 编译：`javac -proc:none -encoding UTF-8 --release 17`，超时 10 s。
- 单用例独立进程，默认 1000 ms / RSS 256 MB / stdout 1 MB；题目版本内的限制优先（FR-J-04.5）。
- 全部用例执行完毕（Q-13），逐用例状态为 `PASSED` / `FAILED` / `NOT_RUN`。
- 整体状态优先级：`SYSTEM_ERROR` > `MEMORY_LIMIT_EXCEEDED` > `TIME_LIMIT_EXCEEDED` > `RUNTIME_ERROR` > `WRONG_ANSWER` > `ACCEPTED`。
- 校验器约定（`problem_version.checker_source`）：

| 取值 | 行为 |
| --- | --- |
| 空 / `builtin:exact` | 精确匹配，仅忽略末尾换行差异 |
| `builtin:float:<eps>`（如 `builtin:float:1e-6`） | 按空白分词，逐项按绝对误差比较 |
| 其他 Java 源码 | 编译为 `Checker`，运行 `Checker <input> <userOut> <expected>`；退出码 0 通过、1 失败、其他/超时 → `SYSTEM_ERROR` + `CHECKER_FAILURE` |

- `SYSTEM_ERROR` 的提交最多保留 3 条判题记录；可重试错误重新入队并排到队尾（`updated_at` 更新）。`SANDBOX_NOT_READY`、`CHECKER_FAILURE`、`VERSION_NOT_FOUND`、`NO_TEST_CASES` 不重试。
- 状态只由判题进程写入；客户端没有修改状态的接口（FR-J-07.5）。

### 7.4 判题相关状态码补充

| code | HTTP | 说明 |
| --- | --- | --- |
| `SUBMIT_EMPTY_CODE` | 400 | 代码为空 |
| `SUBMIT_TOO_LARGE` | 400 | 超过 128 KB |
| `SUBMIT_INVALID_SOURCE` | 400 | 非单文件 / 含 package / 含 NUL |
| `SUBMIT_DUPLICATE` | 409 | 10 秒内重复提交 |
| `PROBLEM_NOT_FOUND` | 404 | 题目或版本不存在 |
| `SUBMISSION_NOT_FOUND` | 404 | 提交不存在或非本人 |

判题内部原因码（逐用例 `reasonCode`）：`NONE`、`OUTPUT_LIMIT`、`OOM`、`JVM_OOM`、`NON_ZERO_EXIT`、`NO_MAIN`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED`、`PROCESS_LIMIT`、`NETWORK_BLOCKED`、`CHECKER_FAILURE`、`SANDBOX_NOT_READY`、`METRIC_UNAVAILABLE`。

---

## 8 教师端接口（S5）

### 8.1 角色与边界

1. 所有 `/api/teacher/**` 需要 `Authorization: Bearer <token>`；缺少或失效令牌返回 401 `AUTH_UNAUTHORIZED`。
2. 仅 `TEACHER` 可访问；学生或其他角色返回 403 `AUTH_FORBIDDEN`。
3. 教师只能操作本人创建的题目（`problem.created_by = 当前教师`）。访问他人题目或其版本、提交一律返回 403 `AUTH_FORBIDDEN`，不泄露题目是否存在。
4. 未知题目返回 404 `TEACHER_PROBLEM_NOT_FOUND`；未知版本返回 404 `TEACHER_VERSION_NOT_FOUND`。教师提交详情中不存在的提交返回 404 `SUBMISSION_NOT_FOUND`。
5. 教师与班级之间没有授权表，S5 以“本人题目”为数据边界（见 decisions.md D-009）。

### 8.2 版本状态机

`problem_version.status`：

```text
DRAFT --freeze--> CHECKED --publish--> PUBLISHED
  ^                  |
  +-----reopen-------+
```

| 操作 | `DRAFT` | `CHECKED` | `PUBLISHED` |
| --- | --- | --- | --- |
| 改限制 / 上传脚本 / 导入 / 生成 | 允许，成功后清空检查与固化标记并保持 `DRAFT` | 409 `VERSION_STATE_INVALID` | 409 `PROBLEM_PUBLISHED_READONLY` |
| 一致性检查 / 资源体检 | 允许，写入对应检查结果，状态保持 `DRAFT` | 409 `VERSION_STATE_INVALID` | 409 `PROBLEM_PUBLISHED_READONLY` |
| 固化 `freeze` | 允许（先决条件见 8.7） | 允许，**幂等**：哈希相同返回原结果，不新增用例行 | 409 `PROBLEM_PUBLISHED_READONLY` |
| 重新编辑 `reopen` | 409 `VERSION_STATE_INVALID` | 允许，回到 `DRAFT`，清空 `dataHash`/`frozenAt`，保留用例、脚本与已通过的检查标记 | 409 `VERSION_STATE_INVALID` |
| 发布 `publish` | 409 `PRECHECK_FAILED` | 允许（需确认并满足前置检查） | 409 `PRECHECK_FAILED` |
| 查询详情 / 用例摘要 | 允许 | 允许 | 允许 |

约束：

- 只有 `DRAFT` 可修改数据、脚本与限制；`CHECKED` 只能固化复核、重新编辑或发布；`PUBLISHED` 只读，任何修改都需新建版本。
- 新建版本要求当前没有 `DRAFT`/`CHECKED` 版本（首次建版本允许）；否则 409 `VERSION_DRAFT_EXISTS`。新版本 `versionNo = max + 1`，默认 `timeLimitMs=1000`、`memoryLimitMb=256`、`caseCount=0`。
- 数据来源在创建版本时通过 `CreateVersionRequest.dataSource` 选择 `IMPORTED` 或 `GENERATED`，版本内不可切换（错误码 `DATA_SOURCE_IMMUTABLE` 保留给后续切换入口）。

### 8.3 接口表

| 方法 | 路径 | 用途 | 请求体上限 |
| --- | --- | --- | --- |
| GET | `/api/teacher/problems` | 本人题目列表 | 无 |
| POST | `/api/teacher/problems` | 创建题目（`DRAFT`） | 16 KB |
| GET | `/api/teacher/problems/{pid}` | 题目详情 | 无 |
| PUT | `/api/teacher/problems/{pid}` | 修改题面等基本信息 | 16 KB |
| GET | `/api/teacher/problems/{pid}/versions` | 版本列表 | 无 |
| POST | `/api/teacher/problems/{pid}/versions` | 新建版本（选择数据来源） | 16 KB |
| GET | `/api/teacher/versions/{vid}` | 版本详情 | 无 |
| PUT | `/api/teacher/versions/{vid}/limits` | 时间/内存（生成模式另含用例数、种子） | 16 KB |
| PUT | `/api/teacher/versions/{vid}/scripts/{role}` | 上传脚本，`role=GENERATOR\|REFERENCE\|CHECKER`（不区分大小写） | 1 MB |
| GET | `/api/teacher/versions/{vid}/cases` | 用例摘要（不含内容） | 无 |
| POST | `/api/teacher/versions/{vid}/cases/import` | 导入输入输出对 | 64 MB |
| POST | `/api/teacher/versions/{vid}/generate` | 生成模式生成输入 | 无 |
| POST | `/api/teacher/versions/{vid}/checker-check` | 校验器一致性检查 | 无 |
| POST | `/api/teacher/versions/{vid}/health-check` | 参考解资源体检（仅生成模式） | 无 |
| POST | `/api/teacher/versions/{vid}/freeze` | 数据固化 | 无 |
| POST | `/api/teacher/versions/{vid}/reopen` | 固化后重新编辑 | 无 |
| POST | `/api/teacher/versions/{vid}/publish` | 责任确认与发布 | 16 KB |
| GET | `/api/teacher/submissions?problemId=&studentAccount=&status=&page=` | 本人题目提交记录 | 无 |
| GET | `/api/teacher/submissions/{sid}` | 提交详情（含隐藏用例） | 无 |
| GET | `/api/teacher/talk-queue` | 讲题队列统计 | 无 |

请求体上限由路由层设置：普通 JSON 16 KB、脚本上传 1 MB、用例导入 64 MB；`generate`/`checker-check`/`health-check`/`freeze`/`reopen` 不读取请求体。超出上限或 JSON 非法返回 400 `PROTOCOL_INVALID_REQUEST`。

### 8.4 导入规则（R-01）

`POST /api/teacher/versions/{vid}/cases/import`，仅 `IMPORTED` 版本、仅 `DRAFT` 状态（生成模式返回 409 `VERSION_STATE_INVALID`）。

请求采用 JSON + Base64：

- `files[].name` 为逻辑文件名，`files[].contentBase64` 为原始字节的 Base64。
- 文件名严格匹配 `^case([1-9][0-9]*)\.(in|out)$`：`case<n>.in` / `case<n>.out`，`n` 从 1 开始、**不补零**（`case01.in` 非法）。
- 文件名不得含 `/`、`\`、`..`，且只允许可打印 ASCII 字符（不得含空白或中文等非 ASCII 字符）；同名重复视为 `NAME_INVALID`。
- 单文件字节数 1..10 MB（10 × 1024 × 1024）：0 字节 `EMPTY_FILE`，超限 `TOO_LARGE`。
- 必须严格 UTF-8；Base64 非法或解码后非 UTF-8 均为 `ENCODING_INVALID`。
- `.in`/`.out` 按序号配对：缺输出 `MISSING_PAIR`，多出输出 `EXTRA_FILE`；用例总数 1..50，0 组 `NO_CASES`，超过 50 组 `TOO_MANY_CASES`。
- 任一条失败整批不落库；全部通过后原子替换版本用例，`case_count` 同步为用例数，并清空检查与固化标记。

HTTP 400 `IMPORT_VALIDATION_FAILED`，message 按 `[CODE] 说明` 逐行列出问题（最多 10 条），其中 `CODE` 为：`NO_CASES`、`NAME_INVALID`、`ENCODING_INVALID`、`EMPTY_FILE`、`TOO_LARGE`、`MISSING_PAIR`、`EXTRA_FILE`、`TOO_MANY_CASES`。

### 8.5 脚本规则（R-02）

`PUT /api/teacher/versions/{vid}/scripts/{role}`，仅 `DRAFT` 状态。

- 只接受单个 `.java` 文件：文件名不含路径分隔符与 `..`、不超过 128 字符；解码后 1..256 KB；严格 UTF-8。
- 禁止 `package` 声明。
- 必须可编译且包含 `public static void main(String[] args)`（数组或可变参数均可）；**不强制** `public class Main`。
- 入口类识别：优先选择与文件名同名的类，否则要求恰好一个类声明了 `main`；多个候选入口按“无法识别唯一入口类”拒绝。
- 三角色 `GENERATOR`/`REFERENCE`/`CHECKER` 在各自目录独立编译，互不覆盖。
- 编译失败不保存源码与元数据；沙箱不可用返回 503 `SERVICE_UNAVAILABLE`；其余校验失败返回 400 `SCRIPT_VALIDATION_FAILED`。
- `IMPORTED` 只允许上传 `CHECKER`；`GENERATED` 三种脚本均可。
- 重新上传 `GENERATOR` 或 `REFERENCE`（`GENERATED`）会清空已有用例、保留 `caseCount`，强制重新生成；重新上传 `CHECKER` 只清空检查与固化标记。
- 成功响应为 `VersionView`，`scripts` 只含 `role`、`fileName`、`sizeBytes`、`sha256`，不返回源码。

### 8.6 生成规则（R-03）

`POST /api/teacher/versions/{vid}/generate`，无请求体；仅 `GENERATED` 版本、仅 `DRAFT` 状态。

- 前置：生成器已上传、`caseCount` 在 1..50、`randomSeed` 非空；否则 409 `PRECHECK_FAILED` 或 400 `LIMIT_INVALID`。
- 生成器编译一次，逐用例运行 `java <mainClass> <seed> <caseNo>`，不提供标准输入。
- 单用例限制：10 s、256 MB、stdout 上限 10 MB + 1 字节。
- 同一源码、同一 `seed` 与 `caseNo` 重复生成结果一致（可复现）。
- 任一用例失败终止整批，不写入任何用例，返回 400 `GENERATE_FAILED`（message 含用例编号、退出码与 stderr 尾部）；沙箱不可用返回 503 `SERVICE_UNAVAILABLE`。
- 成功写入的 `test_case` 只有输入，期望输出为空，待资源体检通过后补齐；`GenerateResultView.aggregateHash` 为“按 `caseNo` 升序拼接 `caseNo + "\n" + inputHash + "\n"` 后的 SHA-256”，与固化时含期望输出的 `dataHash` 口径不同。

### 8.7 一致性检查、资源体检、固化与发布

- **一致性检查** `checker-check`：`DRAFT`、校验器已上传、用例数 > 0；编译校验器后逐用例执行，退出码 0 视为通过。结果写入 `checkerCheckPassed`/`checkerCheckedAtMillis`。不判断校验器逻辑本身是否正确。
- **资源体检** `health-check`：仅 `GENERATED` + `DRAFT`；参考解已上传且用例数 > 0；逐用例以输入为 stdin 运行，时间/内存取版本限制，输出上限 10 MB + 1。全部通过时把参考解输出写入期望输出并置 `healthCheckPassed=true`；任一失败不写入任何期望输出。
- **固化** `freeze`：`DRAFT` 时要求用例数 > 0 且等于 `caseCount`、`checkerCheckPassed=true`，`GENERATED` 还需 `healthCheckPassed=true`；重新计算逐用例哈希，按 `caseNo` 升序拼接 `caseNo + "\n" + inputHash + "\n" + expectedHash + "\n"` 后取 SHA-256 作为 `dataHash`，写 `frozenAt` 并转 `CHECKED`。`CHECKED` 时重复调用幂等：哈希相同返回原结果（沿用原 `frozenAt`），不新增用例行；哈希不一致返回 409 `VERSION_STATE_INVALID`。
- **发布** `publish`：请求 `{"confirmed":true}`；未确认返回 400 `CONFIRM_REQUIRED`。前置为 `CHECKED`、用例数与 `caseCount` 一致、`checkerCheckPassed=true`、`GENERATED` 还需 `healthCheckPassed=true`、`dataHash` 为 64 位十六进制且与重算值一致；否则 409 `PRECHECK_FAILED`，message 列出未通过项（`status`/`case_count`/`checker_check`/`health_check`/`data_hash`）。
- 发布在同一事务内更新版本为 `PUBLISHED`、写 `confirmedBy`/`confirmedAt`、更新 `problem.status='PUBLISHED'` 与 `current_version_id`，并插入 `approval`（`PROBLEM_PUBLISH`、结论 `APPROVED`）。发布后学生可通过 `POST /api/submissions` 立即提交。

### 8.8 提交查询与讲题队列

`GET /api/teacher/submissions`：

- 只返回本人题目的提交；显式传他人 `problemId` 返回 403 `AUTH_FORBIDDEN`。
- 过滤参数：`problemId`、`studentAccount`（学号，精确匹配）、`status`（`JudgeStatus` 名称，非法值 400 `PROTOCOL_INVALID_REQUEST`）、`page`（从 1 开始，非法值 400）。
- 固定每页 20 条，响应 `TeacherSubmissionPage`：`page`、`size=20`、`total`、`items`。
- `GET /api/teacher/submissions/{sid}` 返回 `TeacherSubmissionDetail`：提交摘要、源码，以及最新判题记录的逐用例结果与**隐藏用例的输入/期望输出**；无判题记录时 `cases` 为空数组。

`GET /api/teacher/talk-queue`：

- 统计本人已发布题目（`current_version_id` 非空）的提交；`threshold` 固定 0.30。
- `failureRate = failedStudents / submittedStudents`，均按学生去重；`failedStudents` 只统计状态为 `WRONG_ANSWER`、`TIME_LIMIT_EXCEEDED`、`MEMORY_LIMIT_EXCEEDED` 的学生，编译错误等不计入。
- `suggested = failureRate >= 0.30`；结果按 `failureRate` 降序、`problemId` 升序。
- FR-T-14.5（AI 错误类型总结）延期到 S7，S5 只做规则统计与展示标记（见 decisions.md D-009）。

### 8.9 错误码补充

S5 新增的教师端错误码（`common/.../api/ErrorCode.java`）：

| code | HTTP | 含义 |
| --- | --- | --- |
| `AUTH_FORBIDDEN` | 403 | 非教师角色，或访问非本人题目/提交 |
| `PROBLEM_FIELD_INVALID` | 400 | 题目字段不合法（`title` 去空白后 1..100 字符，其余文本字段非空） |
| `TEACHER_PROBLEM_NOT_FOUND` | 404 | 题目不存在 |
| `TEACHER_VERSION_NOT_FOUND` | 404 | 版本不存在 |
| `DATA_SOURCE_IMMUTABLE` | 409 | 数据来源不可切换，请新建版本 |
| `PROBLEM_PUBLISHED_READONLY` | 409 | 已发布版本只读，请新建版本 |
| `VERSION_STATE_INVALID` | 409 | 当前版本状态不允许该操作 |
| `VERSION_DRAFT_EXISTS` | 409 | 已有未发布版本，请先完成或发布 |
| `IMPORT_VALIDATION_FAILED` | 400 | 导入文件校验失败 |
| `SCRIPT_VALIDATION_FAILED` | 400 | 脚本校验或编译失败 |
| `GENERATE_FAILED` | 400 | 数据生成失败 |
| `LIMIT_INVALID` | 400 | 限制配置不合法（时间 1..10000 ms、内存 16..1024 MB、用例数 1..50） |
| `PRECHECK_FAILED` | 409 | 发布前置检查未通过（含固化/生成/体检的前置缺失） |
| `CONFIRM_REQUIRED` | 400 | 必须确认数据与参考解正确 |

### 8.10 JSON 示例

导入请求：

```json
{
  "files": [
    {"name": "case1.in", "contentBase64": "MSAyCg=="},
    {"name": "case1.out", "contentBase64": "Mwo="},
    {"name": "case2.in", "contentBase64": "NCA1Cg=="},
    {"name": "case2.out", "contentBase64": "OQo="}
  ]
}
```

版本视图（`VersionView`，时间均为 epoch 毫秒）：

```json
{
  "id": 21,
  "problemId": 7,
  "versionNo": 1,
  "dataSource": "IMPORTED",
  "status": "DRAFT",
  "timeLimitMs": 1000,
  "memoryLimitMb": 256,
  "caseCount": 2,
  "randomSeed": null,
  "dataHash": null,
  "scripts": [
    {"role": "CHECKER", "fileName": "Checker.java", "sizeBytes": 412,
     "sha256": "9f2c0d4e6a8b1c3d5e7f901234567890abcdef1234567890abcdef1234567890"}
  ],
  "checkerCheckPassed": false,
  "checkerCheckedAtMillis": null,
  "healthCheckPassed": false,
  "healthCheckedAtMillis": null,
  "frozenAtMillis": null,
  "createdBy": 3,
  "createdAtMillis": 1764775200000,
  "confirmedBy": null,
  "confirmedAtMillis": null
}
```

一致性检查结果（`CheckResultView`）：

```json
{
  "kind": "CHECKER",
  "passed": false,
  "total": 2,
  "failed": 1,
  "checkedAtMillis": 1764775260000,
  "message": null,
  "details": [
    {"caseNo": 1, "passed": true, "elapsedMs": 95, "rssPeakMb": null, "reason": "NONE"},
    {"caseNo": 2, "passed": false, "elapsedMs": 108, "rssPeakMb": null,
     "reason": "第 2 组数据与校验器可能不一致"}
  ]
}
```

固化结果（`FreezeResultView`）：

```json
{
  "versionId": 21,
  "caseCount": 2,
  "dataHash": "c1d2e3f4a5b6c7d8e9f00112233445566778899aabbccddeeff00112233445566",
  "frozenAtMillis": 1764775320000
}
```

---

## 9 学生端接口（S6）

### 9.1 角色与可见性

1. `/api/student/**` 仅 `STUDENT` 可访问；其他角色 403 `AUTH_FORBIDDEN`。
2. 只返回 `problem.status='PUBLISHED'` 且 `current_version_id` 非空的题目；草稿与未发布返回 404 `PROBLEM_NOT_FOUND`。
3. 详情不返回任何 `test_case` 的输入、期望输出或哈希（FR-S-03.2）。

### 9.2 题目列表

`GET /api/student/problems?knowledge=&difficulty=&status=`

- `knowledge`：与 `problem.knowledge_points`（ASCII 逗号分隔）中的标签精确匹配。
- `difficulty`：精确匹配。
- `status`：`NOT_STARTED|ATTEMPTED|SOLVED`，非法值 400 `PROTOCOL_INVALID_REQUEST`。
- 排序 `problem.id` 升序；通过率分母为 0 时 `passRate=null`。

```json
[
  {"id":1,"title":"两数之和","difficulty":"EASY","knowledgePoints":"数组,哈希",
   "passRate":0.5,"submittedStudents":4,"passedStudents":2,"myStatus":"SOLVED"}
]
```

### 9.3 题目详情

`GET /api/student/problems/{id}`

```json
{
  "id":1,"title":"两数之和","statementMd":"# 题目","inputSpec":"...","outputSpec":"...",
  "sampleMd":"输入:\n1 2\n输出:\n3","knowledgePoints":"数组,哈希","difficulty":"EASY",
  "timeLimitMs":1000,"memoryLimitMb":256,"dataSource":"IMPORTED",
  "cases":[{"caseNo":1,"visible":false},{"caseNo":2,"visible":false}]
}
```

### 9.4 提交历史

`GET /api/submissions?problemId=&page=`（与 `POST /api/submissions` 共用路径，按方法分流）

- 只返回本人提交；固定每页 20，`page` 从 1 开始，非法值 400。
- 排序 `created_at DESC, id DESC`；`SYSTEM_ERROR` 原样返回。

```json
{"page":1,"size":20,"total":25,
 "items":[{"submissionId":101,"problemId":1,"problemTitle":"两数之和",
           "status":"WRONG_ANSWER","createdAt":1764775200000,
           "elapsedMs":412,"heapPeakMb":48,"rssPeakMb":92,
           "totalCases":10,"passedCases":2}]}
```

### 9.5 判题状态事件

事件类型 `SUBMISSION_STATUS`，带 SSE 序号，只投递给提交者本人：

```json
{"id":42,"type":"SUBMISSION_STATUS","timestamp":1764775200000,
 "data":{"submissionId":101,"problemId":1,"status":"RUNNING","updatedAt":1764775200000}}
```

- 顺序由服务端出站事件表 `submission_status_event` 的 `id` 保证，不出现状态回退。
- 客户端收到终态后调用 `GET /api/submissions/{id}` 获取逐用例结果。
- 重连或收到 `RESYNC_REQUIRED` 后，客户端重新查询当前提交状态；补发窗口仍按 §4.3。

### 9.6 错误码

| 场景 | HTTP | code |
| --- | --- | --- |
| 非学生访问 `/api/student/**` | 403 | `AUTH_FORBIDDEN` |
| 题目不存在或未发布 | 404 | `PROBLEM_NOT_FOUND` |
| 历史页码/筛选参数非法 | 400 | `PROTOCOL_INVALID_REQUEST` |
| 提交不存在或非本人 | 404 | `SUBMISSION_NOT_FOUND` |
| 数据库不可用 | 503 | `SERVICE_UNAVAILABLE` |

---

## 10 S7 AI 分析

### 10.1 学生：创建分析任务

`POST /api/student/submissions/{submissionId}/analysis`（仅 `STUDENT`，无请求体）

- 提交不存在或非本人 → `404 SUBMISSION_NOT_FOUND`。
- 状态不是 `WRONG_ANSWER`/`TIME_LIMIT_EXCEEDED`/`MEMORY_LIMIT_EXCEEDED`/`RUNTIME_ERROR`/`COMPILE_ERROR` → `409 ANALYSIS_NOT_APPLICABLE`。
- 新建或失败重试 → `202`；命中成功/进行中任务 → `200`。
- 缓存键：`STUDENT:<submissionId>:<codeHash>`。

```json
{"analysisId":12,"submissionId":7,"status":"PENDING","cached":false,
 "createdAt":1764775200000,"elapsedMs":0,"modelId":null,"errorCode":null,"result":null}
```

### 10.2 学生：查询分析

`GET /api/student/submissions/{submissionId}/analysis`（仅 `STUDENT`）

- 无记录 → `404 ANALYSIS_NOT_FOUND`；存在 → `200`，结构同上。
- `status`：`PENDING` / `RUNNING` / `SUCCEEDED` / `FAILED` / `TIMEOUT`。
- `result` 仅在 `SUCCEEDED` 或解析失败降级时非空：

```json
{"parseStatus":"OK","summary":"整体说明","defects":[
  {"type":"NULL_POINTER","startLine":10,"endLine":12,
   "reason":"可能原因","suggestion":"修改建议","snippet":"示例片段"}],
 "truncatedFields":[],"lineAdjusted":false,"rawText":null,
 "errorCode":null,"message":null,"generatedAt":1764775200000}
```

解析失败时 `parseStatus="FAILED"`、`errorCode="PARSE_FAILED"`，`rawText` 保留模型原文（最多 20000 字符）。`errorCode` 另可为 `AI_NOT_CONFIGURED`、`AI_UNAVAILABLE`、`AI_TIMEOUT`、`AI_DISABLED`、`OUTPUT_LEAK`。

### 10.3 教师：生成/查询讲题分析

`POST /api/teacher/talk-queue/{problemId}/ai-summary`（仅 `TEACHER`，限本人题目）

- 只处理该题当前版本的 `WRONG_ANSWER`/`TIME_LIMIT_EXCEEDED`/`MEMORY_LIMIT_EXCEEDED` 提交，按编号升序，单次最多 `OJS_AI_TEACHING_MAX_ITEMS`（默认 50）；超出 `truncated=true`。
- 新增/失败重试 → `202`；全部已成功 → `200`；非本人题目 → `403 AUTH_FORBIDDEN`。
- 缓存键：`TEACHING:<versionId>:<submissionId>:<codeHash>`。

`GET /api/teacher/talk-queue/{problemId}/ai-summary` 返回同一结构；无记录时 `batchStatus="EMPTY"`。

```json
{"problemId":1,"problemVersionId":3,"batchStatus":"PARTIAL","truncated":false,
 "generatedAt":1764775200000,"items":[
  {"submissionId":7,"analysisId":21,"status":"SUCCEEDED","cached":true,
   "label":"NULL_POINTER","summary":"空指针：未判断元素是否为 null。",
   "evidenceLines":[12,15],"errorCode":null}]}
```

`batchStatus`：存在 `PENDING/RUNNING` → `RUNNING`；全部成功 → `SUCCEEDED`；全部失败 → `FAILED`；混合终态 → `PARTIAL`；无条目 → `EMPTY`。

### 10.4 错误码

| 场景 | HTTP | code |
| --- | --- | --- |
| 提交不适用分析（已通过或判题未结束） | 409 | `ANALYSIS_NOT_APPLICABLE` |
| 学生查询尚无分析的提交 | 404 | `ANALYSIS_NOT_FOUND` |
| 学生访问他人提交 | 404 | `SUBMISSION_NOT_FOUND` |
| 教师访问非本人题目 | 403 | `AUTH_FORBIDDEN` |
| 模型未配置/不可用 | 200 + 任务 `FAILED` | `AI_NOT_CONFIGURED` / `AI_UNAVAILABLE` |

