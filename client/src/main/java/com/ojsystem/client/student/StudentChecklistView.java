package com.ojsystem.client.student;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.ui.Toast;
import com.ojsystem.common.api.SubmissionResultResponse;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * 学生自查清单（FR-L-02）：按错误分类聚合展示次数、检查建议与最近一次提交。
 *
 * <p>类名与 {@code common.api.StudentChecklistView} 相同，DTO 均以全限定名引用。</p>
 */
public final class StudentChecklistView extends VBox {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

    private final StudentApiClient api;
    private final Executor executor;
    private final VBox listBox = new VBox(8);
    private final Label summary = new Label();
    private final Button refresh = new Button("刷新");

    private boolean loading;

    public StudentChecklistView(StudentApiClient api, Executor executor) {
        super(14);
        this.api = api;
        this.executor = executor;
        setPadding(new Insets(20));
        build();
        load();
    }

    private void build() {
        Label title = new Label("自查清单");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");

        summary.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        refresh.setOnAction(event -> load());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(8, summary, spacer, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        getChildren().addAll(title, toolbar, scroll);
    }

    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        summary.setText("正在加载…");
        listBox.getChildren().setAll(hint("正在加载自查清单…", Theme.TEXT_MUTED));
        executor.execute(() -> {
            try {
                com.ojsystem.common.api.StudentChecklistView view = api.checklist();
                Platform.runLater(() -> {
                    loading = false;
                    render(view);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    loading = false;
                    String message = describe(e);
                    summary.setText("加载失败");
                    listBox.getChildren().setAll(errorState(message));
                    Toast.show(this, message, Toast.Kind.ERROR);
                });
            }
        });
    }

    private void render(com.ojsystem.common.api.StudentChecklistView view) {
        List<com.ojsystem.common.api.StudentChecklistView.Item> items =
                view == null || view.items() == null ? List.of() : view.items();
        if (items.isEmpty()) {
            summary.setText("共 0 类问题");
            listBox.getChildren().setAll(emptyState());
            return;
        }
        int total = 0;
        for (com.ojsystem.common.api.StudentChecklistView.Item item : items) {
            total += item.count();
        }
        summary.setText("共 " + items.size() + " 类问题 · 累计 " + total + " 次");
        List<Node> cards = new ArrayList<>(items.size());
        for (com.ojsystem.common.api.StudentChecklistView.Item item : items) {
            cards.add(card(item));
        }
        listBox.getChildren().setAll(cards);
    }

    private VBox card(com.ojsystem.common.api.StudentChecklistView.Item item) {
        String label = item.label() == null || item.label().isBlank()
                ? fallbackLabel(item.category()) : item.label();
        Label name = new Label(label);
        name.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");

        Label count = new Label(item.count() + " 次");
        count.setStyle("-fx-background-color: " + Theme.PRIMARY_SOFT + "; -fx-text-fill: "
                + Theme.PRIMARY + "; -fx-background-radius: 11; -fx-padding: 1 8;"
                + " -fx-font-size: 12px;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox head = new HBox(8, name, spacer, count);
        head.setAlignment(Pos.CENTER_LEFT);

        Label suggestion = new Label(item.suggestion() == null || item.suggestion().isBlank()
                ? "暂无检查建议" : item.suggestion());
        suggestion.setWrapText(true);
        suggestion.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12.5px;");

        long lastId = item.lastSubmissionId();
        String latestText = lastId > 0
                ? "最近提交 #" + lastId + " · " + time(item.lastSubmittedAt())
                : "最近提交 —";
        Label latest = new Label(latestText);
        latest.setStyle("-fx-text-fill: " + (lastId > 0 ? Theme.PRIMARY : Theme.TEXT_MUTED)
                + "; -fx-font-size: 12px;");

        VBox card = new VBox(6, head, suggestion, latest);
        card.setPadding(new Insets(12, 14, 12, 14));
        applyCardStyle(card, false);
        if (lastId > 0) {
            card.setCursor(Cursor.HAND);
            Tooltip.install(card, new Tooltip("点击查看最近一次判题结果"));
            card.setOnMouseEntered(event -> applyCardStyle(card, true));
            card.setOnMouseExited(event -> applyCardStyle(card, false));
            card.setOnMouseClicked(event -> openResult(lastId));
        }
        return card;
    }

    private static void applyCardStyle(VBox card, boolean hover) {
        card.setStyle("-fx-background-color: " + (hover ? Theme.PRIMARY_SOFT : Theme.SURFACE)
                + "; -fx-background-radius: 10; -fx-border-color: " + Theme.BORDER
                + "; -fx-border-radius: 10;");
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
                Platform.runLater(() -> Toast.show(this, describe(e), Toast.Kind.ERROR));
            }
        });
    }

    private VBox emptyState() {
        Label empty = new Label("暂无需要自查的问题");
        empty.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + ";");
        VBox box = new VBox(10, empty);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(48));
        return box;
    }

    private VBox errorState(String message) {
        Label label = new Label(message);
        label.setWrapText(true);
        label.setStyle("-fx-text-fill: " + Theme.DANGER + ";");
        Button retry = new Button("重试");
        retry.setOnAction(event -> load());
        VBox box = new VBox(10, label, retry);
        box.setPadding(new Insets(32));
        return box;
    }

    private static Label hint(String text, String color) {
        Label label = new Label(text);
        label.setStyle("-fx-text-fill: " + color + ";");
        return label;
    }

    private static String time(long epochMillis) {
        return epochMillis <= 0 ? "—" : TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    private static String fallbackLabel(String category) {
        if (category == null) {
            return "未知";
        }
        return switch (category) {
            case "COMPILE_ERROR" -> "编译错误";
            case "NULL_POINTER" -> "空指针";
            case "INDEX_OUT_OF_BOUNDS" -> "越界";
            case "ARITHMETIC" -> "算术异常";
            case "RUNTIME_OTHER" -> "其他运行异常";
            case "PARTIAL_FAIL" -> "个别用例错误";
            case "MASS_FAIL" -> "大面积错误";
            case "TIMEOUT" -> "运行超时";
            case "MEMORY" -> "内存超限";
            default -> category;
        };
    }

    private static String describe(ClientException e) {
        if (e.httpStatus() == 404) {
            return "自查清单功能暂不可用，请稍后重试";
        }
        return StudentApiClient.describe(e);
    }
}
