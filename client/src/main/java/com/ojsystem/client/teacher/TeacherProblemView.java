package com.ojsystem.client.teacher;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.StatusText;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.api.ProblemView;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 教师题目列表：展示本人题目，支持新建、刷新、打开五步向导。
 * 所有网络调用在后台线程执行，结果切回 UI 线程更新。
 */
public final class TeacherProblemView extends BorderPane {
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final TeacherApiClient api;
    private final Executor background;
    private final Runnable onBack;

    private final BorderPane listRoot = new BorderPane();
    private final TableView<ProblemView> table = new TableView<>();
    private final Label statusLabel = new Label();
    private final Button openButton = new Button("打开");
    private int requestSeq;

    public TeacherProblemView(TeacherApiClient api, Executor background, Runnable onBack) {
        this.api = api;
        this.background = background;
        this.onBack = onBack;
        buildList();
        setCenter(listRoot);
        refresh();
    }

    private void buildList() {
        Label title = new Label("题目管理");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        statusLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");

        Button createButton = new Button("新建题目");
        createButton.setOnAction(event -> openWizard(null));
        Button refreshButton = new Button("刷新");
        refreshButton.setOnAction(event -> refresh());
        openButton.setOnAction(event -> {
            ProblemView selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                info("请先选择一道题目");
            } else {
                openWizard(selected);
            }
        });
        Button backButton = new Button("返回主界面");
        backButton.setOnAction(event -> onBack.run());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(8, title, spacer, createButton, openButton, refreshButton,
                backButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(0, 0, 12, 0));

        TableColumn<ProblemView, String> titleColumn =
                column("标题", 260, ProblemView::title);
        titleColumn.setCellFactory(view -> new TableCell<>() {
            {
                setOnMouseEntered(event -> setStyle("-fx-text-fill: " + Theme.PRIMARY
                        + "; -fx-underline: true; -fx-cursor: hand;"));
                setOnMouseExited(event -> setStyle(""));
                setOnMouseClicked(event -> {
                    ProblemView item = getTableRow() == null ? null : getTableRow().getItem();
                    if (item != null) {
                        openWizard(item);
                    }
                });
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setStyle("");
            }
        });
        table.getColumns().setAll(List.of(
                column("ID", 70, p -> String.valueOf(p.id())),
                titleColumn,
                column("难度", 90, p -> difficultyText(p.difficulty())),
                column("状态", 110, p -> p.status() == null
                        ? "—" : StatusText.text(p.status())),
                column("当前版本", 100, p -> p.currentVersionNo() == null
                        ? "—" : "v" + p.currentVersionNo()),
                column("更新时间", 150, p -> TIME_FORMAT.format(
                        Instant.ofEpochMilli(p.updatedAtMillis())))));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("暂无题目，点击「新建题目」开始创建"));
        table.setRowFactory(view -> {
            TableRow<ProblemView> row = new TableRow<>();
            row.setCursor(Cursor.HAND);
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty()) {
                    openWizard(row.getItem());
                }
            });
            return row;
        });
        VBox.setVgrow(table, Priority.ALWAYS);

        VBox content = new VBox(8, toolbar, statusLabel, table);
        content.setPadding(new Insets(16));
        VBox.setVgrow(table, Priority.ALWAYS);
        listRoot.setCenter(content);
    }

    private static TableColumn<ProblemView, String> column(String title, double width,
                                                           Function<ProblemView, String> getter) {
        TableColumn<ProblemView, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private void refresh() {
        int seq = ++requestSeq;
        statusLabel.setText("正在加载题目…");
        background.execute(() -> {
            try {
                List<ProblemView> problems = api.listProblems();
                javafx.application.Platform.runLater(() -> {
                    if (seq != requestSeq) {
                        return;
                    }
                    table.setItems(FXCollections.observableArrayList(problems));
                    statusLabel.setText("共 " + problems.size() + " 道题目");
                });
            } catch (ClientException e) {
                javafx.application.Platform.runLater(() -> {
                    if (seq == requestSeq) {
                        statusLabel.setText("加载失败");
                    }
                    error("加载题目失败", TeacherApiClient.describe(e));
                });
            }
        });
    }

    private void openWizard(ProblemView problem) {
        ProblemWizardView wizard = new ProblemWizardView(api, background, problem, () -> {
            setCenter(listRoot);
            refresh();
        });
        setCenter(wizard);
    }

    private void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message);
        alert.setHeaderText(null);
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }

    private void error(String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(header);
        alert.setContentText(message);
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }

    private static String difficultyText(String difficulty) {
        if (difficulty == null) {
            return "—";
        }
        return switch (difficulty) {
            case "EASY" -> "简单";
            case "MEDIUM" -> "中等";
            case "HARD" -> "困难";
            default -> difficulty;
        };
    }
}
