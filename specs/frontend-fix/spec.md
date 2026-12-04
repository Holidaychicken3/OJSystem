# 前端 18 条问题修复规格

## 1. 目标与范围

修复 `d:\TraeProjects\JavaProject\前端问题.txt` 中 18 条问题，覆盖：

- 登录页与主界面框架（1、2、4、10、11）
- 学生题目列表与作答页（3、5、6、8、9）
- 全局主题与代码编辑器（7）
- 教师题目发布向导（12、13、15、16、17）
- 文案统一（14、18）

服务端只做必要修改：修复判题子进程启动、放宽生成模式校验、中文化校验文案。不新增数据库列，不改协议字段结构（样例通过约定格式复用 `sampleMd`）。

## 2. 全局决策

### 2.1 主题（问题 7）

- `Theme` 中颜色常量由 `static final` 改为 `static`，新增 `isDark()`、`apply(boolean dark)`、`detectSystemDark()`、`applyTo(Parent root)`。
- 启动时 `ClientApp.start()` 先调用 `Theme.apply(Theme.detectSystemDark())`，再选择 `PrimerDark` / `PrimerLight` 用户代理样式。
- Windows 暗色检测：执行 `reg query HKCU\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize /v AppsUseLightTheme`，输出 `0x0` 为暗色；失败默认浅色，超时 1 秒。
- `oj.css` 改为浅色为默认，增加 `.theme-dark` 覆盖；`Theme.applyTo` 给根节点添加/移除 `theme-dark` 类。
- 代码编辑区不再固定黑底：`ProblemWorkspaceView` 使用 `Theme.CODE_BG/CODE_TEXT`；`oj.css` 浅色下为白底深字，暗色下为深底浅字。
- `MarkdownView.renderHtml` 使用当前 `Theme` 调色板；保留静态纯函数形态，测试默认浅色。

### 2.2 标题与图标（问题 10）

- `AppInfo.NAME` 改为 `智能编程教学平台`；`ARTIFACT` 保持 `OJSystem` 不变（健康检查等协议文本）。
- `LoginView`、`MainView`、`ClientApp` 窗口标题统一使用 `AppInfo.NAME`。
- `ClientApp` 新增 `buildAppIcon()`：用 `Canvas` 64×64 绘制圆角主色底 + 白色“智”，`snapshot` 后 `stage.getIcons().add(...)`，不引入二进制资源。

### 2.3 区间符号与文案（14、18）

- 所有界面提示中的 `..` 改为 `~`：`1~100`、`1~50`、`16~1024`、`1~10000`、`1~1000` 等。
- 服务端校验文案去掉字段名前缀与英文，改为完整中文句子（见 6.3）。

### 2.4 状态中文映射

`StatusText.text` 增加：

- `DRAFT → 草稿`、`CHECKED → 已校验`、`PUBLISHED → 已发布`
- `GENERATED → 程序生成`、`IMPORTED → 导入数据`

教师向导所有状态、数据来源展示都走该映射，不再直接显示英文。

## 3. 登录页（1、11）

文件：`client/.../view/LoginView.java`、`client/.../ClientApp.java`

### 3.1 布局

- `LoginView` 构造函数改为 `LoginView(Actions actions)`，删除 `serverAddress` 参数与底部服务地址/“重新连接”常驻区域。
- 页面改为宽幅横向卡片：`HBox`（左侧品牌区：产品名、副标题；右侧表单区：账号、密码、登录、消息），卡片 `maxWidth=820`，居中，避免“横屏内做竖屏”。
- 左上角放 `Button` + `FontIcon(Feather.REFRESH)`，`Tooltip` 为“刷新连接”，透明背景，点击调用 `actions.onReconnect()`。
- 移除版本号展示。

### 3.2 刷新保留输入

- `ClientApp.showLogin` 不再每次新建视图：`loginView == null` 时才创建，否则复用并调用 `setBusy(false)`、`showMessage(...)`。
- `bootstrap()` 刷新时只禁用按钮（`setBusy(true)`），不清空 `accountField/passwordField`；结束后恢复。
- 连接失败才显示中文错误；连接成功不显示服务状态。

### 3.3 退出提示（11）

- `ClientApp.logout()` 中 `showLogin("已安全退出", false)` 改为 `showLogin("", false)`。

## 4. 主界面框架（2、4）

文件：`client/.../view/MainView.java`、`client/.../ClientApp.java`

- 删除顶部 `versionSummary`（`v0.1.0 · 服务端 0.1.0`），删除 `setServerVersion` 与构造参数 `serverVersion`，同步修改 `ClientApp.enterMain`。
- 删除欢迎页里的“客户端版本/服务端版本”两行。
- 连接状态区域仅在 `DISCONNECTED` 时显示：文案“服务连接异常，请检查网络后重试”，右侧“重新连接”按钮；`CONNECTING/CONNECTED` 时隐藏且不占位。
- “安全退出”按钮文本改为“退出”。
- 学生侧栏删除“学生功能”小标题，仅保留“题目练习”“我的提交”。

## 5. 学生题目列表（3、9）

文件：`client/.../student/StudentProblemListView.java`

- 删除知识点 `ComboBox`，改为：
  - 标签搜索 `TextField`（提示“搜索标签”）。
  - `FlowPane` 标签筛选芯片，使用 `ToggleButton`；支持多选。
  - 首次加载调用 `api.listProblems(null, null, null)` 缓存全部题目，客户端按标题/标签搜索、选中标签、难度、状态联合过滤。
  - 多标签采用“全部包含”过滤；无选中标签不过滤。
- 刷新按钮重新拉取全部数据并重建标签芯片。
- 每行 `row.setCursor(Cursor.HAND)`。

## 6. 学生作答页（6、8）

文件：`client/.../student/ProblemWorkspaceView.java`、`client/.../student/SubmissionResultPanel.java`、`client/.../ui/StatusBadge.java`、新增 `client/.../ui/ProblemStatement.java`

### 6.1 题面清洗（6）

新增 `ProblemStatement.cleanForDisplay(String markdown)`：

1. 删除 `<script ...>...</script>`、`<style ...>...</style>` 块。
2. 删除其余 HTML 标签文本（`<[^>]+>`）。
3. 删除包含 `System.out.print` 的 Markdown 围栏代码块（答案代码）。
4. 从第一个匹配 `^#{0,6}\s*(输入输出样例|输入输出示例|样例|示例代码|参考代码|参考答案)` 的行开始截断。
5. 去尾部空白。

`ProblemWorkspaceView.apply` 对 `detail.statementMd()` 先清洗再 `markdown.setMarkdown(...)`。

### 6.2 样例拆分与复制（6）

新增 `ProblemStatement.SampleSections parse(String sampleMd)` 与 `join(String input, String output)`：

- 优先识别 `【输入样例】`、`【输出样例】` 标记。
- 其次识别行首“输入样例/输入/输入数据”“输出样例/输出/输出数据”。
- 无法拆分时整体作为输入样例，输出为空。
- 教师向导保存时使用 `join`；旧数据用降级规则。
- 左栏结构改为：标题、难度与标签、题目描述、输入说明、输出说明、输入样例、输出样例。
- 输入/输出样例各自为 `VBox`：标题行 + 复制按钮（`Clipboard`）+ 只读等宽 `TextArea`，带边框圆角；空输出时隐藏输出样例区。
- 删除左栏底部“限制”分区。

### 6.3 右上角限制提示（6）

- 顶部栏右侧显示 `时间限制 {t} ms · 内存限制 {m} MB`，不显示题目来源。
- 删除 `dataSourceText` 及底部限制标签。

### 6.4 修复滚轮（6）

- `leftPane()` 保存 `ScrollPane leftScroll` 字段。
- 在 `markdown` 上安装 `ScrollEvent.SCROLL` 事件过滤器：按 `deltaY / (contentHeight - viewportHeight)` 调整 `leftScroll.setVvalue(...)` 并 `consume()`，保证光标在题面 WebView 上时滚轮滚动整页。

### 6.5 判题轮询与手动刷新（8）

`ProblemWorkspaceView`：

- 新增 `Timeline judgePoll`、`long judgePollStartedAt`、常量 `JUDGE_POLL_TIMEOUT_MS = 120_000`。
- 提交成功后若状态非终态，启动 `Timeline` 每 1.5 秒调用 `fetchResult(false)`。
- `fetchResult`：
  - 成功：更新 `lastStatus`；终态则 `stopJudgePolling()` 并 `showResult`；非终态 `showStatus`。
  - 超过 120 秒停止轮询，提示“判题超时，可点击刷新重试”，不标记系统错误。
- `handleSubmissionEvent` 收到终态时停止轮询。
- `dispose()`、返回列表、切换题目时停止轮询。
- `resultPanel.setOnRefresh(this::refreshStatus)`。

`SubmissionResultPanel`：

- 头部右侧新增“刷新”按钮，`submissionId > 0` 且非空闲时可见；点击触发外部回调。
- `showStatus/showResult/showPlaceholder` 重建头部时保留刷新按钮。
- 只读历史面板不显示刷新按钮。

`StatusBadge`：

- 判题中状态（`CREATED/QUEUED/COMPILING/RUNNING/JUDGING`）给 `FontIcon` 加 `RotateTransition`（1 秒线性循环 0→360°）；切换到终态时停止并复位。

## 7. 判题服务端根因（8）

文件：`server/.../judge/JudgeSupervisor.java`

- 重写 `command()`：
  1. 收集 `System.getProperty("java.class.path")` 的分号分隔项。
  2. 从 `JudgeWorker.class.getClassLoader()` 与线程上下文类加载器向上遍历，若为 `URLClassLoader`，收集所有 `file:` URL 转本地路径。
  3. 加入 `JudgeWorker.class.getProtectionDomain().getCodeSource().getLocation()`。
  4. 用 `LinkedHashSet` 去重，`File.pathSeparator` 拼接。
- 启动子进程命令仍为 `java -Dfile.encoding=UTF-8 -cp <classpath> com.ojsystem.server.judge.JudgeWorker`。
- 启动日志增加 classpath 条目数，便于确认。
- 验证：重启服务端后日志出现 `Judge worker started`，不再出现 `ClassNotFoundException`；提交不再停留 `QUEUED`。

## 8. Toast 居中（5）

文件：`client/.../ui/Toast.java`

- 先 `popup.show(window, window.getX(), window.getY())`，再根据 `card.getWidth()` 计算 `x = window.getX() + (window.getWidth() - width) / 2`，`y = window.getY() + 72`，调用 `popup.setX/popup.setY`。
- 卡片设置 `setMinWidth(360)`，保证同类提示等宽观感。
- 保留成功/警告 3 秒自动关闭、错误手动关闭。

## 9. 教师向导（12、13、15、16、17）

文件：`client/.../teacher/ProblemWizardView.java`

### 9.1 步骤与跳转（17）

- `STEP_TITLES = {"基本信息","数据来源","脚本与数据","限制","确认与发布"}`，删除“固化”。
- 删除步骤标签的 `setOnMouseClicked`，只允许“上一步/下一步”按钮切换。

### 9.2 基本信息（12）

- 字段：标题、Markdown 题面、输入说明、输出说明、输入样例、输出样例、数据规模、知识点、难度。
- 样例：`inputSampleArea`、`outputSampleArea`，保存时 `ProblemStatement.join` 写入 `sampleMd`；加载时 `parse` 回填。
- 数据规模：`dataScaleArea`，保存时以 `## 数据规模` 章节追加到 `statementMd` 末尾；加载时从 `statementMd` 截取并移除该章节。
- 知识点标签编辑器：
  - `TextField tagInputField` + “添加”按钮 + `FlowPane tagChips`，每个标签带“×”删除。
  - `FlowPane knownTagsBox` 展示已有标签，点击加入（已有标签来自 `api.listProblems()` 汇总，异步加载）。
  - 允许 0 个标签，保存为逗号分隔字符串；空串提交。
- 难度 `ComboBox` 显示“简单/中等/困难”，映射 `EASY/MEDIUM/HARD`。
- 标题提示改为 `1~100 个字符`。

### 9.3 数据来源与脚本（13、15）

- 只保留生成模式：
  - 删除导入/生成单选按钮、导入文件选择、导入预览、导入用例表格。
  - 步骤 2 显示固定说明“系统使用生成器脚本生成多组输入，并用参考解生成标准输出”，按钮“创建版本/新建版本”，`dataSource` 固定 `GENERATED`。
- 步骤 3 只保留：GENERATOR、REFERENCE 两个脚本上传；生成数据；“生成标准输出并体检”；用例表格。
- 删除 CHECKER 上传与“一致性检查”按钮（问题 13）。
- `missingRoles()` 只检查 `GENERATOR`、`REFERENCE`。
- 生成说明注明生成器参数为 `(随机种子, 用例编号)`，不同编号可生成不同规模数据，支持多组不同规模用例。

### 9.4 限制（15）

- 时间 `1~10000 ms`、内存 `16~1024 MB`、用例数 `1~50`、随机种子。
- 删除“固化”分区、`freezeButton`、`reopenButton` 及“固化状态”文案。
- 版本为 `CHECKED` 时若用户修改限制或重新生成，先调用 `api.reopen(versionId)` 回到 `DRAFT` 再执行，不向用户暴露“固化/重新编辑”概念。

### 9.5 自动校验与自动固化（13、15）

- “生成标准输出并体检”调用 `api.healthCheck`；成功后立即调用 `api.freeze`，版本进入 `CHECKED`，提示“数据已生成并校验完成”。
- 不展示“固化”动作与状态。

### 9.6 确认与发布（16）

- 删除 `confirmBox`。
- 发布按钮启用条件（全部满足）：
  - `version != null` 且状态非 `PUBLISHED`
  - `version.status() == CHECKED`
  - `version.caseCount() > 0` 且用例数一致
  - `healthCheckPassed == true`
  - `dataHash` 非空且为 SHA-256
- 未满足时下方用中文列出缺失条件，例如“请先生成测试数据并通过体检”。
- 点击发布仍调用 `api.publish(versionId, true)`。

### 9.7 错误提示中文化（18）

- 服务端校验改为中文（见 10.2）。
- 客户端 `markFieldError` 改为匹配中文关键词：标题、题面、输入说明、输出说明、样例、知识点。
- 所有提示去掉 `KnowledgePoints：不能为空` 这类字段名混排。

## 10. 服务端改动

### 10.1 判题子进程

见第 7 节，仅改 `JudgeSupervisor.command()`。

### 10.2 题目校验与发布前置

文件：`server/.../teacher/TeacherProblemService.java`

- `validateProblem`：
  - 标题为空 → `标题不能为空`
  - 标题超长 → `标题不能超过 100 个字符`
  - 题面为空 → `题面不能为空`
  - 输入说明为空 → `输入说明不能为空`
  - 输出说明为空 → `输出说明不能为空`
  - 样例为空 → `样例不能为空`
  - 知识点改为可选，不再校验。
  - 难度为空或不在 `EASY/MEDIUM/HARD` → `难度必须为简单、中等或困难之一`。
- `requireRange` 改为中文：
  - `时间限制必须在 1~10000 毫秒之间`
  - `内存限制必须在 16~1024 兆字节之间`
  - `用例数量必须在 1~50 之间`
- `precheckFailures`：
  - `GENERATED` 版本不再要求 `checkerCheckPassed`，只要求 `healthCheckPassed`、用例数一致、`dataHash` 有效、状态 `CHECKED`。
  - `IMPORTED` 保持原逻辑。
- 发布仍要求 `confirmed == true`（客户端隐式传 true）。

### 10.3 自动固化兼容

文件：`server/.../teacher/DataPipelineService.java`

- `freeze`：`GENERATED` 版本跳过 `checkerCheckPassed` 校验，仅要求 `healthCheckPassed`、用例数一致。

### 10.4 “..” 文案

- 服务端错误文案统一使用 `~`。

## 11. 兼容性与数据结构

- 不新增数据库列。
- `sampleMd` 继续使用 TEXT，教师端新数据采用：

```
【输入样例】
...
【输出样例】
...
```

- 旧数据无标记时按 6.2 降级拆分。
- 数据规模写入 `statementMd` 的 `## 数据规模` 章节，学生端直接渲染为题面一部分。
- 历史导入模式服务端接口保留，仅客户端不再暴露；旧版本数据仍可展示。

## 12. 验证

1. 编译：
   - `mvn -q -pl client -am compile`
   - `mvn -q -pl server -am compile`
2. 测试：
   - 设置 `MYSQL_PASSWORD` 后 `mvn -q test`；修复受文案/构造签名影响的既有测试。
3. 新增单元测试：
   - `ProblemStatementTest`：脚本清洗、答案代码块删除、样例截断、样例拆分/合并、数据规模解析。
   - `ThemeTest`：`apply(true/false)` 后颜色切换、`isDark`。
4. 手工/接口验证：
   - 重启服务端，确认日志 `Judge worker started`。
   - 学生提交后状态从“排队中”自动推进到终态；等待期间状态图标旋转；右上角“刷新”可手动拉取。
   - 登录页刷新保留账号密码；主界面无版本号、无“已连接”。
   - 题面无重复样例、无 `<script>`、无答案代码；输入/输出样例可复制。
   - 教师向导仅生成模式；无“固化”和勾选框；条件满足后发布按钮可用；全程中文。
   - 切换 Windows 浅色/深色后重启客户端，整体界面与代码框主题一致。

## 13. 风险与回滚

- 题面截断规则可能误删正常题面中的“样例”章节：缓解方式是教师把样例放到独立样例字段；规则仅作用于展示，不改库。
- `Theme` 常量可变后，若有测试或代码把它们用于注解/常量表达式会编译失败；实施时 grep `Theme.` 静态常量引用并修正。
- `MainView` 构造签名变更会影响调用点与测试；同步修改。
- 自动 `reopen` 需要服务端允许 `CHECKED → DRAFT`，现有接口已支持。
- 判题子进程类路径修复依赖 `URLClassLoader` 检测；若仍失败，回退方案为使用 `exec:exec` 启动，需在 README 注明。

## 14. 待确认

- 是否接受“客户端自动截断题面中的样例/答案章节”的展示策略（不改库）。
- 是否接受“生成模式自动体检后自动固化，不展示固化按钮”的流程。
