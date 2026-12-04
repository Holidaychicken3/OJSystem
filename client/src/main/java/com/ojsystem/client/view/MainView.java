package com.ojsystem.client.view;

import com.ojsystem.client.net.ConnectionManager;
import com.ojsystem.client.student.DraftStore;
import com.ojsystem.client.student.ProblemWorkspaceView;
import com.ojsystem.client.student.StudentApiClient;
import com.ojsystem.client.student.StudentChecklistView;
import com.ojsystem.client.student.StudentProblemListView;
import com.ojsystem.client.student.SubmissionHistoryView;
import com.ojsystem.client.teacher.TalkQueueView;
import com.ojsystem.client.teacher.TeacherApiClient;
import com.ojsystem.client.teacher.TeachingAnalysisView;
import com.ojsystem.client.teacher.TeacherProblemView;
import com.ojsystem.client.teacher.TeacherSubmissionView;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.AppInfo;
import com.ojsystem.common.api.UserProfile;
import com.ojsystem.common.protocol.ServerEvent;
import java.util.Map;
import java.util.concurrent.Executor;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** 登录后的主界面：身份信息、连接状态、教师功能入口与可切换内容区。 */
public final class MainView extends BorderPane {

    public interface Actions {
        void onLogout();

        void onReconnect();
    }

    private final Actions actions;
    private final TeacherApiClient teacherApi;
    private final StudentApiClient studentApi;
    private final Executor teacherWorkers;
    private final DraftStore drafts;

    private final Label connectionLabel = new Label();
    private final Button reconnectButton = new Button("重新连接");
    private final Label accountLabel = new Label();
    private final Label roleLabel = new Label();
    private final Label classLabel = new Label();
    private final HBox statusBox = new HBox(8);
    private final StackPane contentArea = new StackPane();
    private VBox welcomePane;

    public MainView(Actions actions, UserProfile profile,
                    TeacherApiClient teacherApi, StudentApiClient studentApi,
                    Executor teacherWorkers) {
        this.actions = actions;
        this.teacherApi = teacherApi;
        this.studentApi = studentApi;
        this.teacherWorkers = teacherWorkers;
        this.drafts = DraftStore.defaultLocation(profile == null ? null : profile.account());
        build();
        setProfile(profile);
        updateConnection(ConnectionManager.Status.CONNECTING, "正在连接服务端");
        if (isTeacher(profile) && teacherApi != null) {
            setCenter(buildTeacherBody());
            showWelcome();
        } else if (isStudent(profile) && studentApi != null) {
            setCenter(buildStudentBody());
            showStudentProblems();
        } else {
            setCenter(contentArea);
            showWelcome();
        }
    }

    private void build() {
        Label title = new Label(AppInfo.NAME);
        title.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");

        connectionLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + Theme.DANGER + ";");
        reconnectButton.setOnAction(event -> actions.onReconnect());
        statusBox.getChildren().setAll(connectionLabel, reconnectButton);
        statusBox.setAlignment(Pos.CENTER_LEFT);
        statusBox.setVisible(false);
        statusBox.setManaged(false);

        Button logoutButton = new Button("退出");
        logoutButton.setOnAction(event -> actions.onLogout());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(12, title, spacer, statusBox, logoutButton);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(12, 20, 12, 20));
        top.setMinHeight(Theme.TOP_BAR_HEIGHT);
        top.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-border-color: transparent transparent "
                + Theme.BORDER + " transparent;");

        Label welcome = new Label("欢迎使用 " + AppInfo.NAME);
        welcome.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");

        VBox info = new VBox(10,
                welcome,
                row("账号", accountLabel),
                row("角色", roleLabel),
                row("班级", classLabel));
        info.setPadding(new Insets(28));
        info.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 10;");
        info.setMaxWidth(560);

        VBox center = new VBox(info);
        center.setAlignment(Pos.TOP_CENTER);
        center.setPadding(new Insets(28));

        welcomePane = center;

        contentArea.setAlignment(Pos.TOP_CENTER);
        contentArea.setPadding(new Insets(20));

        setTop(top);
        setStyle("-fx-background-color: " + Theme.BACKGROUND + ";");
    }

    private Node buildStudentBody() {
        VBox sidebar = new VBox(6);
        sidebar.setPadding(new Insets(12));
        sidebar.setPrefWidth(Theme.SIDEBAR_WIDTH);
        sidebar.setMinWidth(Theme.SIDEBAR_WIDTH);
        sidebar.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-border-color: transparent "
                + Theme.BORDER + " transparent transparent;");

        Button practice = navButton("题目练习", this::showStudentProblems);
        Button history = navButton("我的提交", this::showStudentHistory);
        Button checklist = navButton("自查清单", this::showStudentChecklist);
        sidebar.getChildren().addAll(practice, history, checklist);

        contentArea.setPadding(new Insets(0));
        contentArea.setAlignment(Pos.TOP_LEFT);
        HBox body = new HBox(sidebar, contentArea);
        HBox.setHgrow(contentArea, Priority.ALWAYS);
        return body;
    }

    private Node buildTeacherBody() {
        VBox sidebar = new VBox(8);
        sidebar.setPadding(new Insets(12));
        sidebar.setPrefWidth(150);
        sidebar.setMinWidth(150);
        sidebar.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 8;");

        Button problemsButton = navButton("题目管理", this::showProblems);
        Button submissionsButton = navButton("提交记录", this::showSubmissions);
        Button talkQueueButton = navButton("讲题队列", this::showTalkQueue);
        Button analysisButton = navButton("教学分析", this::showTeachingAnalysis);
        sidebar.getChildren().addAll(problemsButton, submissionsButton, talkQueueButton,
                analysisButton);

        HBox body = new HBox(16, sidebar, contentArea);
        HBox.setHgrow(contentArea, Priority.ALWAYS);
        contentArea.setMinWidth(0);
        body.setPadding(new Insets(16));
        return body;
    }

    private Button navButton(String text, Runnable action) {
        Button button = new Button(text);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.setOnAction(event -> action.run());
        return button;
    }

    private void showWelcome() {
        contentArea.getChildren().setAll(welcomePane);
    }

    private void showStudentProblems() {
        if (studentApi == null || !confirmLeaveWorkspace()) {
            return;
        }
        disposeWorkspace();
        contentArea.getChildren().setAll(
                new StudentProblemListView(studentApi, teacherWorkers, this::showWorkspace));
    }

    private void showStudentHistory() {
        if (studentApi == null || !confirmLeaveWorkspace()) {
            return;
        }
        disposeWorkspace();
        contentArea.getChildren().setAll(new SubmissionHistoryView(studentApi, teacherWorkers));
    }

    private void showStudentChecklist() {
        if (studentApi == null || !confirmLeaveWorkspace()) {
            return;
        }
        disposeWorkspace();
        contentArea.getChildren().setAll(new StudentChecklistView(studentApi, teacherWorkers));
    }

    private void showWorkspace(long problemId) {
        if (studentApi == null) {
            return;
        }
        contentArea.getChildren().setAll(new ProblemWorkspaceView(studentApi, teacherWorkers,
                problemId, drafts, this::showStudentProblems));
    }

    private boolean confirmLeaveWorkspace() {
        if (!contentArea.getChildren().isEmpty()
                && contentArea.getChildren().get(0) instanceof ProblemWorkspaceView workspace) {
            return workspace.confirmDiscard();
        }
        return true;
    }

    private void disposeWorkspace() {
        if (!contentArea.getChildren().isEmpty()
                && contentArea.getChildren().get(0) instanceof ProblemWorkspaceView workspace) {
            workspace.dispose();
        }
    }

    /** 窗口关闭前调用；返回 false 表示取消关闭。 */
    public boolean confirmExit() {
        return confirmLeaveWorkspace();
    }

    /** 处理 SSE 事件；判题状态转发给当前作答页。 */
    public void handleServerEvent(ServerEvent event) {
        if (event == null || contentArea.getChildren().isEmpty()) {
            return;
        }
        Node current = contentArea.getChildren().get(0);
        if (!(current instanceof ProblemWorkspaceView workspace)) {
            return;
        }
        if (ServerEvent.SUBMISSION_STATUS.equals(event.type())) {
            Map<String, Object> data = event.data();
            if (data == null) {
                return;
            }
            Object id = data.get("submissionId");
            Object status = data.get("status");
            if (id instanceof Number number && status != null) {
                workspace.handleSubmissionEvent(number.longValue(), String.valueOf(status));
            }
        } else if ("RESYNC_REQUIRED".equals(event.type())) {
            workspace.refreshStatus();
        }
    }

    /** 连接恢复后重查当前提交状态（FR-S-06.6）。 */
    public void onReconnected() {
        if (!contentArea.getChildren().isEmpty()
                && contentArea.getChildren().get(0) instanceof ProblemWorkspaceView workspace) {
            workspace.refreshStatus();
        }
    }

    private void showProblems() {
        if (teacherApi == null) {
            return;
        }
        contentArea.getChildren().setAll(
                new TeacherProblemView(teacherApi, teacherWorkers, this::showWelcome));
    }

    private void showSubmissions() {
        if (teacherApi == null) {
            return;
        }
        contentArea.getChildren().setAll(
                new TeacherSubmissionView(teacherApi, teacherWorkers, this::showWelcome));
    }

    private void showTalkQueue() {
        if (teacherApi == null) {
            return;
        }
        contentArea.getChildren().setAll(
                new TalkQueueView(teacherApi, teacherWorkers, this::showWelcome));
    }

    private void showTeachingAnalysis() {
        if (teacherApi == null) {
            return;
        }
        contentArea.getChildren().setAll(
                new TeachingAnalysisView(teacherApi, teacherWorkers, this::showWelcome));
    }

    private static HBox row(String name, Label value) {
        Label key = new Label(name + "：");
        key.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        key.setMinWidth(80);
        value.setStyle("-fx-text-fill: " + Theme.TEXT_PRIMARY + ";");
        HBox row = new HBox(8, key, value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    public void setProfile(UserProfile profile) {
        accountLabel.setText(profile.account());
        roleLabel.setText(roleText(profile.role()));
        classLabel.setText(profile.className() == null || profile.className().isBlank()
                ? "—" : profile.className());
    }

    public void updateConnection(ConnectionManager.Status status, String detail) {
        boolean disconnected = status == ConnectionManager.Status.DISCONNECTED;
        if (disconnected) {
            connectionLabel.setText("服务连接异常，请检查网络后重试");
            connectionLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + Theme.DANGER + ";");
            reconnectButton.setVisible(true);
            reconnectButton.setManaged(true);
        } else {
            reconnectButton.setVisible(false);
            reconnectButton.setManaged(false);
            if (status == ConnectionManager.Status.CONNECTED) {
                onReconnected();
            }
        }
        statusBox.setVisible(disconnected);
        statusBox.setManaged(disconnected);
    }

    private static boolean isTeacher(UserProfile profile) {
        return profile != null && "TEACHER".equals(profile.role());
    }

    private static boolean isStudent(UserProfile profile) {
        return profile != null && "STUDENT".equals(profile.role());
    }

    private static String roleText(String role) {
        return switch (role) {
            case "STUDENT" -> "学生";
            case "TEACHER" -> "教师";
            case "ADMIN" -> "管理员";
            default -> role;
        };
    }
}
