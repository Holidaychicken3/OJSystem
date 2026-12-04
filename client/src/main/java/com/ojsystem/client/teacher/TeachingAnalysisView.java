package com.ojsystem.client.teacher;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.ui.Toast;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Toggle;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * 教师教学分析（FR-L-04）：按题目 / 知识点 / 班级聚合，表格展示统计口径，
 * 柱状图展示当前选中行（未选中时为全部条目汇总）的错误分类分布。
 *
 * <p>类名与 {@code common.api.TeachingAnalysisView} 相同，DTO 均以全限定名引用。</p>
 */
public final class TeachingAnalysisView extends BorderPane {

    private static final List<String> ERROR_ORDER = List.of(
            "COMPILE_ERROR", "NULL_POINTER", "INDEX_OUT_OF_BOUNDS", "ARITHMETIC",
            "RUNTIME_OTHER", "PARTIAL_FAIL", "MASS_FAIL", "TIMEOUT", "MEMORY", "UNKNOWN");

    private static final Map<String, String> ERROR_LABELS = Map.ofEntries(
            Map.entry("COMPILE_ERROR", "编译错误"),
            Map.entry("NULL_POINTER", "空指针"),
            Map.entry("INDEX_OUT_OF_BOUNDS", "越界"),
            Map.entry("ARITHMETIC", "算术异常"),
            Map.entry("RUNTIME_OTHER", "其他运行异常"),
            Map.entry("PARTIAL_FAIL", "个别用例错误"),
            Map.entry("MASS_FAIL", "大面积错误"),
            Map.entry("TIMEOUT", "运行超时"),
            Map.entry("MEMORY", "内存超限"),
            Map.entry("UNKNOWN", "未知"));

    private final TeacherApiClient api;
    private final Executor background;
    private final Runnable onBack;

    private final ToggleGroup dimensionGroup = new ToggleGroup();
    private final TableView<com.ojsystem.common.api.TeachingAnalysisView.Item> table =
            new TableView<>();
    private final BarChart<String, Number> chart = new BarChart<>(new CategoryAxis(),
            new NumberAxis());
    private final Label statusLabel = new Label();
    private final Label chartHint = new Label();
    private final Label chartEmpty = new Label("暂无错误分类数据");

    private String dimension = "PROBLEM";
    private int requestSeq;

    public TeachingAnalysisView(TeacherApiClient api, Executor background, Runnable onBack) {
        this.api = api;
        this.background = background;
        this.onBack = onBack;
        build();
        load();
    }

    private void build() {
        Label title = new Label("教学分析");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");

        ToggleButton byProblem = dimensionButton("按题目", "PROBLEM");
        ToggleButton byKnowledge = dimensionButton("按知识点", "KNOWLEDGE");
        ToggleButton byClass = dimensionButton("按班级", "CLASS");
        byProblem.setSelected(true);
        HBox toggles = new HBox(6, byProblem, byKnowledge, byClass);
        toggles.setAlignment(Pos.CENTER_LEFT);
        dimensionGroup.selectedToggleProperty().addListener(
                (observable, oldToggle, newToggle) -> {
                    if (newToggle == null) {
                        if (oldToggle != null) {
                            oldToggle.setSelected(true);
                        }
                        return;
                    }
                    dimension = String.valueOf(newToggle.getUserData());
                    updateToggleStyles();
                    load();
                });

        Button refreshButton = new Button("刷新");
        refreshButton.setOnAction(event -> load());
        Button backButton = new Button("返回主界面");
        backButton.setOnAction(event -> onBack.run());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(12, title, spacer, toggles, refreshButton, backButton);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 12, 0));

        statusLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");

        buildTable();
        VBox chartPanel = buildChartPanel();
        VBox content = new VBox(10, header, statusLabel, table, chartPanel);
        content.setPadding(new Insets(16));
        setCenter(content);
    }

    private ToggleButton dimensionButton(String text, String value) {
        ToggleButton button = new ToggleButton(text);
        button.setUserData(value);
        button.setToggleGroup(dimensionGroup);
        button.setStyle(toggleStyle(false));
        return button;
    }

    private void updateToggleStyles() {
        for (Toggle toggle : dimensionGroup.getToggles()) {
            if (toggle instanceof ToggleButton button) {
                button.setStyle(toggleStyle(button.isSelected()));
            }
        }
    }

    private static String toggleStyle(boolean selected) {
        if (selected) {
            return "-fx-background-color: " + Theme.PRIMARY + "; -fx-text-fill: white;"
                    + " -fx-border-color: transparent; -fx-background-radius: 6;"
                    + " -fx-border-radius: 6;";
        }
        return "-fx-background-color: transparent; -fx-text-fill: " + Theme.TEXT_SECONDARY
                + "; -fx-border-color: " + Theme.BORDER + "; -fx-background-radius: 6;"
                + " -fx-border-radius: 6;";
    }

    private void buildTable() {
        table.getColumns().setAll(List.of(
                column("名称", 240, this::labelOf),
                column("提交数", 90, item -> String.valueOf(item.submissionCount())),
                column("提交学生数", 110, item -> String.valueOf(item.submittedStudents())),
                column("通过率", 90, item -> percent(item.passRate())),
                column("失败学生数", 110, item -> String.valueOf(item.failedStudents())),
                column("失败率", 90, item -> percent(item.failureRate())),
                column("平均耗时(ms)", 110,
                        item -> String.valueOf(Math.round(item.averageElapsedMs())))));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("暂无统计数据"));
        table.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldItem, newItem) -> updateChart(newItem));
        VBox.setVgrow(table, Priority.ALWAYS);
    }

    private static TableColumn<com.ojsystem.common.api.TeachingAnalysisView.Item, String> column(
            String title, double width,
            Function<com.ojsystem.common.api.TeachingAnalysisView.Item, String> getter) {
        TableColumn<com.ojsystem.common.api.TeachingAnalysisView.Item, String> column =
                new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private VBox buildChartPanel() {
        Label chartTitle = new Label("错误分类分布");
        chartTitle.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        chartHint.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox chartHeader = new HBox(8, chartTitle, spacer, chartHint);
        chartHeader.setAlignment(Pos.CENTER_LEFT);

        chart.setAnimated(false);
        chart.setLegendVisible(false);
        chart.setCategoryGap(16);
        chart.setBarGap(4);
        if (chart.getYAxis() instanceof NumberAxis valueAxis) {
            valueAxis.setForceZeroInRange(true);
        }
        chartEmpty.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + ";");
        chartEmpty.setVisible(false);
        chartEmpty.setManaged(false);

        StackPane chartBox = new StackPane(chart, chartEmpty);
        chartBox.setPrefHeight(260);
        chartBox.setMinHeight(200);

        VBox panel = new VBox(6, chartHeader, chartBox);
        panel.setPadding(new Insets(10));
        panel.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 10;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 10;");
        return panel;
    }

    private void load() {
        String requested = dimension;
        int seq = ++requestSeq;
        statusLabel.setText("正在加载教学分析…");
        table.getSelectionModel().clearSelection();
        table.setItems(FXCollections.observableArrayList());
        showEmptyChart("暂无错误分类数据");
        background.execute(() -> {
            try {
                com.ojsystem.common.api.TeachingAnalysisView data = api.analysis(requested);
                Platform.runLater(() -> {
                    if (seq != requestSeq) {
                        return;
                    }
                    apply(data);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    if (seq != requestSeq) {
                        return;
                    }
                    statusLabel.setText("加载失败");
                    String message = describe(e);
                    Toast.show(this, message, Toast.Kind.ERROR);
                });
            }
        });
    }

    private void apply(com.ojsystem.common.api.TeachingAnalysisView data) {
        List<com.ojsystem.common.api.TeachingAnalysisView.Item> items =
                data == null || data.items() == null ? List.of() : data.items();
        table.setItems(FXCollections.observableArrayList(items));
        table.getSelectionModel().clearSelection();
        StringBuilder status = new StringBuilder("共 " + items.size() + " 条");
        if (data != null && data.ruleVersion() != null && !data.ruleVersion().isBlank()) {
            status.append(" · 规则版本 ").append(data.ruleVersion());
        }
        statusLabel.setText(status.toString());
        updateChart(null);
    }

    private void updateChart(com.ojsystem.common.api.TeachingAnalysisView.Item selected) {
        Map<String, Integer> distribution = new LinkedHashMap<>();
        if (selected != null) {
            merge(distribution, selected.errorDistribution());
            chartHint.setText("当前选中：" + labelOf(selected));
        } else {
            for (com.ojsystem.common.api.TeachingAnalysisView.Item item : table.getItems()) {
                merge(distribution, item.errorDistribution());
            }
            chartHint.setText("未选中条目，展示全部条目汇总");
        }
        renderChart(distribution);
    }

    private void renderChart(Map<String, Integer> distribution) {
        chart.getData().clear();
        if (distribution.isEmpty()) {
            showEmptyChart("暂无错误分类数据");
            return;
        }
        showChart();
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        for (String code : orderedCodes(distribution)) {
            series.getData().add(new XYChart.Data<>(errorLabel(code), distribution.get(code)));
        }
        chart.getData().add(series);
    }

    private static List<String> orderedCodes(Map<String, Integer> distribution) {
        List<String> codes = new ArrayList<>();
        for (String code : ERROR_ORDER) {
            if (distribution.containsKey(code)) {
                codes.add(code);
            }
        }
        for (String code : distribution.keySet()) {
            if (!codes.contains(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    private void showChart() {
        chart.setVisible(true);
        chart.setManaged(true);
        chartEmpty.setVisible(false);
        chartEmpty.setManaged(false);
    }

    private void showEmptyChart(String message) {
        chart.getData().clear();
        chart.setVisible(false);
        chart.setManaged(false);
        chartEmpty.setText(message);
        chartEmpty.setVisible(true);
        chartEmpty.setManaged(true);
    }

    private static void merge(Map<String, Integer> target, Map<String, Integer> source) {
        if (source == null) {
            return;
        }
        for (Map.Entry<String, Integer> entry : source.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            int value = entry.getValue() == null ? 0 : entry.getValue();
            target.merge(entry.getKey(), value, Integer::sum);
        }
    }

    private String labelOf(com.ojsystem.common.api.TeachingAnalysisView.Item item) {
        if (item.label() != null && !item.label().isBlank()) {
            return item.label();
        }
        return item.key() == null || item.key().isBlank() ? "—" : item.key();
    }

    private static String errorLabel(String code) {
        String label = ERROR_LABELS.get(code);
        return label == null ? code : label;
    }

    private static String percent(Double rate) {
        return rate == null ? "—" : String.format(Locale.ROOT, "%.1f%%", rate * 100.0);
    }

    private static String describe(ClientException e) {
        if (e.httpStatus() == 404) {
            return "教学分析功能暂不可用，请稍后重试";
        }
        return TeacherApiClient.describe(e);
    }
}
