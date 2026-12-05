package com.ojsystem.client;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.net.ConnectionManager;
import com.ojsystem.client.net.ServerClient;
import com.ojsystem.client.session.SessionPersistence;
import com.ojsystem.client.session.SessionPersistence.StoredSession;
import com.ojsystem.client.student.StudentApiClient;
import com.ojsystem.client.teacher.TeacherApiClient;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.view.LoginView;
import com.ojsystem.client.view.MainView;
import com.ojsystem.common.AppInfo;
import com.ojsystem.common.HealthStatus;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.SessionResponse;
import com.ojsystem.common.api.UserProfile;
import com.ojsystem.common.protocol.ServerEvent;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.stage.Stage;

/**
 * 客户端启动类：登录页、主界面占位与 SSE 连接状态。
 *
 * <p>服务地址优先级：系统属性 {@code ojsystem.server.url} > 环境变量
 * {@code OJS_SERVER_URL} > 配置文件 {@code config/ojsystem.properties} >
 * {@code http://localhost:8080}。</p>
 */
public final class ClientApp extends Application {

    private final ExecutorService background = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "oj-client-worker");
        thread.setDaemon(true);
        return thread;
    });

    private final ExecutorService teacherWorkers = Executors.newFixedThreadPool(4, runnable -> {
        Thread thread = new Thread(runnable, "oj-teacher-worker");
        thread.setDaemon(true);
        return thread;
    });

    private Stage stage;
    private ServerClient serverClient;
    private SessionPersistence persistence;
    private ConnectionManager connection;
    private LoginView loginView;
    private MainView mainView;
    private TeacherApiClient teacherApi;
    private StudentApiClient studentApi;
    private String token;

    private final LoginView.Actions loginActions = new LoginView.Actions() {
        @Override
        public void onLogin(String account, String password) {
            attemptLogin(account, password);
        }

        @Override
        public void onRegister(String role, String account, String className, String password) {
            attemptRegister(role, account, className, password);
        }

        @Override
        public void onReconnect() {
            bootstrap();
        }
    };

    private final MainView.Actions mainActions = new MainView.Actions() {
        @Override
        public void onLogout() {
            logout();
        }

        @Override
        public void onReconnect() {
            if (connection != null) {
                connection.reconnectNow();
            }
        }
    };

    @Override
    public void start(Stage primaryStage) {
        this.stage = primaryStage;
        this.serverClient = ServerClient.fromEnvironment();
        this.persistence = SessionPersistence.defaultLocation();

        Theme.apply(Theme.detectSystemDark());
        javafx.application.Application.setUserAgentStylesheet(
                Theme.isDark()
                        ? new atlantafx.base.theme.PrimerDark().getUserAgentStylesheet()
                        : new atlantafx.base.theme.PrimerLight().getUserAgentStylesheet());

        stage.setTitle(AppInfo.NAME);
        loadAppIcons(stage);
        Scene scene = new Scene(new StackPane(), 1440, 900);
        var css = getClass().getResource("/css/oj.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        stage.setScene(scene);
        showLogin("", false);
        stage.setMinWidth(1280);
        stage.setMinHeight(800);
        stage.setOnCloseRequest(event -> {
            if (mainView != null && !mainView.confirmExit()) {
                event.consume();
            }
        });
        stage.show();

        bootstrap();
    }

    @Override
    public void stop() {
        if (connection != null) {
            connection.stop();
        }
        background.shutdownNow();
        teacherWorkers.shutdownNow();
    }

    /** 探测服务端并尝试恢复上次会话。 */
    private void bootstrap() {
        if (loginView != null) {
            loginView.setBusy(true);
        }
        background.submit(() -> {
            HealthStatus health = null;
            try {
                health = serverClient.health();
            } catch (ClientException ignored) {
                // 服务不可用统一在下方提示
            }
            Optional<StoredSession> stored = persistence.load();

            if (health != null && stored.isPresent()) {
                try {
                    SessionResponse session = serverClient.session(stored.get().token());
                    Platform.runLater(() -> enterMain(stored.get().token(), session.user(),
                            session.expiresAt()));
                    return;
                } catch (ClientException e) {
                    if (e.kind() == ClientException.Kind.UNAUTHORIZED) {
                        persistence.clear();
                        Platform.runLater(() -> showLogin("登录已失效，请重新登录", true));
                        return;
                    }
                    if (e.kind() != ClientException.Kind.UNAVAILABLE) {
                        persistence.clear();
                    }
                }
            }

            if (health == null) {
                Platform.runLater(() -> showLogin(
                        "无法连接服务端，请检查服务地址或确认服务已启动", true));
            } else {
                Platform.runLater(() -> showLogin("", false));
            }
        });
    }

    private void attemptLogin(String account, String password) {
        if (loginView != null) {
            loginView.setBusy(true);
            loginView.showMessage("正在登录…", false);
        }
        background.submit(() -> {
            try {
                LoginResponse response = serverClient.login(account, password);
                Platform.runLater(() -> enterMain(response.token(), response.user(),
                        response.expiresAt()));
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (loginView != null) {
                        loginView.setBusy(false);
                        loginView.showMessage(e.userMessage(), true);
                    }
                });
            }
        });
    }

    private void attemptRegister(String role, String account, String className, String password) {
        if (loginView != null) {
            loginView.setBusy(true);
            loginView.showMessage("正在注册…", false);
        }
        background.submit(() -> {
            try {
                LoginResponse response = serverClient.register(role, account, className, password);
                Platform.runLater(() -> enterMain(response.token(), response.user(),
                        response.expiresAt()));
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (loginView != null) {
                        loginView.setBusy(false);
                        String message = e.getMessage() == null || e.getMessage().isBlank()
                                ? e.userMessage() : e.getMessage();
                        loginView.showMessage(message, true);
                    }
                });
            }
        });
    }

    private void enterMain(String sessionToken, UserProfile profile, long expiresAt) {
        this.token = sessionToken;
        persistence.save(new StoredSession(sessionToken, expiresAt, profile.account()));

        if (connection != null) {
            connection.stop();
        }
        teacherApi = "TEACHER".equals(profile.role())
                ? new TeacherApiClient(serverClient.baseUrl(), sessionToken) : null;
        studentApi = "STUDENT".equals(profile.role())
                ? new StudentApiClient(serverClient.baseUrl(), sessionToken) : null;
        mainView = new MainView(mainActions, profile, teacherApi, studentApi, teacherWorkers);
        connection = new ConnectionManager(serverClient.baseUrl(), new ConnectionManager.Listener() {
            @Override
            public void onStatus(ConnectionManager.Status status, String detail) {
                Platform.runLater(() -> {
                    if (mainView != null) {
                        mainView.updateConnection(status, detail);
                    }
                });
            }

            @Override
            public void onEvent(ServerEvent event) {
                Platform.runLater(() -> {
                    if (mainView != null) {
                        mainView.handleServerEvent(event);
                    }
                });
            }

            @Override
            public void onSessionExpired() {
                Platform.runLater(ClientApp.this::handleSessionExpired);
            }
        });
        stage.getScene().setRoot(mainView);
        Theme.applyTo(mainView);
        connection.start(sessionToken, 0);
    }

    private void logout() {
        String currentToken = token;
        token = null;
        teacherApi = null;
        studentApi = null;
        mainView = null;
        if (connection != null) {
            connection.stop();
            connection = null;
        }
        persistence.clear();
        showLogin("", false);
        if (currentToken != null) {
            background.submit(() -> {
                try {
                    serverClient.logout(currentToken);
                } catch (ClientException ignored) {
                    // 本地已退出，服务端注销失败不影响界面
                }
            });
        }
    }

    private void handleSessionExpired() {
        token = null;
        teacherApi = null;
        studentApi = null;
        mainView = null;
        if (connection != null) {
            connection.stop();
            connection = null;
        }
        persistence.clear();
        showLogin("登录已失效，请重新登录", true);
    }

    private void showLogin(String message, boolean error) {
        if (loginView == null) {
            loginView = new LoginView(loginActions);
        }
        loginView.setBusy(false);
        loginView.showMessage(message, error);
        if (stage.getScene().getRoot() != loginView) {
            stage.getScene().setRoot(loginView);
        }
        Theme.applyTo(loginView);
        Platform.runLater(loginView::focusAccount);
    }

    /** 加载多尺寸应用图标，资源缺失时回退到运行时绘制。 */
    private void loadAppIcons(Stage stage) {
        for (int size : new int[]{16, 24, 32, 48, 64, 128, 256, 512}) {
            var url = getClass().getResource("/icon/app-icon-" + size + ".png");
            if (url != null) {
                stage.getIcons().add(new Image(url.toExternalForm(), size, size, true, true));
            }
        }
        if (stage.getIcons().isEmpty()) {
            stage.getIcons().add(buildAppIcon());
        }
    }

    /** 兜底图标：资源缺失时在运行时绘制。 */
    private static WritableImage buildAppIcon() {
        Canvas canvas = new Canvas(64, 64);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(Color.web("#4F46E5"));
        gc.fillRoundRect(2, 2, 60, 60, 16, 16);
        gc.setFill(Color.WHITE);
        gc.setFont(Font.font("Microsoft YaHei", FontWeight.BOLD, 30));
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText("智", 32, 42);
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setFill(Color.TRANSPARENT);
        return canvas.snapshot(parameters, new WritableImage(64, 64));
    }

    public static void main(String[] args) {
        launch(args);
    }
}
