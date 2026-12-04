package com.ojsystem.client.teacher;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.ProblemStatement;
import com.ojsystem.client.ui.StatusText;
import com.ojsystem.client.ui.TagSuggestions;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.common.api.CaseCheckView;
import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.GenerateCaseView;
import com.ojsystem.common.api.GenerateResultView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.ScriptView;
import com.ojsystem.common.api.VersionView;
import java.io.File;
import java.nio.file.Files;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

/**
 * 教师题目五步向导：基本信息 → 数据来源 → 限制 → 脚本与数据 → 确认与发布。
 *
 * <p>仅保留“生成模式”：生成器脚本按（随机种子, 用例编号）产出多组输入，
 * 参考解生成标准输出并体检，体检通过后自动固化，无需单独的一致性检查。</p>
 */
public final class ProblemWizardView extends BorderPane {

    private static final String[] STEP_TITLES = {
            "基本信息", "数据来源", "限制", "脚本与数据", "确认与发布"
    };
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final TeacherApiClient api;
    private final Executor background;
    private final Runnable onClose;

    private ProblemView problem;
    private VersionView version;
    private List<VersionView> versions = List.of();
    private int step = 1;
    private boolean busy;

    // ---- 步骤 1
    private final TextField titleField = new TextField();
    private final TextArea statementArea = new TextArea();
    private final TextArea inputArea = new TextArea();
    private final TextArea outputArea = new TextArea();
    private final TextArea inputSampleArea = new TextArea();
    private final TextArea outputSampleArea = new TextArea();
    private final TextArea dataScaleArea = new TextArea();
    private final TextField tagInputField = new TextField();
    private final FlowPane tagChips = new FlowPane(6, 6);
    private final Set<String> knowledgeTags = new LinkedHashSet<>();
    private final Set<String> knownTags = new LinkedHashSet<>();
    private final ComboBox<String> difficultyBox = new ComboBox<>();
    private final Label step1Message = new Label();

    // ---- 步骤 2
    private final Button createVersionButton = new Button("创建版本");
    private final Label step2Message = new Label();

    // ---- 脚本与数据
    private GenerateResultView lastGenerateResult;
    private CheckResultView lastCheckResult;
    private final TableView<GenerateCaseView> generateTable = new TableView<>();
    private final TableView<CaseCheckView> checkTable = new TableView<>();
    private final Label step3Message = new Label();

    // ---- 限制
    private final Spinner<Integer> timeSpinner = new Spinner<>(1, 10000, 1000);
    private final Spinner<Integer> memorySpinner = new Spinner<>(16, 1024, 256);
    private final Spinner<Integer> caseCountSpinner = new Spinner<>(1, 50, 1);
    private final Label limitsMessage = new Label();
    private Long syncedVersionId;
    private String syncedVersionStatus;

    // ---- 步骤 5
    private final Button publishButton = new Button("发布");
    private final Label publishMessage = new Label();

    // ---- 布局
    private final Label headerTitle = new Label();
    private final Label[] stepLabels = new Label[5];
    private final BorderPane rightPane = new BorderPane();
    private final Button prevButton = new Button("上一步");
    private final Button nextButton = new Button("下一步");
    private final Button saveButton = new Button("保存");
    private final Label hintLabel = new Label();
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Label statusLabel = new Label();

    public ProblemWizardView(TeacherApiClient api, Executor background, ProblemView problem,
                             Runnable onClose) {
        this.api = api;
        this.background = background;
        this.problem = problem;
        this.onClose = onClose;
        configureControls();
        buildLayout();
        fillProblemFields();
        updateHeader();
        renderStep();
        loadKnownTags();
        if (problem != null && problem.id() > 0) {
            loadVersions();
        }
    }

    // ================================================================ 构建

    private void configureControls() {
        statementArea.setWrapText(true);
        statementArea.setPrefRowCount(5);
        inputArea.setWrapText(true);
        inputArea.setPrefRowCount(3);
        outputArea.setWrapText(true);
        outputArea.setPrefRowCount(3);
        inputSampleArea.setWrapText(true);
        inputSampleArea.setPrefRowCount(3);
        outputSampleArea.setWrapText(true);
        outputSampleArea.setPrefRowCount(3);
        dataScaleArea.setWrapText(true);
        dataScaleArea.setPrefRowCount(2);
        inputSampleArea.setPromptText("学生可见的输入样例，可单独复制");
        outputSampleArea.setPromptText("学生可见的输出样例，可单独复制");
        dataScaleArea.setPromptText("例如：1 ≤ n ≤ 10^5，1 ≤ a[i] ≤ 10^9");

        titleField.setPromptText("1~100 个字符");
        difficultyBox.getItems().setAll("简单", "中等", "困难");
        difficultyBox.getSelectionModel().select("中等");

        tagInputField.setPromptText("输入标签搜索，无匹配时按回车新建");
        tagInputField.setPrefWidth(280);
        TagSuggestions.install(tagInputField, () -> knownTags,
                tag -> containsTag(knowledgeTags, tag), true, this::addTag);

        timeSpinner.setEditable(true);
        memorySpinner.setEditable(true);
        caseCountSpinner.setEditable(true);

        configuredGenerateTable();
        configuredCheckTable();

        step1Message.setWrapText(true);
        step2Message.setWrapText(true);
        step3Message.setWrapText(true);
        limitsMessage.setWrapText(true);
        publishMessage.setWrapText(true);
        hintLabel.setWrapText(true);
        hintLabel.setStyle("-fx-text-fill: " + Theme.WARNING + "; -fx-font-size: 12px;");
        statusLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");

        progress.setPrefSize(18, 18);
        progress.setVisible(false);
    }

    private void configuredGenerateTable() {
        generateTable.getColumns().setAll(List.of(
                caseColumn("用例", 70, c -> String.valueOf(c.caseNo())),
                caseColumn("耗时(ms)", 100, c -> String.valueOf(c.elapsedMs())),
                caseColumn("输入字节", 100, c -> String.valueOf(c.inputBytes())),
                caseColumn("输入哈希", 320, c -> c.inputHash() == null ? "" : c.inputHash())));
        generateTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        generateTable.setPlaceholder(new Label("尚未生成数据"));
        generateTable.setPrefHeight(180);
        generateTable.setMinWidth(0);
    }

    private void configuredCheckTable() {
        checkTable.getColumns().setAll(List.of(
                caseColumn("用例", 70, c -> String.valueOf(c.caseNo())),
                caseColumn("结果", 80, c -> c.passed() ? "通过" : "失败"),
                caseColumn("耗时(ms)", 100, c -> String.valueOf(c.elapsedMs())),
                caseColumn("RSS(MB)", 100, c -> c.rssPeakMb() == null
                        ? "—" : String.valueOf(c.rssPeakMb())),
                caseColumn("原因", 320, c -> c.reason() == null ? "" : c.reason())));
        checkTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        checkTable.setPlaceholder(new Label("尚未执行体检"));
        checkTable.setPrefHeight(180);
        checkTable.setMinWidth(0);
    }

    private static <T> TableColumn<T, String> caseColumn(String title, double width,
                                                         java.util.function.Function<T, String> getter) {
        TableColumn<T, String> column = new TableColumn<>(title);
        column.setPrefWidth(width);
        column.setCellValueFactory(data -> new ReadOnlyStringWrapper(
                getter.apply(data.getValue())));
        return column;
    }

    private void buildLayout() {
        Label title = new Label("题目向导");
        title.setStyle("-fx-font-size: 18px; -fx-font-weight: bold;");
        headerTitle.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button back = new Button("返回题目列表");
        back.setOnAction(event -> onClose.run());
        HBox header = new HBox(12, title, headerTitle, spacer, back);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(0, 0, 12, 0));

        VBox indicator = new VBox(8);
        indicator.setPrefWidth(170);
        indicator.setMinWidth(170);
        indicator.setPadding(new Insets(8, 12, 8, 0));
        Label indicatorTitle = new Label("步骤");
        indicatorTitle.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        indicator.getChildren().add(indicatorTitle);
        for (int i = 0; i < STEP_TITLES.length; i++) {
            Label label = new Label();
            label.setWrapText(true);
            label.setPadding(new Insets(6, 8, 6, 8));
            stepLabels[i] = label;
            indicator.getChildren().add(label);
        }

        prevButton.setOnAction(event -> goToStep(step - 1));
        nextButton.setOnAction(event -> goToStep(step + 1));
        saveButton.setOnAction(event -> saveCurrentStep());

        Region bottomSpacer = new Region();
        HBox.setHgrow(bottomSpacer, Priority.ALWAYS);
        HBox bottom = new HBox(8, prevButton, nextButton, saveButton, progress, statusLabel,
                bottomSpacer, hintLabel);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(12, 0, 0, 0));

        setTop(header);
        setLeft(indicator);
        rightPane.setMinWidth(0);
        setCenter(rightPane);
        setBottom(bottom);
        setPadding(new Insets(16));
        setMinWidth(0);
    }

    private void updateHeader() {
        headerTitle.setText(problem == null
                ? "新建题目"
                : "题目 ID " + problem.id() + " · " + safe(problem.title()));
    }

    private void fillProblemFields() {
        if (problem == null) {
            return;
        }
        titleField.setText(safe(problem.title()));
        statementArea.setText(ProblemStatement.removeDataScale(safe(problem.statementMd())));
        inputArea.setText(safe(problem.inputSpec()));
        outputArea.setText(safe(problem.outputSpec()));
        ProblemStatement.SampleSections samples = ProblemStatement.parse(problem.sampleMd());
        inputSampleArea.setText(samples.input());
        outputSampleArea.setText(samples.output());
        dataScaleArea.setText(ProblemStatement.extractDataScale(problem.statementMd()));
        knowledgeTags.clear();
        if (problem.knowledgePoints() != null) {
            for (String tag : problem.knowledgePoints().split(",")) {
                if (!tag.isBlank()) {
                    knowledgeTags.add(tag.trim());
                }
            }
        }
        rebuildTagChips();
        difficultyBox.getSelectionModel().select(difficultyLabel(problem.difficulty()));
    }

    // ================================================================ 知识点标签

    private void addTag(String raw) {
        String tag = raw == null ? "" : raw.trim();
        if (tag.isEmpty()) {
            return;
        }
        knowledgeTags.add(tag);
        knownTags.add(tag);
        tagInputField.clear();
        rebuildTagChips();
    }

    private void removeTag(String tag) {
        knowledgeTags.remove(tag);
        rebuildTagChips();
    }

    private static boolean containsTag(Set<String> tags, String target) {
        for (String tag : tags) {
            if (tag.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    private void rebuildTagChips() {
        tagChips.getChildren().clear();
        for (String tag : knowledgeTags) {
            Label text = new Label(tag);
            text.setStyle("-fx-text-fill: " + Theme.PRIMARY + "; -fx-font-size: 12px;");
            Button remove = new Button("×");
            remove.setStyle("-fx-background-color: transparent; -fx-text-fill: " + Theme.PRIMARY + ";"
                    + " -fx-padding: 0 2 0 2; -fx-font-size: 13px;");
            remove.setOnAction(event -> removeTag(tag));
            HBox chip = new HBox(2, text, remove);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.setPadding(new Insets(2, 6, 2, 8));
            chip.setStyle("-fx-background-color: " + Theme.PRIMARY_SOFT
                    + "; -fx-background-radius: 11;");
            tagChips.getChildren().add(chip);
        }
        if (knowledgeTags.isEmpty()) {
            Label empty = new Label("可以为空");
            empty.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
            tagChips.getChildren().add(empty);
        }
    }

    private void loadKnownTags() {
        if (api == null) {
            return;
        }
        background.execute(() -> {
            try {
                List<ProblemView> problems = api.listProblems();
                Set<String> tags = new LinkedHashSet<>();
                if (problems != null) {
                    for (ProblemView item : problems) {
                        if (item.knowledgePoints() != null) {
                            for (String tag : item.knowledgePoints().split(",")) {
                                if (!tag.isBlank()) {
                                    tags.add(tag.trim());
                                }
                            }
                        }
                    }
                }
                Platform.runLater(() -> knownTags.addAll(tags));
            } catch (ClientException ignored) {
                // 已有标签加载失败不影响手动创建
            }
        });
    }

    // ================================================================ 步骤切换

    private void renderStep() {
        switch (step) {
            case 1 -> renderStep1();
            case 2 -> renderStep2();
            case 3 -> renderStep3();
            case 4 -> renderStep4();
            default -> renderStep5();
        }
        updateStepIndicator();
        updateNav();
    }

    private void updateStepIndicator() {
        for (int i = 0; i < stepLabels.length; i++) {
            int number = i + 1;
            String text = number + ". " + STEP_TITLES[i];
            stepLabels[i].setText(text);
            if (number == step) {
                stepLabels[i].setStyle("-fx-background-color: " + Theme.PRIMARY_SOFT
                        + "; -fx-text-fill: " + Theme.PRIMARY + ";"
                        + " -fx-font-weight: bold; -fx-background-radius: 6;");
            } else if (number < step) {
                stepLabels[i].setStyle("-fx-text-fill: " + Theme.SUCCESS + ";");
            } else {
                stepLabels[i].setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + ";");
            }
        }
    }

    private void updateNav() {
        prevButton.setDisable(busy || step <= 1);
        nextButton.setDisable(busy || step >= 5 || !canAdvance(step));
        boolean saveApplicable = step == 1
                || (step == 3 && version != null
                && !"PUBLISHED".equals(version.status()));
        saveButton.setDisable(busy || !saveApplicable);
        String hint = hintText();
        hintLabel.setText(hint == null ? "" : hint);
        hintLabel.setVisible(hint != null && !hint.isBlank());
        hintLabel.setManaged(hint != null && !hint.isBlank());
    }

    private boolean canAdvance(int current) {
        return switch (current) {
            case 1 -> problem != null;
            case 2, 3, 4 -> version != null;
            default -> false;
        };
    }

    private String hintText() {
        if (busy) {
            return "";
        }
        if (step == 1 && problem == null) {
            return "请先填写并保存题目基本信息";
        }
        if (step == 2 && version == null) {
            return "请先创建版本后再继续";
        }
        if ((step == 3 || step == 4) && version == null) {
            return "请先创建版本";
        }
        if (step == 5 && version != null && !"PUBLISHED".equals(version.status())
                && !publishReady()) {
            return "请先在步骤 4 生成数据并通过体检";
        }
        return "";
    }

    private void goToStep(int target) {
        if (busy || target < 1 || target > 5) {
            return;
        }
        if (target > step && !(target == step + 1 && canAdvance(step))) {
            return;
        }
        step = target;
        renderStep();
    }

    private void saveCurrentStep() {
        if (step == 1) {
            saveBasic();
        } else if (step == 3) {
            saveLimits();
        }
    }

    private void setStepContent(Region content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent;");
        rightPane.setCenter(scroll);
    }

    private void setBusy(boolean value, String text) {
        busy = value;
        progress.setVisible(value);
        statusLabel.setText(text == null ? "" : text);
        rightPane.setDisable(value);
        updateNav();
    }

    // ================================================================ 步骤 1

    private void renderStep1() {
        VBox box = new VBox(10);
        box.setPadding(new Insets(4, 8, 4, 4));
        VBox tagArea = new VBox(6, tagInputField, tagChips);
        box.getChildren().addAll(
                sectionTitle("步骤 1 · 基本信息"),
                hint("标题 1~100 个字符；题目描述与输入输出说明需填写完整。"),
                field("标题", titleField),
                field("Markdown 题面", statementArea),
                field("输入说明", inputArea),
                field("输出说明", outputArea),
                field("输入样例", inputSampleArea),
                field("输出样例", outputSampleArea),
                field("数据规模", dataScaleArea),
                field("知识点（可为空）", tagArea),
                field("难度", difficultyBox),
                step1Message);
        rebuildTagChips();
        setStepContent(box);
    }

    private void saveBasic() {
        String title = text(titleField);
        if (title.isBlank()) {
            showMessage(step1Message, "标题不能为空", true);
            return;
        }
        String statement = ProblemStatement.withDataScale(text(statementArea), text(dataScaleArea));
        String sample = ProblemStatement.join(text(inputSampleArea), text(outputSampleArea));
        ProblemUpsertRequest request = new ProblemUpsertRequest(
                title,
                statement,
                text(inputArea),
                text(outputArea),
                sample,
                String.join(",", knowledgeTags),
                difficultyCode(difficultyBox.getValue()));
        if (problem == null) {
            call("正在创建题目…", () -> api.createProblem(request), created -> {
                problem = created;
                updateHeader();
                showMessage(step1Message, "题目已创建（ID " + created.id() + "）", false);
                renderStep();
            }, this::handleBasicError);
        } else {
            call("正在保存题目…", () -> api.updateProblem(problem.id(), request), updated -> {
                problem = updated;
                updateHeader();
                showMessage(step1Message, "已保存", false);
                renderStep();
            }, this::handleBasicError);
        }
    }

    private void handleBasicError(ClientException e) {
        String message = TeacherApiClient.describe(e);
        showMessage(step1Message, message, true);
        markFieldError(message);
        errorAlert("保存失败", message);
    }

    private void markFieldError(String message) {
        titleField.setStyle("");
        statementArea.setStyle("");
        inputArea.setStyle("");
        outputArea.setStyle("");
        inputSampleArea.setStyle("");
        outputSampleArea.setStyle("");
        dataScaleArea.setStyle("");
        if (message == null) {
            return;
        }
        if (message.contains("标题")) {
            titleField.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
        }
        if (message.contains("题面")) {
            statementArea.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
        }
        if (message.contains("输入说明")) {
            inputArea.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
        }
        if (message.contains("输出说明")) {
            outputArea.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
        }
        if (message.contains("样例")) {
            inputSampleArea.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
            outputSampleArea.setStyle("-fx-border-color: " + Theme.DANGER + "; -fx-border-width: 1;");
        }
    }

    // ================================================================ 步骤 2

    private void renderStep2() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(4, 8, 4, 4));
        box.getChildren().addAll(sectionTitle("步骤 2 · 数据来源"),
                hint("系统使用生成器脚本生成多组输入，并用参考解生成标准输出。"
                        + "不同用例编号可生成不同规模的数据。"));

        boolean hasVersion = version != null;

        if (hasVersion) {
            box.getChildren().add(new Label("当前版本：v" + version.versionNo()
                    + "（" + StatusText.text(version.status()) + "）"));
            if ("PUBLISHED".equals(version.status())) {
                box.getChildren().add(hint("当前版本已发布，如需修改请新建版本。"));
            } else {
                box.getChildren().add(hint("已有未发布版本，请先完成或发布后再新建版本。"));
            }
        } else {
            box.getChildren().add(hint("该题目尚未创建版本，请创建后继续。"));
        }

        boolean canCreate = !hasVersion || "PUBLISHED".equals(version.status());
        createVersionButton.setText(hasVersion ? "新建版本" : "创建版本");
        createVersionButton.setDisable(busy || !canCreate);
        createVersionButton.setOnAction(event -> createVersion());
        box.getChildren().addAll(createVersionButton, step2Message);
        setStepContent(box);
    }

    private void createVersion() {
        if (problem == null) {
            showMessage(step2Message, "请先保存题目基本信息", true);
            return;
        }
        call("正在创建版本…", () -> {
            VersionView created = api.createVersion(problem.id(), "GENERATED");
            if (created.caseCount() <= 0) {
                created = api.updateLimits(created.id(),
                        new LimitsRequest(1000, 256, 1, randomSeed()));
            }
            return created;
        }, created -> {
            version = created;
            List<VersionView> copy = new ArrayList<>(versions);
            copy.add(created);
            versions = copy;
            resetDataState();
            showMessage(step2Message, "版本 v" + created.versionNo() + " 已创建", false);
            step = 3;
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(step2Message, message, true);
            errorAlert("创建版本失败", message);
        });
    }

    private VersionView pickVersion() {
        if (versions.isEmpty()) {
            return null;
        }
        VersionView unpublished = null;
        for (VersionView candidate : versions) {
            if (!"PUBLISHED".equals(candidate.status())
                    && (unpublished == null
                    || candidate.versionNo() > unpublished.versionNo())) {
                unpublished = candidate;
            }
        }
        if (unpublished != null) {
            return unpublished;
        }
        if (problem != null && problem.currentVersionId() != null) {
            for (VersionView candidate : versions) {
                if (candidate.id() == problem.currentVersionId()) {
                    return candidate;
                }
            }
        }
        VersionView latest = versions.get(0);
        for (VersionView candidate : versions) {
            if (candidate.versionNo() > latest.versionNo()) {
                latest = candidate;
            }
        }
        return latest;
    }

    private void loadVersions() {
        call("正在加载版本信息…", () -> api.listVersions(problem.id()), list -> {
            versions = list == null ? List.of() : list;
            version = pickVersion();
            resetDataState();
            if (version != null) {
                syncLimitsIfNeeded();
            }
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(step2Message, message, true);
            errorAlert("加载版本失败", message);
        });
    }

    private void resetDataState() {
        lastGenerateResult = null;
        lastCheckResult = null;
        generateTable.getItems().clear();
        checkTable.getItems().clear();
        syncedVersionId = null;
        syncedVersionStatus = null;
    }

    // ================================================================ 步骤 4

    private void renderStep4() {
        VBox box = new VBox(12);
        box.setMinWidth(0);
        box.setPadding(new Insets(4, 8, 4, 4));
        box.getChildren().add(sectionTitle("步骤 4 · 脚本与数据"));
        if (version == null) {
            box.getChildren().add(hint("请先在步骤 2 创建版本。"));
            setStepContent(box);
            return;
        }
        box.getChildren().add(versionSummary());
        boolean editable = !"PUBLISHED".equals(version.status());
        if (!editable) {
            box.getChildren().add(hint("当前版本已发布，数据与脚本只读；如需修改请新建版本。"));
        } else if ("CHECKED".equals(version.status())) {
            box.getChildren().add(hint("再次生成或上传脚本会自动回到草稿状态。"));
        }

        box.getChildren().add(sectionTitle("生成脚本"));
        box.getChildren().add(hint("生成器会被调用一次，不传参数；随机数和用例数量都由生成器代码决定，"
                + "并写出 1.in、2.in……，平台会按连续编号读取。参考解用于生成标准输出；"
                + "校验器仅供特殊判题使用，生成模式不执行一致性检查。"));
        VBox scripts = new VBox(6,
                scriptRow("GENERATOR", "生成器"),
                scriptRow("REFERENCE", "参考解"),
                scriptRow("CHECKER", "校验器"));
        scripts.setPadding(new Insets(4, 0, 0, 0));
        box.getChildren().add(scripts);

        List<String> missing = missingRoles();
        if (!missing.isEmpty()) {
            box.getChildren().add(hint("缺少脚本：" + String.join("、", chineseRole(missing))
                    + "，生成按钮不可用。"));
        }
        if (version.caseCount() <= 0) {
            box.getChildren().add(hint("用例数量由生成器写出的 1.in、2.in……决定。"));
        }

        GenerateResultView result = lastGenerateResult;
        Button generateButton = new Button("生成数据");
        generateButton.setDisable(busy || !editable || !missing.isEmpty());
        generateButton.setOnAction(event -> generateData());
        Button healthButton = new Button("生成标准输出并体检");
        healthButton.setDisable(busy || !editable || script("REFERENCE") == null);
        healthButton.setOnAction(event -> runHealthCheck());
        box.getChildren().add(new HBox(8, generateButton, healthButton));

        if (result != null && result.cases() != null) {
            generateTable.setItems(FXCollections.observableArrayList(result.cases()));
        }
        box.getChildren().add(generateTable);

        if (result != null) {
            Label resultLabel = new Label("生成结果：共 " + result.caseCount() + " 个用例，"
                    + "aggregateHash=" + orDash(result.aggregateHash()));
            resultLabel.setWrapText(true);
            resultLabel.setMinWidth(0);
            box.getChildren().add(resultLabel);
        }
        box.getChildren().addAll(step3Message, buildCheckResultSection());
        setStepContent(box);
    }

    private Node buildCheckResultSection() {
        VBox box = new VBox(6, sectionTitle("检查结果"));
        if (lastCheckResult == null) {
            box.getChildren().add(hint("尚未执行体检。"));
            return box;
        }
        CheckResultView result = lastCheckResult;
        Label summary = new Label((result.passed() ? "通过" : "失败")
                + "（共 " + result.total() + " 项，失败 " + result.failed() + " 项）"
                + (result.message() == null || result.message().isBlank()
                ? "" : " · " + result.message())
                + " · " + formatMillis(result.checkedAtMillis()));
        summary.setWrapText(true);
        summary.setStyle(result.passed()
                ? "-fx-text-fill: " + Theme.SUCCESS + ";" : "-fx-text-fill: " + Theme.DANGER + ";");
        if (result.details() != null) {
            checkTable.setItems(FXCollections.observableArrayList(result.details()));
        }
        box.getChildren().addAll(summary, checkTable);
        return box;
    }

    private Node scriptRow(String role, String title) {
        ScriptView script = script(role);
        Label name = new Label(title + "（" + role + "）");
        name.setMinWidth(140);
        Label meta = new Label(script == null
                ? "未上传"
                : script.fileName() + " · " + formatSize(script.sizeBytes())
                + " · " + shortHash(script.sha256()));
        meta.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        meta.setWrapText(true);
        if (script != null) {
            meta.setTooltip(new javafx.scene.control.Tooltip("SHA-256：" + script.sha256()));
        }
        HBox.setHgrow(meta, Priority.ALWAYS);
        Button choose = new Button("选择 .java");
        choose.setDisable(busy || "PUBLISHED".equals(version.status()));
        choose.setOnAction(event -> chooseScript(role));
        HBox row = new HBox(10, name, meta, choose);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private List<String> missingRoles() {
        List<String> missing = new ArrayList<>();
        for (String role : List.of("GENERATOR", "REFERENCE")) {
            if (script(role) == null) {
                missing.add(role);
            }
        }
        return missing;
    }

    private static List<String> chineseRole(List<String> roles) {
        List<String> labels = new ArrayList<>();
        for (String role : roles) {
            labels.add("GENERATOR".equals(role) ? "生成器" : "参考解");
        }
        return labels;
    }

    private ScriptView script(String role) {
        if (version == null || version.scripts() == null) {
            return null;
        }
        for (ScriptView script : version.scripts()) {
            if (role.equalsIgnoreCase(script.role())) {
                return script;
            }
        }
        return null;
    }

    private void chooseScript(String role) {
        if (version == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择 " + ("GENERATOR".equals(role) ? "生成器"
                : ("CHECKER".equals(role) ? "校验器" : "参考解")) + " 脚本");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Java 源文件", "*.java"));
        File file = chooser.showOpenDialog(window());
        if (file == null) {
            return;
        }
        long versionId = version.id();
        String status = version.status();
        call("正在上传脚本…", () -> {
            reopenIfNeeded(versionId, status);
            return api.uploadScript(versionId, role, file.getName(),
                    Files.readAllBytes(file.toPath()));
        }, updated -> {
            version = updated;
            if (!"CHECKER".equals(role)) {
                lastGenerateResult = null;
                lastCheckResult = null;
                generateTable.getItems().clear();
                checkTable.getItems().clear();
            }
            showMessage(step3Message, "脚本已上传", false);
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(step3Message, message, true);
            errorAlert("上传脚本失败", message);
        });
    }

    private void generateData() {
        if (version == null) {
            return;
        }
        LimitsPlan plan = planLimits();
        call("正在生成数据…", () -> {
            VersionView working = applyLimitPlan(version, plan);
            if ("CHECKED".equals(working.status())) {
                api.reopen(working.id());
            }
            GenerateResultView generated = api.generate(working.id());
            return new GenerateOutcome(generated, api.getVersion(working.id()));
        }, outcome -> {
            version = outcome.version();
            syncedVersionId = null;
            lastGenerateResult = outcome.result();
            lastCheckResult = null;
            checkTable.getItems().clear();
            showMessage(step3Message, "生成完成：共 " + outcome.result().caseCount()
                    + " 个用例，请继续生成标准输出并体检", false);
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(step3Message, message, true);
            errorAlert("生成失败", message);
        });
    }

    private void runHealthCheck() {
        if (version == null) {
            return;
        }
        LimitsPlan plan = planLimits();
        call("正在生成标准输出并体检…", () -> {
            VersionView working = applyLimitPlan(version, plan);
            if ("CHECKED".equals(working.status())) {
                api.reopen(working.id());
            }
            CheckResultView result = api.healthCheck(working.id());
            if (result.passed()) {
                api.freeze(working.id());
            }
            return new HealthOutcome(result, api.getVersion(working.id()));
        }, outcome -> {
            version = outcome.version();
            lastCheckResult = outcome.result();
            if (outcome.result().passed()) {
                showMessage(step3Message, "数据已生成并校验完成", false);
            } else {
                showMessage(step3Message, "体检未通过，请查看失败原因", true);
            }
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(step3Message, message, true);
            errorAlert("体检失败", message);
        });
    }

    private void reopenIfNeeded(long versionId, String status) throws ClientException {
        if ("CHECKED".equals(status)) {
            api.reopen(versionId);
        }
    }

    private static long randomSeed() {
        return java.util.concurrent.ThreadLocalRandom.current().nextLong();
    }

    /** 读取当前限制输入，作为生成/体检前的待应用参数。 */
    private LimitsPlan planLimits() {
        syncLimitsIfNeeded();
        int timeLimit = spinnerValue(timeSpinner);
        int memoryLimit = spinnerValue(memorySpinner);
        int caseCount = Math.max(1, spinnerValue(caseCountSpinner));
        long seed = version.randomSeed() != null ? version.randomSeed() : randomSeed();
        boolean changed = timeLimit != version.timeLimitMs()
                || memoryLimit != version.memoryLimitMb()
                || caseCount != version.caseCount()
                || version.caseCount() <= 0;
        return new LimitsPlan(timeLimit, memoryLimit, caseCount, seed, changed);
    }

    private VersionView applyLimitPlan(VersionView current, LimitsPlan plan) throws ClientException {
        if (!plan.changed()) {
            return current;
        }
        if (!"DRAFT".equals(current.status())) {
            api.reopen(current.id());
        }
        return api.updateLimits(current.id(), new LimitsRequest(plan.timeLimit(),
                plan.memoryLimit(), plan.caseCount(), plan.seed()));
    }

    // ================================================================ 步骤 3

    private void renderStep3() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(4, 8, 4, 4));
        box.getChildren().add(sectionTitle("步骤 3 · 限制"));
        if (version == null) {
            box.getChildren().add(hint("请先在步骤 2 创建版本。"));
            setStepContent(box);
            return;
        }
        syncLimitsIfNeeded();
        boolean editable = !"PUBLISHED".equals(version.status());
        box.getChildren().add(versionSummary());
        if (!editable) {
            box.getChildren().add(hint("当前版本已发布，限制只读。"));
        } else if ("CHECKED".equals(version.status())) {
            box.getChildren().add(hint("修改限制会自动回到草稿状态，需要重新生成数据并体检。"));
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(140);
        grid.getColumnConstraints().add(labelColumn);
        int row = 0;
        grid.add(new Label("时间限制（1~10000 ms）"), 0, row);
        grid.add(timeSpinner, 1, row++);
        grid.add(new Label("内存限制（16~1024 MB）"), 0, row);
        grid.add(memorySpinner, 1, row++);
        grid.add(new Label("用例数（1~50）"), 0, row);
        grid.add(caseCountSpinner, 1, row++);
        box.getChildren().add(grid);
        timeSpinner.setDisable(!editable);
        memorySpinner.setDisable(!editable);
        caseCountSpinner.setDisable(!editable);

        Button saveLimitsButton = new Button("保存限制");
        saveLimitsButton.setDisable(busy || !editable);
        saveLimitsButton.setOnAction(event -> saveLimits());
        box.getChildren().addAll(saveLimitsButton, limitsMessage);
        box.getChildren().add(hint("文件模式下用例数量以生成器实际写出的 1.in、2.in……为准；"
                + "这里的用例数仅用于兼容旧的标准输出模式。随机数由生成器代码自行决定。"));
        setStepContent(box);
    }

    private void syncLimitsIfNeeded() {
        if (version == null) {
            return;
        }
        if (Objects.equals(syncedVersionId, version.id())
                && Objects.equals(syncedVersionStatus, version.status())) {
            return;
        }
        timeSpinner.getValueFactory().setValue(version.timeLimitMs());
        memorySpinner.getValueFactory().setValue(version.memoryLimitMb());
        caseCountSpinner.getValueFactory().setValue(Math.max(1, version.caseCount()));
        syncedVersionId = version.id();
        syncedVersionStatus = version.status();
    }

    private void saveLimits() {
        if (version == null) {
            return;
        }
        int timeLimit = spinnerValue(timeSpinner);
        int memoryLimit = spinnerValue(memorySpinner);
        int caseCount = spinnerValue(caseCountSpinner);
        if (timeLimit < 1 || timeLimit > 10000) {
            showMessage(limitsMessage, "时间限制必须在 1~10000 毫秒之间", true);
            return;
        }
        if (memoryLimit < 16 || memoryLimit > 1024) {
            showMessage(limitsMessage, "内存限制必须在 16~1024 兆字节之间", true);
            return;
        }
        if (caseCount < 1 || caseCount > 50) {
            showMessage(limitsMessage, "用例数量必须在 1~50 之间", true);
            return;
        }
        long seed = version.randomSeed() != null ? version.randomSeed() : randomSeed();
        LimitsRequest request = new LimitsRequest(timeLimit, memoryLimit, caseCount, seed);
        long versionId = version.id();
        String status = version.status();
        call("正在保存限制…", () -> {
            reopenIfNeeded(versionId, status);
            return api.updateLimits(versionId, request);
        }, updated -> {
            version = updated;
            syncedVersionId = null;
            lastGenerateResult = null;
            lastCheckResult = null;
            generateTable.getItems().clear();
            checkTable.getItems().clear();
            showMessage(limitsMessage, "限制已保存，请生成数据并体检", false);
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(limitsMessage, message, true);
            errorAlert("保存限制失败", message);
        });
    }

    // ================================================================ 步骤 5

    private void renderStep5() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(4, 8, 4, 4));
        box.getChildren().add(sectionTitle("步骤 5 · 确认与发布"));
        if (version == null) {
            box.getChildren().add(hint("请先在步骤 2 创建版本并完成数据准备。"));
            setStepContent(box);
            return;
        }
        box.getChildren().add(versionSummary());

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(6);
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(140);
        grid.getColumnConstraints().add(labelColumn);
        addInfoRow(grid, 0, "版本状态", StatusText.text(version.status()));
        addInfoRow(grid, 1, "数据来源", StatusText.text(version.dataSource()));
        addInfoRow(grid, 2, "时间限制", version.timeLimitMs() + " ms");
        addInfoRow(grid, 3, "内存限制", version.memoryLimitMb() + " MB");
        addInfoRow(grid, 4, "用例数", String.valueOf(version.caseCount()));
        addInfoRow(grid, 5, "数据哈希", orDash(version.dataHash()));
        addInfoRow(grid, 6, "体检时间", formatMillis(version.healthCheckedAtMillis()));
        addInfoRow(grid, 7, "体检结果", version.healthCheckPassed() ? "通过" : "未通过");
        box.getChildren().add(grid);

        if ("PUBLISHED".equals(version.status())) {
            box.getChildren().add(hint("该版本已发布，编辑已禁用。如需修改请新建版本。"));
        } else if (!publishReady()) {
            box.getChildren().add(hint("请先在步骤 4 生成数据并通过体检，发布按钮才会启用。"));
        } else {
            box.getChildren().add(hint("发布后版本只读，学生可立即提交该题目。"));
        }

        publishButton.setDisable(busy || !publishReady());
        publishButton.setOnAction(event -> publishVersion());
        box.getChildren().addAll(publishButton, publishMessage);
        if ("PUBLISHED".equals(version.status())) {
            Label published = new Label("该版本已发布。");
            published.setStyle("-fx-text-fill: " + Theme.SUCCESS + "; -fx-font-weight: bold;");
            box.getChildren().add(published);
        }
        setStepContent(box);
    }

    private boolean publishReady() {
        if (version == null || "PUBLISHED".equals(version.status())) {
            return false;
        }
        return "CHECKED".equals(version.status())
                && version.caseCount() > 0
                && version.healthCheckPassed()
                && isSha256(version.dataHash());
    }

    private static boolean isSha256(String value) {
        return value != null && value.matches("[0-9a-fA-F]{64}");
    }

    private void publishVersion() {
        if (!publishReady()) {
            return;
        }
        long versionId = version.id();
        call("正在发布…", () -> api.publish(versionId, true), published -> {
            version = published;
            publishButton.setDisable(true);
            showMessage(publishMessage, "发布成功：版本 v" + published.versionNo()
                    + " 已发布，学生可立即提交", false);
            renderStep();
        }, e -> {
            String message = TeacherApiClient.describe(e);
            showMessage(publishMessage, message, true);
            errorAlert("发布失败", message);
        });
    }

    private Node versionSummary() {
        Label label = new Label("版本 v" + version.versionNo() + " · "
                + StatusText.text(version.dataSource()) + " · "
                + StatusText.text(version.status())
                + " · 时间 " + version.timeLimitMs() + " ms / 内存 "
                + version.memoryLimitMb() + " MB / "
                + (isSha256(version.dataHash()) ? "用例 " + version.caseCount()
                        : "暂未生成用例"));
        label.setStyle("-fx-font-weight: bold; -fx-text-fill: " + Theme.PRIMARY + ";");
        label.setWrapText(true);
        return label;
    }

    private static void addInfoRow(GridPane grid, int row, String name, String value) {
        Label key = new Label(name + "：");
        key.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + ";");
        Label val = new Label(value == null ? "—" : value);
        val.setWrapText(true);
        grid.add(key, 0, row);
        grid.add(val, 1, row);
    }

    // ================================================================ 公共辅助

    private <T> void call(String busyText, Callable<T> task, Consumer<T> onSuccess) {
        call(busyText, task, onSuccess, e ->
                errorAlert("操作失败", TeacherApiClient.describe(e)));
    }

    private <T> void call(String busyText, Callable<T> task, Consumer<T> onSuccess,
                          Consumer<ClientException> onError) {
        setBusy(true, busyText);
        background.execute(() -> {
            try {
                T result = task.call();
                Platform.runLater(() -> {
                    setBusy(false, "");
                    onSuccess.accept(result);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    setBusy(false, "");
                    onError.accept(e);
                });
            } catch (Exception e) {
                Platform.runLater(() -> {
                    setBusy(false, "");
                    errorAlert("操作失败", e.getMessage() == null
                            ? "未知错误" : e.getMessage());
                });
            }
        });
    }

    private static int spinnerValue(Spinner<Integer> spinner) {
        String text = spinner.getEditor().getText();
        if (text != null && !text.isBlank()) {
            try {
                int value = Integer.parseInt(text.trim());
                spinner.getValueFactory().setValue(value);
                return value;
            } catch (NumberFormatException ignored) {
                // 回退到 Spinner 当前值
            }
        }
        Integer value = spinner.getValue();
        return value == null ? 0 : value;
    }

    private static VBox field(String label, Node node) {
        Label key = new Label(label);
        key.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        VBox box = new VBox(4, key, node);
        if (node instanceof Region region) {
            region.setMaxWidth(Double.MAX_VALUE);
        }
        return box;
    }

    private static Label sectionTitle(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        return label;
    }

    private static Label hint(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        return label;
    }

    private static void showMessage(Label label, String message, boolean error) {
        label.setText(message == null ? "" : message);
        label.setStyle(error
                ? "-fx-text-fill: " + Theme.DANGER + ";" : "-fx-text-fill: " + Theme.SUCCESS + ";");
    }

    private static String text(TextField field) {
        return field.getText() == null ? "" : field.getText().trim();
    }

    private static String text(TextArea area) {
        return area.getText() == null ? "" : area.getText();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String orDash(Object value) {
        return value == null ? "—" : String.valueOf(value);
    }

    private static String formatMillis(Long millis) {
        return millis == null ? "—" : TIME_FORMAT.format(Instant.ofEpochMilli(millis));
    }

    private static String formatSize(Integer bytes) {
        return bytes == null ? "—" : (bytes < 1024 ? bytes + " B" : (bytes / 1024) + " KB");
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isBlank()) {
            return "—";
        }
        return hash.length() <= 12 ? hash : hash.substring(0, 12) + "…";
    }

    private static String difficultyCode(String label) {
        if (label == null) {
            return "MEDIUM";
        }
        return switch (label) {
            case "简单" -> "EASY";
            case "困难" -> "HARD";
            default -> "MEDIUM";
        };
    }

    private static String difficultyLabel(String code) {
        if (code == null) {
            return "中等";
        }
        return switch (code) {
            case "EASY" -> "简单";
            case "HARD" -> "困难";
            default -> "中等";
        };
    }

    private javafx.stage.Window window() {
        return getScene() == null ? null : getScene().getWindow();
    }

    private void errorAlert(String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setHeaderText(header);
        alert.setContentText(message == null ? "未知错误" : message);
        if (window() != null) {
            alert.initOwner(window());
        }
        Theme.applyToDialog(alert.getDialogPane());
        alert.showAndWait();
    }

    private record HealthOutcome(CheckResultView result, VersionView version) {
    }

    private record GenerateOutcome(GenerateResultView result, VersionView version) {
    }

    private record LimitsPlan(int timeLimit, int memoryLimit, int caseCount, long seed,
                              boolean changed) {
    }
}
