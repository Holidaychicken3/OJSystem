package com.ojsystem.client.student;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.StatusBadge;
import com.ojsystem.client.ui.TagSuggestions;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.api.StudentProblemView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.LongConsumer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/** P-02 学生题目列表：标签多选筛选、通过率、本人状态与空状态。 */
public final class StudentProblemListView extends VBox {

    private static final String ALL = "全部";

    private final StudentApiClient api;
    private final Executor executor;
    private final LongConsumer onOpen;
    private final VBox listBox = new VBox(8);

    private final ComboBox<String> difficultyBox = new ComboBox<>();
    private final ComboBox<String> statusBox = new ComboBox<>();
    private final TextField tagInputField = new TextField();
    private final FlowPane selectedTagChips = new FlowPane(6, 6);
    private final Set<String> knownTags = new LinkedHashSet<>();
    private final Set<String> selectedTags = new LinkedHashSet<>();
    private final Label summary = new Label();
    private final Button refresh = new Button("刷新");

    private List<StudentProblemView> allItems = List.of();
    private boolean loading;

    public StudentProblemListView(StudentApiClient api, Executor executor, LongConsumer onOpen) {
        super(14);
        this.api = api;
        this.executor = executor;
        this.onOpen = onOpen;
        setPadding(new Insets(20));
        build();
        load();
    }

    private void build() {
        Label title = new Label("题目练习");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");

        difficultyBox.getItems().setAll(ALL, "简单", "中等", "困难");
        difficultyBox.getSelectionModel().selectFirst();
        statusBox.getItems().setAll(ALL, "未开始", "尝试过", "已通过");
        statusBox.getSelectionModel().selectFirst();
        difficultyBox.setOnAction(event -> renderFiltered());
        statusBox.setOnAction(event -> renderFiltered());
        refresh.setOnAction(event -> load());

        tagInputField.setPromptText("输入标签搜索");
        tagInputField.setPrefWidth(240);
        TagSuggestions.install(tagInputField, () -> knownTags,
                tag -> containsIgnoreCase(selectedTags, tag), false, this::addTagFilter);

        summary.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(8, summary, spacer, difficultyBox, statusBox, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        Label tagTitle = new Label("标签筛选");
        tagTitle.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        HBox tagInputRow = new HBox(8, tagInputField);
        tagInputRow.setAlignment(Pos.CENTER_LEFT);
        selectedTagChips.setPadding(new Insets(2, 0, 2, 0));
        VBox tagArea = new VBox(6, tagTitle, tagInputRow, selectedTagChips);

        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(title, toolbar, tagArea, scroll);
    }

    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        showSkeleton();
        executor.execute(() -> {
            try {
                List<StudentProblemView> items = api.listProblems(null, null, null);
                Platform.runLater(() -> {
                    loading = false;
                    allItems = items == null ? List.of() : items;
                    rebuildTags();
                    renderFiltered();
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    loading = false;
                    listBox.getChildren().setAll(errorState(StudentApiClient.describe(e)));
                });
            }
        });
    }

    private void rebuildTags() {
        Set<String> tags = new LinkedHashSet<>();
        for (StudentProblemView item : allItems) {
            if (item.knowledgePoints() != null) {
                for (String tag : item.knowledgePoints().split(",")) {
                    if (!tag.isBlank()) {
                        tags.add(tag.trim());
                    }
                }
            }
        }
        knownTags.clear();
        knownTags.addAll(tags);
        selectedTags.retainAll(tags);
        rebuildTagChips();
    }

    private void rebuildTagChips() {
        selectedTagChips.getChildren().clear();
        if (selectedTags.isEmpty()) {
            Label empty = new Label("未选择标签");
            empty.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
            selectedTagChips.getChildren().add(empty);
        }
        for (String tag : selectedTags) {
            Label text = new Label(tag);
            text.setStyle("-fx-text-fill: " + Theme.PRIMARY + "; -fx-font-size: 12px;");
            Button remove = new Button("×");
            remove.setStyle("-fx-background-color: transparent; -fx-text-fill: "
                    + Theme.PRIMARY + "; -fx-padding: 0 2 0 2; -fx-font-size: 13px;");
            remove.setCursor(Cursor.HAND);
            remove.setOnAction(event -> removeTagFilter(tag));
            HBox chip = new HBox(2, text, remove);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.setPadding(new Insets(2, 6, 2, 8));
            chip.setStyle("-fx-background-color: " + Theme.PRIMARY_SOFT
                    + "; -fx-background-radius: 11;");
            selectedTagChips.getChildren().add(chip);
        }
    }

    private void addTagFilter(String raw) {
        String tag = raw == null ? "" : raw.trim();
        if (tag.isEmpty()) {
            return;
        }
        String canonical = null;
        for (String known : knownTags) {
            if (known.equalsIgnoreCase(tag)) {
                canonical = known;
                break;
            }
        }
        if (canonical == null) {
            return;
        }
        selectedTags.add(canonical);
        tagInputField.clear();
        rebuildTagChips();
        renderFiltered();
    }

    private void removeTagFilter(String tag) {
        selectedTags.remove(tag);
        rebuildTagChips();
        renderFiltered();
    }

    private static boolean containsIgnoreCase(Set<String> values, String target) {
        for (String value : values) {
            if (value.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    private void renderFiltered() {
        String difficulty = mapDifficulty(difficultyBox.getValue());
        String status = mapStatus(statusBox.getValue());
        List<StudentProblemView> items = new ArrayList<>();
        for (StudentProblemView item : allItems) {
            if (difficulty != null && !difficulty.equals(item.difficulty())) {
                continue;
            }
            if (status != null && !status.equals(item.myStatus())) {
                continue;
            }
            if (!selectedTags.isEmpty() && !matchesAllTags(item.knowledgePoints())) {
                continue;
            }
            items.add(item);
        }
        render(items);
    }

    private boolean matchesAllTags(String knowledgePoints) {
        if (knowledgePoints == null || knowledgePoints.isBlank()) {
            return false;
        }
        Set<String> own = new LinkedHashSet<>();
        for (String tag : knowledgePoints.split(",")) {
            if (!tag.isBlank()) {
                own.add(tag.trim());
            }
        }
        return own.containsAll(selectedTags);
    }

    private void render(List<StudentProblemView> items) {
        summary.setText("共 " + items.size() + " 道题");
        if (items.isEmpty()) {
            Label empty = new Label("没有符合条件的题目");
            empty.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + ";");
            Button retry = new Button("刷新");
            retry.setOnAction(event -> load());
            VBox box = new VBox(10, empty, retry);
            box.setAlignment(Pos.CENTER);
            box.setPadding(new Insets(48));
            listBox.getChildren().setAll(box);
            return;
        }
        List<Node> rows = new ArrayList<>();
        for (StudentProblemView item : items) {
            rows.add(row(item));
        }
        listBox.getChildren().setAll(rows);
    }

    private HBox row(StudentProblemView item) {
        Circle dot = new Circle(4, Color.web(statusColor(item.myStatus())));
        Label title = new Label(item.title());
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        Label difficulty = new Label(difficultyText(item.difficulty()));
        difficulty.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        Label knowledge = new Label(item.knowledgePoints() == null
                ? "" : item.knowledgePoints().replace(",", " · "));
        knowledge.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label passRate = new Label(item.passRate() == null
                ? "—" : Math.round(item.passRate() * 100) + "%");
        passRate.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        StatusBadge badge = new StatusBadge(item.myStatus(), false);

        HBox row = new HBox(10, dot, title, difficulty, knowledge, spacer, passRate, badge);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(12, 14, 12, 14));
        row.setCursor(Cursor.HAND);
        row.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 10;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 10;");
        row.setOnMouseEntered(event -> row.setStyle("-fx-background-color: " + Theme.PRIMARY_SOFT + ";"
                + " -fx-background-radius: 10; -fx-border-color: " + Theme.BORDER + ";"
                + " -fx-border-radius: 10;"));
        row.setOnMouseExited(event -> row.setStyle("-fx-background-color: " + Theme.SURFACE + ";"
                + " -fx-background-radius: 10; -fx-border-color: " + Theme.BORDER + ";"
                + " -fx-border-radius: 10;"));
        row.setOnMouseClicked(event -> onOpen.accept(item.id()));
        return row;
    }

    private void showSkeleton() {
        List<Node> rows = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Region block = new Region();
            block.setPrefHeight(18);
            block.setMaxWidth(Double.MAX_VALUE);
            block.setStyle("-fx-background-color: " + Theme.BORDER + "; -fx-background-radius: 4;");
            HBox row = new HBox(block);
            row.setPadding(new Insets(16, 14, 16, 14));
            row.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 10;"
                    + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 10;");
            rows.add(row);
        }
        listBox.getChildren().setAll(rows);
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

    private static String statusColor(String myStatus) {
        return switch (myStatus == null ? "" : myStatus) {
            case "SOLVED" -> Theme.SUCCESS;
            case "ATTEMPTED" -> Theme.INFO;
            default -> Theme.TEXT_MUTED;
        };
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

    private static String mapDifficulty(String value) {
        if (value == null || ALL.equals(value)) {
            return null;
        }
        return switch (value) {
            case "简单" -> "EASY";
            case "中等" -> "MEDIUM";
            case "困难" -> "HARD";
            default -> value;
        };
    }

    private static String mapStatus(String value) {
        if (value == null || ALL.equals(value)) {
            return null;
        }
        return switch (value) {
            case "未开始" -> "NOT_STARTED";
            case "尝试过" -> "ATTEMPTED";
            case "已通过" -> "SOLVED";
            default -> value;
        };
    }
}
