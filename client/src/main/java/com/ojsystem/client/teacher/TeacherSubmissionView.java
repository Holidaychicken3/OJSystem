package com.ojsystem.client.teacher;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.StatusText;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.TeacherSubmissionDetail;
import com.ojsystem.common.api.TeacherSubmissionDetail.HiddenCaseView;
import com.ojsystem.common.api.TeacherSubmissionPage;
import com.ojsystem.common.model.JudgeStatus;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** 教师提交记录：按题目/学号/状态筛选，分页查看并展开隐藏用例详情。 */
public final class TeacherSubmissionView extends BorderPane {

    private static final int PAGE_SIZE = 20;
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final TeacherApiClient api;
    private final Executor background;
    private final Runnable onBack;

    private final ComboBox<ProblemOption> problemBox = new ComboBox<>();
    private final TextField accountField = new TextField();
    private final ComboBox<String> statusBox = new ComboBox<>();
    private final TableView<com.ojsystem.common.api.TeacherSubmissionView> table = new TableView<>();
    private final Label pageLabel = new Label();
    private final Label messageLabel = new Label();
    private final Button prevButton = new Button("上一页");
    private final Button nextButton = new Button("下一页");

    private int page = 1;
    private long total;

    public TeacherSubmissionView(TeacherApiClient api, Executor background, Runnable onBack) {
        this.api = api;
        this.background = background;
        this.onBack = onBack;
        build();
        loadProblems();
        loadPage();
    }

    private void build() {
        Label title = new Label("提交记录");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button backButton = new Button("返回主界面");
        backButton.setOnAction(event -> onBack.run());
        HBox header = new HBox(12, title, spacer, backButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 12, 0));

        problemBox.setPrefWidth(260);
        accountField.setPromptText("学号（精确匹配）");
        accountField.setPrefWidth(160);
        statusBox.getItems().setAll("全部");
        LinkedHashSet<String> statusTexts = new LinkedHashSet<>();
        for (JudgeStatus status : JudgeStatus.values()) {
            statusTexts.add(StatusText.text(status.name()));
        }
        statusBox.getItems().addAll(statusTexts);
        statusBox.getSelectionModel().selectFirst();

        Button queryButton = new Button("查询");
        queryButton.setOnAction(event -> {
            page = 1;
            loadPage();
        });
        accountField.setOnAction(event -> {
            page = 1;
            loadPage();
        });
        Button detailButton = new Button("查看详情");
        detailButton.setOnAction(event -> showDetail());

        FlowPane filters = new FlowPane(8, 8,
                new Label("题目"), problemBox,
                new Label("学号"), accountField,
                new Label("状态"), statusBox,
                queryButton, detailButton);
        filters.setAlignment(Pos.CENTER_LEFT);

        table.getColumns().setAll(List.of(
                column("提交编号", 90, s -> String.valueOf(s.submissionId())),
                column("学号", 110, com.ojsystem.common.api.TeacherSubmissionView::studentAccount),
                column("姓名", 110, s -> orDash(s.studentName())),
                column("题目", 220, s -> orDash(s.problemTitle())),
                column("状态", 150, s -> StatusText.text(s.status())),
                column("提交时间", 160, s -> formatTime(s.createdAtMillis())),
                column("耗时(ms)", 100, s -> orDash(s.elapsedMs())),
                column("内存(MB)", 110, s -> memoryText(s.heapPeakMb(), s.rssPeakMb())),
                column("通过/总数", 110, s -> s.passedCases() == null || s.totalCases() == null
                        ? "—" : s.passedCases() + "/" + s.totalCases())));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("暂无提交记录"));
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<com.ojsystem.common.api.TeacherSubmissionView> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    showDetail();
                }
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        prevButton.setOnAction(event -> {
            if (page > 1) {
                page--;
                loadPage();
            }
        });
        nextButton.setOnAction(event -> {
            if ((long) page * PAGE_SIZE < total) {
                page++;
                loadPage();
            }
        });
        pageLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        messageLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox pagination = new HBox(8, messageLabel, footerSpacer, prevButton, nextButton,
                pageLabel);
        pagination.setAlignment(Pos.CENTER_LEFT);
        pagination.setPadding(new Insets(10, 0, 0, 0));

        VBox content = new VBox(8, header, filters, table, pagination);
        content.setPadding(new Insets(16));
        VBox.setVgrow(table, Priority.ALWAYS);
        setCenter(content);
    }

    private static TableColumn<com.ojsystem.common.api.TeacherSubmissionView, String> column(
            String title, double width,
            Function<com.ojsystem.common.api.TeacherSubmissionView, String> getter) {
        TableColumn<com.ojsystem.common.api.TeacherSubmissionView, String> column =
                new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private void loadProblems() {
        background.execute(() -> {
            try {
                List<ProblemView> problems = api.listProblems();
                Platform.runLater(() -> {
                    ProblemOption previous = problemBox.getValue();
                    List<ProblemOption> options = new ArrayList<>();
                    options.add(new ProblemOption(null, "全部题目"));
                    for (ProblemView problem : problems) {
                        options.add(new ProblemOption(problem.id(), problem.title()));
                    }
                    problemBox.getItems().setAll(options);
                    ProblemOption restore = options.get(0);
                    if (previous != null && previous.id() != null) {
                        for (ProblemOption option : options) {
                            if (Objects.equals(option.id(), previous.id())) {
                                restore = option;
                                break;
                            }
                        }
                    }
                    problemBox.setValue(restore);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> messageLabel.setText(
                        "题目列表加载失败：" + TeacherApiClient.describe(e)));
            }
        });
    }

    private void loadPage() {
        ProblemOption problem = problemBox.getValue();
        Long problemId = problem == null ? null : problem.id();
        String account = accountField.getText();
        String statusFilter = statusCode(statusBox.getValue());
        messageLabel.setText("正在加载…");
        int requestedPage = page;
        background.execute(() -> {
            try {
                TeacherSubmissionPage result = api.listSubmissions(problemId, account,
                        statusFilter, requestedPage);
                Platform.runLater(() -> {
                    List<com.ojsystem.common.api.TeacherSubmissionView> items =
                            result.items() == null ? List.of() : result.items();
                    table.setItems(FXCollections.observableArrayList(items));
                    total = result.total();
                    page = result.page();
                    prevButton.setDisable(page <= 1);
                    nextButton.setDisable((long) page * PAGE_SIZE >= total);
                    int pages = Math.max(1, (int) Math.ceil(total / (double) PAGE_SIZE));
                    pageLabel.setText("第 " + page + " / " + pages + " 页 · 共 " + total + " 条"
                            + "（每页 " + PAGE_SIZE + " 条）");
                    messageLabel.setText("");
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    messageLabel.setText("加载失败");
                    if (e.httpStatus() == 403) {
                        error("无权查看该题目提交");
                    } else {
                        error(TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void showDetail() {
        com.ojsystem.common.api.TeacherSubmissionView selected =
                table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            info("请先选择一条提交记录");
            return;
        }
        messageLabel.setText("正在加载提交详情…");
        long submissionId = selected.submissionId();
        background.execute(() -> {
            try {
                TeacherSubmissionDetail detail = api.getSubmission(submissionId);
                Platform.runLater(() -> {
                    messageLabel.setText("");
                    showDetailDialog(detail);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    messageLabel.setText("");
                    if (e.httpStatus() == 403) {
                        error("无权查看该题目提交");
                    } else {
                        error(TeacherApiClient.describe(e));
                    }
                });
            }
        });
    }

    private void showDetailDialog(TeacherSubmissionDetail detail) {
        com.ojsystem.common.api.TeacherSubmissionView summary = detail.submission();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("提交详情 #" + (summary == null ? "" : summary.submissionId()));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);
        if (getScene() != null && getScene().getWindow() != null) {
            dialog.initOwner(getScene().getWindow());
        }

        Label summaryLabel = new Label(summary == null ? "—"
                : "#" + summary.submissionId() + " · " + orDash(summary.studentAccount())
                + " " + orDash(summary.studentName())
                + " · " + orDash(summary.problemTitle())
                + " · " + StatusText.text(summary.status())
                + " · " + formatTime(summary.createdAtMillis())
                + " · " + orDash(summary.elapsedMs()) + " ms"
                + " · " + memoryText(summary.heapPeakMb(), summary.rssPeakMb()));
        summaryLabel.setWrapText(true);
        summaryLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: " + Theme.TEXT_PRIMARY + ";");

        TextArea codeArea = new TextArea(detail.code() == null ? "" : detail.code());
        codeArea.setEditable(false);
        codeArea.setWrapText(false);
        codeArea.setPrefRowCount(14);
        codeArea.setStyle("-fx-font-family: 'Consolas', 'Courier New', monospace;"
                + " -fx-control-inner-background: " + Theme.CODE_BG + ";"
                + " -fx-text-fill: " + Theme.CODE_TEXT + ";");
        VBox codeBox = new VBox(6, new Label("源代码"), codeArea);
        VBox.setVgrow(codeArea, Priority.ALWAYS);

        TableView<HiddenCaseView> casesTable = new TableView<>();
        casesTable.getColumns().setAll(List.of(
                caseColumn("用例", 60, c -> String.valueOf(c.caseNo())),
                caseColumn("状态", 140, c -> StatusText.text(c.status())),
                caseColumn("耗时(ms)", 90, c -> String.valueOf(c.elapsedMs())),
                caseColumn("堆(MB)", 80, c -> orDash(c.heapPeakMb())),
                caseColumn("RSS(MB)", 85, c -> orDash(c.rssPeakMb())),
                caseColumn("原因码", 160, c -> orDash(c.reasonCode())),
                textColumn("输入", 200, c -> orDash(c.inputText())),
                textColumn("期望输出", 200, c -> orDash(c.expectedOutput()))));
        casesTable.setColumnResizePolicy(
                TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        casesTable.setPlaceholder(new Label("暂无判题用例（可能尚未判题）"));
        if (detail.cases() != null) {
            casesTable.setItems(FXCollections.observableArrayList(detail.cases()));
        }
        VBox casesBox = new VBox(6, new Label("逐用例结果（含隐藏用例）"), casesTable);
        VBox.setVgrow(casesTable, Priority.ALWAYS);

        VBox body = new VBox(10, summaryLabel, codeBox, casesBox);
        body.setPadding(new Insets(4));
        VBox.setVgrow(codeBox, Priority.ALWAYS);
        VBox.setVgrow(casesBox, Priority.ALWAYS);

        BorderPane root = new BorderPane(body);
        root.setStyle("-fx-background-color: " + Theme.BACKGROUND + ";");
        Theme.applyTo(root);
        root.setPrefSize(1000, 660);
        dialog.getDialogPane().setContent(root);
        dialog.getDialogPane().setPrefSize(1040, 720);
        Theme.applyToDialog(dialog.getDialogPane());
        dialog.setOnShown(event -> {
            Theme.applyTo(root);
            var dialogScene = dialog.getDialogPane().getScene();
            var css = getClass().getResource("/css/oj.css");
            if (dialogScene != null && css != null
                    && !dialogScene.getStylesheets().contains(css.toExternalForm())) {
                dialogScene.getStylesheets().add(css.toExternalForm());
            }
        });
        dialog.showAndWait();
    }

    private static TableColumn<HiddenCaseView, String> caseColumn(
            String title, double width, Function<HiddenCaseView, String> getter) {
        TableColumn<HiddenCaseView, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private static TableColumn<HiddenCaseView, String> textColumn(
            String title, double width, Function<HiddenCaseView, String> getter) {
        TableColumn<HiddenCaseView, String> column = caseColumn(title, width, getter);
        column.setCellFactory(cell -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setTooltip(null);
                } else {
                    setText(item.length() > 80 ? item.substring(0, 80) + "…" : item);
                    setTooltip(new Tooltip(item));
                }
            }
        });
        return column;
    }

    private static String formatTime(long millis) {
        return TIME_FORMAT.format(Instant.ofEpochMilli(millis));
    }

    private static String statusCode(String display) {
        if (display == null || "全部".equals(display)) {
            return null;
        }
        for (JudgeStatus status : JudgeStatus.values()) {
            if (StatusText.text(status.name()).equals(display)) {
                return status.name();
            }
        }
        return null;
    }

    private static String memoryText(Integer heapMb, Integer rssMb) {
        if (heapMb == null && rssMb == null) {
            return "—";
        }
        return "堆 " + orDash(heapMb) + " / RSS " + orDash(rssMb);
    }

    private static String orDash(Object value) {
        return value == null ? "—" : String.valueOf(value);
    }

    private void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }

    private void error(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText("操作失败");
        alert.setContentText(message);
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }

    private record ProblemOption(Long id, String title) {
        @Override
        public String toString() {
            return title;
        }
    }
}
