package com.ojsystem.client.student;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.StatusBadge;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.ui.Toast;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.common.api.StudentSubmissionPage;
import com.ojsystem.common.api.StudentSubmissionView;
import com.ojsystem.common.api.SubmissionResultResponse;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** P-06 我的提交：本人历史、按题目筛选、固定 20 条分页。 */
public final class SubmissionHistoryView extends VBox {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final StudentApiClient api;
    private final Executor executor;
    private final TableView<StudentSubmissionView> table = new TableView<>();
    private final ComboBox<ProblemChoice> problemBox = new ComboBox<>();
    private final Label pageInfo = new Label();
    private final Button prev = new Button("上一页");
    private final Button next = new Button("下一页");

    private int page = 1;
    private int totalPages = 1;

    public SubmissionHistoryView(StudentApiClient api, Executor executor) {
        super(12);
        this.api = api;
        this.executor = executor;
        setPadding(new Insets(20));
        build();
        loadProblems();
        load();
    }

    private void build() {
        Label title = new Label("我的提交");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");

        problemBox.getItems().add(new ProblemChoice(0, "全部题目"));
        problemBox.getSelectionModel().selectFirst();
        problemBox.setPrefWidth(220);
        problemBox.setOnAction(event -> {
            page = 1;
            load();
        });
        Button refresh = new Button("刷新");
        refresh.setOnAction(event -> load());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(8, problemBox, spacer, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        buildColumns();
        table.setPlaceholder(new Label("暂无提交记录"));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        VBox.setVgrow(table, Priority.ALWAYS);

        prev.setOnAction(event -> {
            if (page > 1) {
                page--;
                load();
            }
        });
        next.setOnAction(event -> {
            if (page < totalPages) {
                page++;
                load();
            }
        });
        pageInfo.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        HBox pager = new HBox(8, pageInfo, prev, next);
        pager.setAlignment(Pos.CENTER_RIGHT);

        getChildren().addAll(title, toolbar, table, pager);
    }

    private void buildColumns() {
        TableColumn<StudentSubmissionView, Number> id = new TableColumn<>("提交编号");
        id.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().submissionId()));
        id.setPrefWidth(100);

        TableColumn<StudentSubmissionView, String> problem = new TableColumn<>("题目");
        problem.setCellValueFactory(cell ->
                new ReadOnlyObjectWrapper<>(cell.getValue().problemTitle()));

        TableColumn<StudentSubmissionView, String> status = new TableColumn<>("状态");
        status.setCellValueFactory(cell ->
                new ReadOnlyObjectWrapper<>(cell.getValue().status()));
        status.setPrefWidth(120);
        status.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty || value == null ? null : new StatusBadge(value));
                setText(null);
            }
        });

        TableColumn<StudentSubmissionView, String> created = new TableColumn<>("提交时间");
        created.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                TIME.format(Instant.ofEpochMilli(cell.getValue().createdAtMillis()))));
        created.setPrefWidth(150);

        TableColumn<StudentSubmissionView, String> elapsed = new TableColumn<>("耗时");
        elapsed.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                cell.getValue().elapsedMs() == null ? "—" : cell.getValue().elapsedMs() + " ms"));
        elapsed.setPrefWidth(90);

        TableColumn<StudentSubmissionView, String> heap = new TableColumn<>("堆峰值");
        heap.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                cell.getValue().heapPeakMb() == null ? "—" : cell.getValue().heapPeakMb() + " MB"));
        heap.setPrefWidth(90);

        table.getColumns().addAll(id, problem, status, created, elapsed, heap);
        table.setRowFactory(view -> {
            javafx.scene.control.TableRow<StudentSubmissionView> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openResult(row.getItem().submissionId());
                }
            });
            return row;
        });
    }

    private void loadProblems() {
        executor.execute(() -> {
            try {
                List<StudentProblemView> problems = api.listProblems(null, null, null);
                List<ProblemChoice> choices = new ArrayList<>();
                choices.add(new ProblemChoice(0, "全部题目"));
                for (StudentProblemView problem : problems) {
                    choices.add(new ProblemChoice(problem.id(), problem.title()));
                }
                Platform.runLater(() -> {
                    ProblemChoice selected = problemBox.getValue();
                    problemBox.getItems().setAll(choices);
                    problemBox.getSelectionModel().select(selected == null ? 0
                            : Math.max(0, indexOf(choices, selected.id())));
                });
            } catch (ClientException ignored) {
                // 题目下拉失败不影响历史列表
            }
        });
    }

    private static int indexOf(List<ProblemChoice> choices, long id) {
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i).id() == id) {
                return i;
            }
        }
        return 0;
    }

    private void load() {
        ProblemChoice choice = problemBox.getValue();
        Long problemId = choice == null || choice.id() == 0 ? null : choice.id();
        int requested = page;
        executor.execute(() -> {
            try {
                StudentSubmissionPage result = api.history(problemId, requested);
                Platform.runLater(() -> {
                    table.getItems().setAll(result.items());
                    totalPages = (int) Math.max(1, (result.total() + result.size() - 1)
                            / result.size());
                    pageInfo.setText("第 " + result.page() + " / " + totalPages
                            + " 页 · 共 " + result.total() + " 条");
                    prev.setDisable(result.page() <= 1);
                    next.setDisable(result.page() >= totalPages);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> Toast.show(this, StudentApiClient.describe(e),
                        Toast.Kind.ERROR));
            }
        });
    }

    private void openResult(long submissionId) {
        executor.execute(() -> {
            try {
                SubmissionResultResponse result = api.getResult(submissionId);
                Platform.runLater(() -> {
                    Dialog<ButtonType> dialog = new Dialog<>();
                    dialog.setTitle("提交 " + submissionId + " 结果");
                    SubmissionResultPanel panel =
                            SubmissionResultPanel.readOnly(result, api, executor);
                    ScrollPane scroll = new ScrollPane(panel);
                    scroll.setFitToWidth(true);
                    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
                    scroll.setPrefViewportHeight(520);
                    scroll.setStyle("-fx-background-color: transparent;"
                            + " -fx-background: transparent;");
                    dialog.getDialogPane().setContent(scroll);
                    dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
                    dialog.getDialogPane().setPrefWidth(680);
                    Theme.applyToDialog(dialog.getDialogPane());
                    dialog.setResizable(true);
                    dialog.showAndWait();
                });
            } catch (ClientException e) {
                Platform.runLater(() -> Toast.show(this, StudentApiClient.describe(e),
                        Toast.Kind.ERROR));
            }
        });
    }

    private record ProblemChoice(long id, String title) {
        @Override
        public String toString() {
            return title;
        }
    }
}
