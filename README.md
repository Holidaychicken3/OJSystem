# OJSystem · 基于 Java 的 AI 增强编程练习系统

一个可本地部署的在线判题系统：学生在线写 Java、提交即判，教师用五步向导出题，判题在 Docker 沙箱中执行，AI 负责错误分析与教学辅助。

- 客户端：JavaFX 21 桌面应用
- 服务端：JDK 自带 `HttpServer` + 手写 JDBC DAO，无 Spring、无 ORM
- 判题：独立判题进程 + Docker 容器隔离（禁网、限时、限内存、限输出）
- 数据：MySQL 8.0（InnoDB / utf8mb4，SQL 脚本管理表结构）
- AI：OpenAI 兼容接口（默认 DeepSeek），按需调用、结果缓存、失败降级
- 协议：HTTP + SSE（判题状态实时推送，断线可补发）

## 功能概览

| 角色 | 能力 |
| --- | --- |
| 学生 | 注册登录、题目筛选、Markdown 题面、代码编辑与本地草稿、提交判题、实时状态、提交历史、AI 错误分析（默认收起） |
| 教师 | 题目与版本管理、五步出题向导、用例导入 / 生成器生成、脚本上传、标准输出体检、发布、提交记录、讲题队列 |
| 管理员 | 通过 SQL 脚本与服务端配置运维（不提供管理界面），关键操作留审计日志 |

判题结果包含 `AC / WA / TLE / MLE / RE / CE / SE` 七类，逐用例记录耗时、内存与失败原因。

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 语言与构建 | Java 17（编译目标）、Maven 3.8+ 多模块 |
| 客户端 | JavaFX 21、RichTextFX、AtlantaFX、Jackson |
| 服务端 | JDK `com.sun.net.httpserver.HttpServer`、Jackson、SLF4J + Logback |
| 数据库 | MySQL 8.0、InnoDB、`utf8mb4_0900_ai_ci`、纯 JDBC + `PreparedStatement` |
| 判题沙箱 | Docker、`eclipse-temurin:17-jdk`、进程守护与任务重放 |
| 测试 | JUnit 5（单元测试 + 集成测试 + 对抗测试） |

## 架构

```text
┌──────────────────┐        HTTP / SSE        ┌─────────────────────────────┐
│  JavaFX 客户端    │ ◀──────────────────────▶ │  服务端（JDK HttpServer）    │
│  学生端 / 教师端  │                          │  会话 · 题目 · 判题 · 分析   │
└──────────────────┘                          └───────┬─────────────┬───────┘
                                                      │ JDBC        │ 轮询任务表
                                              ┌───────▼──────┐  ┌───▼─────────────────┐
                                              │  MySQL 8.0   │  │ JudgeSupervisor      │
                                              │  11 张表      │  │ 守护 / 限并发 / 重放  │
                                              └──────────────┘  └───┬─────────────────┘
                                                                    │ docker run
                                                            ┌───────▼──────────────┐
                                                            │ 判题容器 JDK 17       │
                                                            │ 禁网 · 只读 · 资源限额 │
                                                            └──────────────────────┘

服务端 ──(旁路，按需)──▶ DeepSeek / 任意 OpenAI 兼容接口
```

判题主链路不依赖 AI：AI 超时或不可用时，判题结果照常返回。

## 目录结构

```text
OJSystem
├── common/     跨端共用：实体、枚举、协议 DTO、JSON 工具
├── server/     HTTP 路由、认证会话、SSE、判题沙箱、DAO、SQL 脚本
├── client/     JavaFX 登录页、学生端、教师端、SSE 连接管理
├── docs/       协议文档、决策记录、沙箱对抗报告
├── specs/      需求判定条件、验证方式、非目标清单
├── skills/     判题沙箱、题目包、AI 分析等技能文件
├── samples/    A+B 的生成器模式与导入模式示例
└── scripts/    沙箱初始化脚本
```

## 快速开始

### 1. 环境要求

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 17 及以上 | 本机用 21 构建，产物目标 17 |
| Maven | 3.8+ | 多模块构建 |
| MySQL | 8.0 | 建议本机 3306 |
| Docker Desktop | 任意近期版本 | 判题需要；未启动时判题返回 `SANDBOX_NOT_READY` |

> Windows PowerShell 若出现中文乱码，先执行 `chcp 65001`。下文命令默认在仓库根目录 `OJSystem` 下执行。

### 2. 获取源码

```bash
git clone https://github.com/Holidaychicken3/OJSystem.git
cd OJSystem
```

### 3. 初始化数据库

**本机开发最简方式**（直接用 root，跳过双账号）：

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS ojsystem CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
mysql -u root -p ojsystem < server/src/main/resources/db/01_schema.sql
mysql -u root -p ojsystem < server/src/main/resources/db/03_s5_teacher.sql
mysql -u root -p ojsystem < server/src/main/resources/db/04_s6_student.sql
```

PowerShell 不支持 `<` 重定向，改用：

```powershell
cmd /c "mysql -u root -p ojsystem < server\src\main\resources\db\01_schema.sql"
cmd /c "mysql -u root -p ojsystem < server\src\main\resources\db\03_s5_teacher.sql"
cmd /c "mysql -u root -p ojsystem < server\src\main\resources\db\04_s6_student.sql"
```

三个脚本均可重复执行。**生产部署建议**先改好 [00_create_database.sql](server/src/main/resources/db/00_create_database.sql) 里的 `CHANGE_ME_*` 密码，用它创建 `ojsystem_app`（仅 DML）与 `ojsystem_ddl`（DDL）双账号，再用 DDL 账号执行上面的建表脚本。

### 4. 配置

所有可变项集中在一个文件里，复制模板后直接修改：

```bash
cp config/ojsystem.properties.example config/ojsystem.properties
```

用编辑器打开 `config/ojsystem.properties`，至少填写：

```properties
SERVER_PORT=8080
OJS_SERVER_URL=http://localhost:8080
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_USER=root
MYSQL_PASSWORD=你的数据库密码
OJS_DB_NAME=ojsystem
OJS_AI_API_KEY=你的AI密钥
```

`config/ojsystem.properties` 已被 `.gitignore` 忽略，不会提交到仓库。程序按「JVM 系统属性 > 配置文件 > 环境变量 > 默认值」读取：日常只改配置文件即可；环境变量只在对应配置项缺失时兜底。

也可以用 `-Dojsystem.config=/path/to/ojsystem.properties` 指定其他配置文件，或用 `OJS_CONFIG_FILE` 环境变量指定。

### 5. 构建

```bash
mvn clean install -DskipTests
```

首次部署建议先跳过测试，把服务跑起来。测试用法见下文「测试」。

### 6. 启动服务端

```bash
mvn -pl server exec:java
```

默认监听 `8080`，验证：

```bash
curl http://localhost:8080/api/health
```

期望：

```json
{"status":"UP","app":"OJSystem","version":"0.1.0"}
```

换端口：

```bash
mvn -pl server exec:java "-Dserver.port=9090"
```

### 7. 准备判题镜像

```bash
docker pull eclipse-temurin:17-jdk
docker run --rm hello-world
```

Docker 未启动或镜像缺失时，服务端仍可登录、出题、浏览题目，但提交会停在 `SYSTEM_ERROR` / `SANDBOX_NOT_READY`。判题默认并发 2、单用例 1000 ms、内存 256 MB、输出 1 MB。

### 8. 启动客户端

源码方式：

```bash
mvn -pl client javafx:run
```

服务端不在默认地址时，改 `config/ojsystem.properties` 里的 `OJS_SERVER_URL`，或临时覆盖：

```bash
mvn -pl client javafx:run "-Dojsystem.server.url=http://192.168.1.10:8080"
```

Windows 也可直接运行已构建的安装包或免安装版（见 `dist/`，该目录不随仓库提交）。

### 9. 注册与登录

客户端登录页点击「没有账号？注册」：

- 学生：选择学生、填学号、班级、密码（6~64 位）
- 教师：选择教师、填工号、密码

注册成功后自动登录。`02_init_data.sql` 里的演示账号默认是 disabled，不能直接登录，属于占位数据。

> 当前注册是开放的，适合课程与内网演示。公网部署前应限制注册入口或增加教师审批。

### 10. 部署到服务器

Ubuntu + MySQL + Docker 的完整步骤（防火墙、systemd、客户端连接）见 [docs/deploy-linux.md](docs/deploy-linux.md)。核心只有三步：按第 3 步建库、按第 4 步改 `OJS_SERVER_URL` 与数据库地址、把服务端注册为 systemd 服务。

不要把 8080 端口对所有公网 IP 开放，建议只放行自己的访问地址。

## 使用教程

### 学生：从选题到看结果

1. 登录后进入题目列表，按知识点、难度、完成状态筛选。
2. 打开题目，左侧阅读 Markdown 题面，右侧编写 Java 代码；草稿每 30 秒自动保存。
3. 点击提交，结果面板实时显示排队、判题中、完成状态；断网重连后会补拉状态。
4. 判题结束后查看每个用例的耗时、内存与失败类型。
5. 失败时可点击「查看 AI 分析」（默认收起，不点击不调用模型），获得错误定位与修改方向。
6. 在提交历史中对比多次提交。

### 教师：五步出题

进入「题目管理」→ 新建题目，按向导完成：

| 步骤 | 内容 |
| --- | --- |
| 1 基本信息 | 标题、题面 Markdown、难度、知识点 |
| 2 版本管理 | 选择「导入用例」或「生成器生成」，创建版本 |
| 3 限制 | 时间、内存、输出上限 |
| 4 脚本与数据 | 上传用例或生成器；生成标准输出并体检，失败会定位到具体用例 |
| 5 确认与发布 | 核对信息并发布，发布后版本只读 |

要点：

- 导入用例文件名必须是 `case1.in` / `case1.out`、`case2.in` / `case2.out`……从 1 开始、不补零，必须成对。
- 生成器只接受单个 `.java` 文件，不能带 `package`，必须能编译并包含 `main`。
- 体检会把参考解跑一遍，产出标准输出；不通过则不能发布。
- 已发布版本不能修改，需要新建版本。
- 发布后可在「提交记录」按题目查看学生提交，在「讲题队列」查看失败率 ≥ 30% 的题目。

示例题目在 [samples/a-plus-b](samples/a-plus-b)（生成器模式）与 [samples/a-plus-b-import](samples/a-plus-b-import)（导入模式）。

## 配置参考

以下配置项都可以写进 `config/ojsystem.properties`，也支持同名环境变量或 JVM 系统属性覆盖。

### 核心

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `MYSQL_HOST` / `MYSQL_PORT` | `localhost` / `3306` | 数据库地址 |
| `MYSQL_USER` / `MYSQL_PASSWORD` | `root` / 必填 | 数据库账号 |
| `OJS_DB_NAME` | `ojsystem` | 业务库名 |
| `OJS_SESSION_TTL_MINUTES` | `480` | 会话有效期（内存会话，重启后需重新登录） |
| `OJS_SSE_HEARTBEAT_SECONDS` | `10` | SSE 心跳间隔，需 ≤ 15 |
| `OJS_SERVER_URL` | `http://localhost:8080` | 客户端默认服务地址 |

### 判题

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `OJS_JUDGE_BACKEND` | `container` | `container`；`process` 需先准备独立 JRE 与防火墙规则 |
| `OJS_JUDGE_CONTAINER_IMAGE` | `eclipse-temurin:17-jdk` | 判题镜像 |
| `OJS_JUDGE_CONCURRENCY` | `2` | 同时判题数 |
| `OJS_JUDGE_TIME_LIMIT_MS` | `1000` | 兜底超时 |
| `OJS_JUDGE_MEMORY_LIMIT_MB` | `256` | 兜底内存上限 |
| `OJS_JUDGE_OUTPUT_LIMIT_BYTES` | `1048576` | stdout 上限 |
| `OJS_JUDGE_WORKER_ENABLED` | `true` | 是否随服务端拉起判题进程 |
| `OJS_JUDGE_MAX_RETRIES` | `3` | 单提交最大判题记录数 |

### AI 分析

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `OJS_AI_ENABLED` | `true` | `false` 时任务直接失败（`AI_DISABLED`） |
| `OJS_AI_BASE_URL` | `https://api.deepseek.com` | OpenAI 兼容端点 |
| `OJS_AI_API_KEY` | 空 | 为空时回退 `DEEPSEEK_API_MYKEY` |
| `OJS_AI_MODEL` | `deepseek-flash` | 模型名 |
| `OJS_AI_TIMEOUT_SECONDS` | `60` | 单次调用超时 |
| `OJS_AI_MAX_RETRIES` | `1` | 5xx / 连接失败重试次数 |
| `OJS_AI_CONCURRENCY` | `2` | 分析并发数 |

```powershell
$env:OJS_AI_API_KEY="sk-..."
```

没有配置 Key 时，判题不受影响，AI 面板提示「暂不可用」。

更细的接口、状态机与校验规则见 [docs/protocol.md](docs/protocol.md)，关键取舍见 [docs/decisions.md](docs/decisions.md)。

## 测试

```bash
mvn test
```

- 测试需要 MySQL 可用，读取同一份 `config/ojsystem.properties`（或环境变量），并会自动创建 `ojsystem_test` 库（账号需有建库权限）。
- 沙箱未就绪时，依赖 Docker 的用例按 JUnit `Assumptions` 跳过，不会误报失败。
- 只跑单个模块：`mvn -pl server test`。

## 常见问题

**服务端起不来，提示数据库不可用**
检查 MySQL 是否启动、`config/ojsystem.properties` 中的 `MYSQL_*` 是否填写正确、库名是否为 `ojsystem`。服务端日志会打印具体连接错误。

**客户端提示「无法连接服务端」**
确认服务端已启动且端口一致；远程访问时用 `-Dojsystem.server.url=http://IP:8080`，并检查防火墙。

**提交后一直排队或报 `SANDBOX_NOT_READY`**
启动 Docker Desktop（WSL2 后端），执行 `docker pull eclipse-temurin:17-jdk`，再确认 `docker run --rm hello-world` 正常。

**登录演示账号失败**
`02_init_data.sql` 的账号是 disabled 占位数据，请通过客户端注册新账号。

**端口被占用**
用 `-Dserver.port=9090` 换端口，客户端同步改服务地址。

**中文乱码**
PowerShell 执行 `chcp 65001`；数据库确认使用 `utf8mb4`。

## 参与贡献

欢迎提交 Issue 与 Pull Request。改动前建议先读：

- [specs/README.md](specs/README.md)：需求判定条件与验证方式
- [docs/decisions.md](docs/decisions.md)：技术选型与取舍记录
- [docs/protocol.md](docs/protocol.md)：接口与事件协议

提交前请确保 `mvn test` 通过，并在 PR 中附上验证命令与结果。

## License

[MIT License](LICENSE) © 2026 Fangnan Zhou
