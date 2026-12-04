# 前端 18 条问题修复任务清单

> 规格：`specs/frontend-fix/spec.md`
> 执行顺序按依赖排列，每批完成后编译验证。

## 批次 A：全局基础（Theme、标题、图标、Toast、状态文案）

- [x] A1 改造 `client/.../ui/Theme.java`
  - 颜色常量改为可变 `static`，增加 `isDark()`、`apply(boolean)`、`detectSystemDark()`、`applyTo(Parent)`。
  - 增加深色/浅色调色板，代码区颜色进入 Theme。
  - 验收：`Theme.apply(true)` 后 `BACKGROUND/SURFACE/TEXT_PRIMARY/CODE_BG` 均为深色值。
- [x] A2 改造 `client/.../ClientApp.java` 启动主题
  - 启动时 `Theme.apply(Theme.detectSystemDark())`，选择 `PrimerDark/PrimerLight`。
  - 根节点切换后调用 `Theme.applyTo`。
- [x] A3 重写 `client/src/main/resources/css/oj.css`
  - 浅色默认，增加 `.theme-dark` 覆盖：根背景、代码区、行号、关键字/字符串/注释/数字、表格、分隔条。
  - 验收：白/黑主题下代码框与页面一致，无黑底白字突兀。
- [x] A4 改 `common/.../AppInfo.java`
  - `NAME = "智能编程教学平台"`，`ARTIFACT` 不变。
- [x] A5 `ClientApp` 增加程序图标
  - `buildAppIcon()` 使用 Canvas 绘制“智”并设置 `stage.getIcons()`。
- [x] A6 改造 `client/.../ui/Toast.java`
  - 提示框水平居中、最小宽度 360；保留成功/警告 3 秒、错误手动关闭。
- [x] A7 改造 `client/.../ui/StatusBadge.java`
  - 判题中状态图标持续旋转；终态停止并复位。
- [x] A8 扩展 `client/.../ui/StatusText.java`
  - 增加 DRAFT/CHECKED/PUBLISHED、GENERATED/IMPORTED 中文映射。
- [x] A9 全量替换区间 `..` 为 `~`
  - 客户端提示与服务端 `requireRange` 文案。
- [x] A10 编译验证
  - `mvn -q -pl client -am compile`
  - `mvn -q -pl server -am compile`

## 批次 B：登录页与主框架（1、2、4、11）

- [x] B1 重写 `client/.../view/LoginView.java`
  - 删除服务地址与“重新连接”常驻区，改宽幅横向卡片。
  - 左上角刷新图标，调用 `onReconnect`，保留账号密码。
  - 标题使用 `AppInfo.NAME`。
- [x] B2 修改 `ClientApp` 登录视图生命周期
  - `showLogin` 复用已有 `LoginView`；刷新不重建、不清空输入。
  - 连接成功不提示状态；失败显示中文错误。
  - `logout()` 不再显示“已安全退出”。
- [x] B3 修改 `client/.../view/MainView.java`
  - 删除 `versionSummary`、`setServerVersion`、构造参数 `serverVersion`。
  - 连接状态仅 `DISCONNECTED` 时显示；隐藏“已连接”绿点与灰字。
  - “安全退出”改“退出”；删除“学生功能”小标题。
  - 欢迎页删除客户端/服务端版本行。
- [x] B4 同步 `ClientApp.enterMain` 的 `MainView` 构造调用。
- [x] B5 编译验证。

## 批次 C：学生题目列表（3、9）

- [x] C1 改造 `StudentProblemListView`
  - 删除知识点下拉，增加标签搜索框 + 多选标签芯片。
  - 一次加载全部题目，客户端按标题/标签/难度/状态过滤。
  - 多标签“全部包含”。
- [x] C2 题目行设置 `Cursor.HAND`。
- [x] C3 编译验证。

## 批次 D：学生作答页与判题（6、8）

- [x] D1 新增 `client/.../ui/ProblemStatement.java`
  - `cleanForDisplay`：删除 script/style、HTML 标签、含 `System.out.print` 的代码块，截断样例/答案章节。
  - `parse/join`：`【输入样例】/【输出样例】` 与中文行首降级规则。
  - `extractDataScale/withDataScale`：`## 数据规模` 章节读写。
- [x] D2 改造 `ProblemWorkspaceView` 左栏
  - 顶部标题 + 难度/标签；题目描述用清洗后的 Markdown。
  - 输入样例、输出样例各自框起并带复制按钮。
  - 删除底部“限制”，右上角显示时间/内存限制。
- [x] D3 修复题面滚轮
  - WebView 上的 `ScrollEvent.SCROLL` 转发给左栏 `ScrollPane` 并 consume。
- [x] D4 增加判题轮询
  - 提交后非终态每 1.5 秒查询结果，终态停止；120 秒超时提示可刷新。
  - SSE 终态停止轮询；离开页面停止。
- [x] D5 改造 `SubmissionResultPanel`
  - 头部“刷新”按钮，仅非只读且有提交时显示，点击回调 `refreshStatus`。
  - 判题中保持状态更新。
- [x] D6 修复 `JudgeSupervisor.command()`
  - 合并 `java.class.path`、`URLClassLoader` URL、`JudgeWorker` code source，去重后作为 `-cp`。
- [x] D7 单元测试 `ProblemStatementTest`。
- [x] D8 编译并重启服务端验证判题
  - 日志无 `ClassNotFoundException`，提交可到终态。

## 批次 E：教师向导（12、13、15、16、17、18）

- [x] E1 改造步骤定义与导航
  - 删除“固化”，步骤标题：基本信息/数据来源/脚本与数据/限制/确认与发布。
  - 删除步骤标签点击跳转，仅保留上一步/下一步。
- [x] E2 步骤 1 基本信息
  - 输入样例、输出样例、数据规模字段。
  - 知识点标签编辑器：输入创建、芯片删除、已有标签点击添加、允许 0 个。
  - 难度中文显示与映射。
  - 标题提示 `1~100 个字符`。
- [x] E3 步骤 2 数据来源
  - 删除导入模式 UI，固定生成模式；保留创建/新建版本。
- [x] E4 步骤 3 脚本与数据
  - 仅 GENERATOR、REFERENCE；删除 CHECKER 与一致性检查。
  - 生成数据、生成标准输出并体检。
- [x] E5 步骤 4 限制
  - 删除固化/重新编辑 UI；CHECKED 时修改前自动 `reopen`。
  - 区间文案改 `~`。
- [x] E6 自动固化
  - 体检成功后自动 `api.freeze`，版本变 CHECKED，提示“数据已生成并校验完成”。
- [x] E7 步骤 5 发布
  - 删除确认勾选框。
  - 发布按钮按状态/用例数/体检/hash 条件启用，缺失条件中文提示。
- [x] E8 错误提示中文化
  - 向导字段错误匹配中文关键词；服务端文案同步。
- [x] E9 服务端校验与发布前置
  - `TeacherProblemService` 中文文案、知识点可选、生成模式不要求 CHECKER。
  - `DataPipelineService.freeze` 生成模式跳过 CHECKER 校验。
- [x] E10 编译与测试
  - `mvn -q -pl server -am compile`
  - `mvn -q -pl client -am compile`
  - 更新受影响的既有测试断言。

## 批次 F：回归与交付

- [x] F1 全量测试：设置 `MYSQL_PASSWORD` 后 `mvn -q test`。
- [x] F2 契约/历史测试核对：更新错误文案、`MainView` 构造、Theme 常量引用。
- [x] F3 启动验证
  - 停止旧服务端，重新 `mvn -pl server exec:java`。
  - `mvn -pl client javafx:run` 登录并走查 18 条。
- [x] F4 走查清单
  - 登录页刷新保留输入、无服务地址常驻。
  - 学生主页无版本号/已连接；退出文案正确。
  - 题面无重复样例/script/答案代码；样例可复制；滚轮可用。
  - 判题自动推进、图标旋转、手动刷新可用。
  - 教师向导全中文、仅生成模式、无固化/勾选框、发布条件正确。
  - 系统深浅色切换后整体主题一致。

## 完成标准

- 18 条问题逐条满足 `spec.md` 第 3~10 节。
- `mvn test` 通过，客户端与服务端均可启动。
- 提交一次学生代码可完整判题到终态。
