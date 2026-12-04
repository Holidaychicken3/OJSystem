package com.ojsystem.client.teacher;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.AnalysisText;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.api.TalkQueueItem;
import com.ojsystem.common.api.TalkQueueResponse;
import com.ojsystem.common.api.TeacherSummaryItemView;
import com.ojsystem.common.api.TeacherSummaryView;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Function;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** 讲题队列：失败统计 + 选中题目后按需生成 AI 错误类型总结（FR-L-06）。 */
public final class TalkQueueView extends BorderPane {

    private static final double DEFAULT_THRESHOLD = 0.30;
    private static final long POLL_TIMEOUT_MS = 300_000;

    private final TeacherApiClient api;
    private final Executor background;
    private final Runnable onBack;

    private final TableView<TalkQueueItem> table = new TableView<>();
    private final Label summaryLabel = new Label();
    private final Label messageLabel = new Label();
    private final Button aiButton = new Button("生成讲题分析");
    private final Label aiStatus = new Label();
    private final VBox aiList = new VBox(6);
    private final VBox aiPanel;

    private long currentProblemId;
    private Timeline pollTimeline;
    private long pollStartedAt;

    public TalkQueueView(TeacherApiClient api, Executor background, Runnable onBack) {
        this.api = api;
        this.background = background;
        this.onBack = onBack;
        this.aiPanel = buildAiPanel();
        build();
        load();
    }

    private VBox buildAiPanel() {
        aiButton.setStyle("-fx-background-color: " + Theme.PRIMARY + "; -fx-text-fill: white;"
                + " -fx-background-radius: 6;");
        aiButton.setOnAction(event -> requestSummary());
        aiStatus.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        HBox row = new HBox(10, aiButton, aiStatus);
        row.setAlignment(Pos.CENTER_LEFT);
        ScrollPane aiScroll = new ScrollPane(aiList);
        aiScroll.setFitToWidth(true);
        aiScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        aiScroll.setMinHeight(0);
        aiScroll.setPrefHeight(280);
        aiScroll.setMaxHeight(280);
        aiScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox panel = new VBox(8, row, aiScroll);
        panel.setPadding(new Insets(10));
        panel.setStyle("-fx-background-color: " + Theme.BACKGROUND + "; -fx-background-radius: 8;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 8;");
        aiButton.setDisable(true);
        aiStatus.setText("选择题目后可生成讲题分析");
        return panel;
    }

    private void build() {
        Label title = new Label("讲题队列");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        summaryLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        messageLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button refreshButton = new Button("刷新");
        refreshButton.setOnAction(event -> load());
        Button backButton = new Button("返回主界面");
        backButton.setOnAction(event -> onBack.run());
        HBox header = new HBox(12, title, summaryLabel, spacer, refreshButton, backButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 12, 0));

        table.getColumns().setAll(List.of(
                column("题目", 320, TalkQueueItem::title),
                column("提交学生数", 130, item -> String.valueOf(item.submittedStudents())),
                column("失败学生数", 130, item -> String.valueOf(item.failedStudents())),
                column("失败率", 120, item -> percent(item.failureRate())),
                column("建议讲解", 120, item -> suggested(item) ? "建议讲解" : "—")));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("暂无需要讲评的题目"));
        table.setRowFactory(view -> {
            TableRow<TalkQueueItem> row = new TableRow<>();
            row.itemProperty().addListener((observable, oldValue, item) ->
                    row.setStyle(item != null && suggested(item)
                            ? "-fx-background-color: " + Theme.PRIMARY_SOFT + ";" : ""));
            return row;
        });
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, item) -> onSelected(item));
        table.setMinHeight(80);
        VBox.setVgrow(table, Priority.ALWAYS);

        VBox content = new VBox(8, header, messageLabel, aiPanel, table);
        content.setPadding(new Insets(16));
        VBox.setVgrow(table, Priority.ALWAYS);
        setCenter(content);
    }

    private static TableColumn<TalkQueueItem, String> column(
            String title, double width, Function<TalkQueueItem, String> getter) {
        TableColumn<TalkQueueItem, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private void load() {
        messageLabel.setText("正在加载讲题队列…");
        background.execute(() -> {
            try {
                TalkQueueResponse response = api.talkQueue();
                Platform.runLater(() -> {
                    List<TalkQueueItem> items = response.items() == null
                            ? List.of() : response.items();
                    table.setItems(FXCollections.observableArrayList(items));
                    double threshold = response.threshold() > 0
                            ? response.threshold() : DEFAULT_THRESHOLD;
                    long suggestedCount = items.stream().filter(TalkQueueView::suggested).count();
                    summaryLabel.setText("阈值 " + percent(threshold) + " · 共 " + items.size()
                            + " 道题 · 建议讲解 " + suggestedCount + " 道");
                    messageLabel.setText("");
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    messageLabel.setText("加载失败");
                    if (e.httpStatus() == 403) {
                        error("无权查看讲题队列");
                    } else {
                        error(TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void onSelected(TalkQueueItem item) {
        stopPolling();
        aiList.getChildren().clear();
        if (item == null) {
            currentProblemId = 0;
            aiList.getChildren().clear();
            aiButton.setDisable(true);
            aiButton.setText("生成讲题分析");
            aiStatus.setText("选择题目后可生成讲题分析");
            return;
        }
        currentProblemId = item.problemId();
        aiButton.setDisable(false);
        aiButton.setText("生成讲题分析");
        aiStatus.setText("正在读取已有分析…");
        loadExisting(item.problemId());
    }

    private void loadExisting(long problemId) {
        background.execute(() -> {
            try {
                TeacherSummaryView view = api.teachingSummary(problemId);
                Platform.runLater(() -> {
                    if (problemId != currentProblemId) {
                        return;
                    }
                    if ("EMPTY".equals(view.batchStatus())) {
                        aiStatus.setText("尚未生成，点击“生成讲题分析”开始");
                        aiList.getChildren().clear();
                    } else {
                        render(view);
                    }
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (problemId == currentProblemId) {
                        aiStatus.setText("读取已有分析失败：" + TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void requestSummary() {
        if (currentProblemId <= 0) {
            return;
        }
        long problemId = currentProblemId;
        aiButton.setDisable(true);
        aiButton.setText("分析中…");
        aiStatus.setText("正在提交分析任务…");
        aiList.getChildren().clear();
        background.execute(() -> {
            try {
                TeacherSummaryView view = api.requestTeachingSummary(problemId);
                Platform.runLater(() -> {
                    if (problemId == currentProblemId) {
                        handle(view, problemId);
                    }
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (problemId == currentProblemId) {
                        fail(TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void handle(TeacherSummaryView view, long problemId) {
        if (view == null || problemId != currentProblemId) {
            return;
        }
        if ("RUNNING".equals(view.batchStatus())) {
            aiStatus.setText("AI 正在分析…");
            ensurePolling(problemId);
            return;
        }
        stopPolling();
        render(view);
    }

    private void ensurePolling(long problemId) {
        if (pollTimeline != null) {
            return;
        }
        pollStartedAt = System.currentTimeMillis();
        pollTimeline = new Timeline(new KeyFrame(Duration.seconds(2), event -> pollOnce(problemId)));
        pollTimeline.setCycleCount(Timeline.INDEFINITE);
        pollTimeline.play();
    }

    private void pollOnce(long problemId) {
        if (System.currentTimeMillis() - pollStartedAt > POLL_TIMEOUT_MS) {
            fail("分析超时，可稍后重试");
            return;
        }
        background.execute(() -> {
            try {
                TeacherSummaryView view = api.teachingSummary(problemId);
                Platform.runLater(() -> {
                    if (problemId == currentProblemId) {
                        handle(view, problemId);
                    }
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (problemId == currentProblemId) {
                        fail(TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void render(TeacherSummaryView view) {
        aiButton.setDisable(false);
        aiButton.setText("FAILED".equals(view.batchStatus()) || "PARTIAL".equals(view.batchStatus())
                ? "重试失败项" : "重新分析");
        StringBuilder status = new StringBuilder(AnalysisText.batchStatus(view.batchStatus()));
        if (view.truncated()) {
            status.append(" · 仅展示前 50 条提交");
        }
        aiStatus.setText(status.toString());
        aiList.getChildren().clear();
        if (view.items() == null || view.items().isEmpty()) {
            aiList.getChildren().add(new Label("该题暂无需要分析的提交"));
            return;
        }
        for (TeacherSummaryItemView item : view.items()) {
            aiList.getChildren().add(itemRow(item));
        }
    }

    private VBox itemRow(TeacherSummaryItemView item) {
        String head = "提交 #" + item.submissionId() + " · " + AnalysisText.type(item.label())
                + " · " + AnalysisText.status(item.status());
        Label title = new Label(head);
        title.setStyle("-fx-font-weight: bold;");
        Label summary = new Label(item.summary() == null || item.summary().isBlank()
                ? "暂无说明" : item.summary());
        summary.setWrapText(true);
        VBox row = new VBox(2, title, summary);
        if (item.evidenceLines() != null && !item.evidenceLines().isEmpty()) {
            String lines = item.evidenceLines().size() == 1
                    ? "第 " + item.evidenceLines().get(0) + " 行"
                    : "第 " + item.evidenceLines().get(0) + "–"
                    + item.evidenceLines().get(item.evidenceLines().size() - 1) + " 行";
            Label evidence = new Label("证据：" + lines);
            evidence.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
            row.getChildren().add(evidence);
        }
        if ("FAILED".equals(item.status()) || "TIMEOUT".equals(item.status())) {
            Label retry = new Label("失败，可重试");
            retry.setStyle("-fx-text-fill: " + Theme.DANGER + "; -fx-font-size: 12px;");
            row.getChildren().add(retry);
        }
        row.setPadding(new Insets(6, 8, 6, 8));
        row.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 6;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 6;");
        return row;
    }

    private void fail(String message) {
        stopPolling();
        aiStatus.setText(message);
        aiButton.setDisable(false);
        aiButton.setText("重试");
    }

    private void stopPolling() {
        if (pollTimeline != null) {
            pollTimeline.stop();
            pollTimeline = null;
        }
    }

    private static boolean suggested(TalkQueueItem item) {
        return item.suggested() || item.failureRate() >= DEFAULT_THRESHOLD;
    }

    private static String percent(double rate) {
        return String.format(Locale.ROOT, "%.1f%%", rate * 100.0);
    }

    private void error(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText("操作失败");
        alert.setContentText(message);
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }
}
