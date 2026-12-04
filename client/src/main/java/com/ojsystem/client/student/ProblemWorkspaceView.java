package com.ojsystem.client.student;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.MarkdownView;
import com.ojsystem.client.ui.ProblemStatement;
import com.ojsystem.client.ui.SelectableText;
import com.ojsystem.client.ui.StatusText;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.ui.Toast;
import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.api.SubmissionResultResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;

/** P-03 题目作答：左题面右编辑器，底部结果面板。 */
public final class ProblemWorkspaceView extends BorderPane {

    private static final int MAX_BYTES = 128 * 1024;
    private static final String MAX_BYTES_TEXT = "128 KB";
    private static final long JUDGE_POLL_TIMEOUT_MS = 120_000;
    private static final Map<String, Integer> RANK = Map.ofEntries(
            Map.entry("CREATED", 0), Map.entry("QUEUED", 1), Map.entry("COMPILING", 2),
            Map.entry("RUNNING", 3), Map.entry("JUDGING", 4),
            Map.entry("ACCEPTED", 5), Map.entry("WRONG_ANSWER", 5),
            Map.entry("TIME_LIMIT_EXCEEDED", 5), Map.entry("MEMORY_LIMIT_EXCEEDED", 5),
            Map.entry("RUNTIME_ERROR", 5), Map.entry("COMPILE_ERROR", 5),
            Map.entry("SYSTEM_ERROR", 5));
    private static final Pattern ID_PATTERN = Pattern.compile("(\\d{1,18})");

    private final StudentApiClient api;
    private final Executor executor;
    private final long problemId;
    private final DraftStore drafts;
    private final Runnable onBack;

    private final CodeArea codeArea = new CodeArea();
    private final SubmissionResultPanel resultPanel;
    private final MarkdownView markdown = new MarkdownView();
    private final Label titleLabel = new Label("加载中…");
    private final Label metaLabel = new Label();
    private final SelectableText inputSpecLabel = new SelectableText(13);
    private final SelectableText outputSpecLabel = new SelectableText(13);
    private final Label inputHeading = section("输入说明");
    private final Label outputHeading = section("输出说明");
    private final Label dataScaleHeading = section("数据规模");
    private final SelectableText dataScaleLabel = new SelectableText(13);
    private final TextArea inputSampleArea = new TextArea();
    private final TextArea outputSampleArea = new TextArea();
    private final VBox inputSampleSection;
    private final VBox outputSampleSection;
    private final Label limitsLabel = new Label();
    private final Label saveHint = new Label("草稿未保存");
    private final Button submitButton = new Button("提交");
    private final Button templateButton = new Button("插入模板");
    private final Timeline autosave;

    private ScrollPane leftScroll;
    private Timeline judgePoll;
    private long judgePollStartedAt;
    private boolean loaded;
    private boolean dirty;
    private boolean submitting;
    private long submissionId;
    private String lastStatus;

    public ProblemWorkspaceView(StudentApiClient api, Executor executor, long problemId,
                                DraftStore drafts, Runnable onBack) {
        this.api = api;
        this.executor = executor;
        this.problemId = problemId;
        this.drafts = drafts;
        this.onBack = onBack;
        this.resultPanel = new SubmissionResultPanel(api, executor);
        this.resultPanel.setEmbeddedInScroll(true);
        this.inputSampleSection = sampleSection("输入样例", inputSampleArea);
        this.outputSampleSection = sampleSection("输出样例", outputSampleArea);
        this.resultPanel.setOnRefresh(this::refreshStatus);
        build();
        this.autosave = new Timeline(new KeyFrame(Duration.seconds(30), event -> saveIfDirty()));
        this.autosave.setCycleCount(Timeline.INDEFINITE);
        this.autosave.play();
        load();
    }

    private void build() {
        SplitPane split = new SplitPane(leftPane(), rightPane());
        split.setOrientation(Orientation.HORIZONTAL);
        split.setDividerPositions(0.4);
        SplitPane.setResizableWithParent(split.getItems().get(0), false);
        setCenter(split);
        setTop(topBar());
        setStyle("-fx-background-color: " + Theme.BACKGROUND + ";");
    }

    private HBox topBar() {
        Button back = new Button("← 返回题目列表");
        back.setStyle("-fx-background-color: transparent; -fx-text-fill: " + Theme.PRIMARY + ";");
        back.setOnAction(event -> {
            if (confirmDiscard()) {
                autosave.stop();
                stopJudgePolling();
                onBack.run();
            }
        });
        limitsLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(10, back, spacer, limitsLabel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(12, 20, 8, 20));
        return bar;
    }

    private ScrollPane leftPane() {
        titleLabel.setStyle("-fx-font-size: 22px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        metaLabel.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        VBox content = new VBox(14, titleLabel, metaLabel,
                section("题目描述"), markdown,
                inputHeading, inputSpecLabel,
                outputHeading, outputSpecLabel,
                inputSampleSection, outputSampleSection,
                dataScaleHeading, dataScaleLabel);
        content.setPadding(new Insets(10, 20, 24, 20));
        content.setFillWidth(true);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        this.leftScroll = scroll;
        installWheelForwarding();
        return scroll;
    }

    private void installWheelForwarding() {
        markdown.addEventFilter(ScrollEvent.SCROLL, event -> {
            if (leftScroll == null) {
                return;
            }
            double range = leftScroll.getContent().getBoundsInLocal().getHeight()
                    - leftScroll.getViewportBounds().getHeight();
            if (range <= 0) {
                return;
            }
            double delta = event.getDeltaY() / range;
            leftScroll.setVvalue(Math.max(0, Math.min(1, leftScroll.getVvalue() - delta)));
            event.consume();
        });
    }

    private VBox sampleSection(String title, TextArea area) {
        Label label = new Label(title);
        label.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        Button copy = new Button("复制");
        copy.setStyle("-fx-background-color: transparent; -fx-text-fill: " + Theme.PRIMARY + ";"
                + " -fx-font-size: 12px;");
        copy.setOnAction(event -> copyToClipboard(area.getText()));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(8, label, spacer, copy);
        header.setAlignment(Pos.CENTER_LEFT);

        area.setEditable(false);
        area.setWrapText(false);
        area.setPrefRowCount(4);
        area.setStyle("-fx-font-family: " + Theme.FONT_CODE + "; -fx-font-size: 12px;"
                + " -fx-control-inner-background: " + Theme.SURFACE + ";"
                + " -fx-text-fill: " + Theme.TEXT_PRIMARY + ";");
        VBox box = new VBox(6, header, area);
        box.setPadding(new Insets(10));
        box.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 8;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 8;");
        return box;
    }

    private static void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private VBox rightPane() {
        codeArea.setParagraphGraphicFactory(LineNumberFactory.get(codeArea));
        codeArea.getStyleClass().add("code-area");
        codeArea.setStyle("-fx-background-color: " + Theme.CODE_BG + ";"
                + " -fx-font-family: " + Theme.FONT_CODE + "; -fx-font-size: 13px;");
        codeArea.textProperty().addListener((observable, oldText, newText) -> {
            codeArea.setStyleSpans(0, JavaHighlighter.compute(newText));
            if (loaded) {
                dirty = true;
                saveHint.setText("草稿未保存");
            }
        });
        codeArea.setOnKeyPressed(event -> {
            if (new KeyCodeCombination(KeyCode.ENTER,
                    KeyCombination.CONTROL_DOWN).match(event)) {
                submit();
            }
        });

        Label language = new Label("Java");
        language.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        saveHint.setStyle("-fx-text-fill: " + Theme.TEXT_MUTED + "; -fx-font-size: 12px;");
        templateButton.setOnAction(event -> {
            codeArea.insertText(codeArea.getCaretPosition(), JavaTemplate.TEMPLATE);
            codeArea.requestFocus();
        });
        submitButton.setStyle("-fx-background-color: " + Theme.PRIMARY + "; -fx-text-fill: white;"
                + " -fx-background-radius: 6; -fx-font-weight: 600;");
        submitButton.setOnAction(event -> submit());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox toolbar = new HBox(10, language, spacer, saveHint, templateButton, submitButton);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(10, 14, 10, 14));
        toolbar.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-border-color:"
                + " transparent transparent " + Theme.BORDER + " transparent;");

        VirtualizedScrollPane<CodeArea> editor = new VirtualizedScrollPane<>(codeArea);
        VBox.setVgrow(editor, Priority.ALWAYS);

        ScrollPane resultScroll = new ScrollPane(resultPanel);
        resultScroll.setFitToWidth(true);
        resultScroll.setFitToHeight(false);
        resultScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        resultScroll.setPrefHeight(240);
        resultScroll.setMinHeight(170);
        resultScroll.setMaxHeight(420);
        resultScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        resultPanel.addEventFilter(ScrollEvent.SCROLL, event -> {
            double range = resultPanel.getBoundsInLocal().getHeight()
                    - resultScroll.getViewportBounds().getHeight();
            if (range <= 0) {
                return;
            }
            double delta = event.getDeltaY() / range;
            resultScroll.setVvalue(Math.max(0, Math.min(1,
                    resultScroll.getVvalue() - delta)));
            event.consume();
        });

        VBox box = new VBox(toolbar, editor, resultScroll);
        box.setSpacing(8);
        box.setPadding(new Insets(0, 14, 14, 8));
        return box;
    }

    private static Label section(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: "
                + Theme.TEXT_PRIMARY + ";");
        return label;
    }

    private void load() {
        executor.execute(() -> {
            try {
                StudentProblemDetail detail = api.getProblem(problemId);
                String draft = drafts.load(problemId);
                Platform.runLater(() -> apply(detail, draft));
            } catch (ClientException e) {
                Platform.runLater(() -> Toast.show(this, StudentApiClient.describe(e),
                        Toast.Kind.ERROR));
            }
        });
    }

    private void apply(StudentProblemDetail detail, String draft) {
        titleLabel.setText(detail.title());
        metaLabel.setText(difficultyText(detail.difficulty())
                + "  ·  " + (detail.knowledgePoints() == null || detail.knowledgePoints().isBlank()
                ? "—" : detail.knowledgePoints().replace(",", " · ")));
        String dataScale = ProblemStatement.extractDataScale(detail.statementMd());
        String statement = ProblemStatement.cleanForDisplay(
                ProblemStatement.removeDataScale(detail.statementMd()));
        markdown.setMarkdown(statement);
        inputSpecLabel.setText(detail.inputSpec() == null ? "" : detail.inputSpec());
        outputSpecLabel.setText(detail.outputSpec() == null ? "" : detail.outputSpec());
        boolean hasInputSpec = !inputSpecLabel.getText().isBlank();
        boolean hasOutputSpec = !outputSpecLabel.getText().isBlank();
        inputHeading.setVisible(hasInputSpec);
        inputHeading.setManaged(hasInputSpec);
        inputSpecLabel.setVisible(hasInputSpec);
        inputSpecLabel.setManaged(hasInputSpec);
        outputHeading.setVisible(hasOutputSpec);
        outputHeading.setManaged(hasOutputSpec);
        outputSpecLabel.setVisible(hasOutputSpec);
        outputSpecLabel.setManaged(hasOutputSpec);

        ProblemStatement.SampleSections samples = ProblemStatement.parse(detail.sampleMd());
        inputSampleArea.setText(samples.input());
        outputSampleArea.setText(samples.output());
        boolean hasInput = !samples.input().isBlank();
        inputSampleSection.setVisible(hasInput);
        inputSampleSection.setManaged(hasInput);
        boolean hasOutput = !samples.output().isBlank();
        outputSampleSection.setVisible(hasOutput);
        outputSampleSection.setManaged(hasOutput);

        dataScaleLabel.setText(dataScale);
        boolean hasDataScale = !dataScale.isBlank();
        dataScaleHeading.setVisible(hasDataScale);
        dataScaleHeading.setManaged(hasDataScale);
        dataScaleLabel.setVisible(hasDataScale);
        dataScaleLabel.setManaged(hasDataScale);

        limitsLabel.setText("时间限制 " + detail.timeLimitMs() + " ms  ·  内存限制 "
                + detail.memoryLimitMb() + " MB");

        codeArea.replaceText(draft == null ? "" : draft);
        codeArea.moveTo(codeArea.getLength());
        loaded = true;
        dirty = false;
        saveHint.setText(draft == null || draft.isBlank() ? "无本地草稿" : "已恢复本地草稿");
    }

    private void submit() {
        if (submitting) {
            return;
        }
        String code = codeArea.getText();
        if (code == null || code.isBlank()) {
            Toast.show(this, "代码不能为空", Toast.Kind.ERROR);
            return;
        }
        if (code.indexOf('\0') >= 0) {
            Toast.show(this, "仅接受 Java 源文件", Toast.Kind.ERROR);
            return;
        }
        int bytes = code.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_BYTES) {
            Toast.show(this, "代码大小 " + bytes + " 字节，超过上限 " + MAX_BYTES_TEXT,
                    Toast.Kind.ERROR);
            return;
        }

        submitting = true;
        submitButton.setDisable(true);
        submitButton.setText("判题中");
        saveDraft();
        executor.execute(() -> {
            try {
                SubmitResponse response = api.submit(problemId, code);
                Platform.runLater(() -> {
                    submitting = false;
                    submitButton.setDisable(false);
                    submitButton.setText("提交");
                    submissionId = response.submissionId();
                    lastStatus = response.status();
                    resultPanel.showPlaceholder(submissionId);
                    if (StatusText.isTerminal(response.status())) {
                        fetchResult(true);
                    } else {
                        startJudgePolling();
                    }
                    Toast.show(this, "已提交，编号 " + submissionId, Toast.Kind.SUCCESS);
                });
            } catch (ClientException e) {
                Platform.runLater(() -> {
                    submitting = false;
                    submitButton.setDisable(false);
                    submitButton.setText("提交");
                    if (isDuplicate(e)) {
                        Long existing = existingId(e.getMessage());
                        if (existing != null) {
                            submissionId = existing;
                            resultPanel.showPlaceholder(existing);
                            startJudgePolling();
                            fetchResult(false);
                        }
                        Toast.show(this, "该代码已提交，请勿重复提交", Toast.Kind.WARNING);
                        return;
                    }
                    Toast.show(this, StudentApiClient.describe(e), Toast.Kind.ERROR);
                });
            }
        });
    }

    /** SSE 或连接恢复后的状态更新。 */
    public void handleSubmissionEvent(long eventSubmissionId, String status) {
        if (eventSubmissionId != submissionId || status == null) {
            return;
        }
        if (lastStatus != null && RANK.getOrDefault(status, 0)
                < RANK.getOrDefault(lastStatus, 0)) {
            return;
        }
        lastStatus = status;
        if (StatusText.isTerminal(status)) {
            stopJudgePolling();
            fetchResult(true);
        } else {
            resultPanel.showStatus(status, submissionId);
        }
    }

    public void refreshStatus() {
        if (submissionId > 0) {
            fetchResult(false);
        }
    }

    private void startJudgePolling() {
        stopJudgePolling();
        judgePollStartedAt = System.currentTimeMillis();
        judgePoll = new Timeline(new KeyFrame(Duration.millis(1500), event -> pollJudge()));
        judgePoll.setCycleCount(Timeline.INDEFINITE);
        judgePoll.play();
    }

    private void pollJudge() {
        if (System.currentTimeMillis() - judgePollStartedAt > JUDGE_POLL_TIMEOUT_MS) {
            stopJudgePolling();
            Toast.show(this, "判题超时，可点击右上角刷新重试", Toast.Kind.WARNING);
            return;
        }
        fetchResult(false);
    }

    private void stopJudgePolling() {
        if (judgePoll != null) {
            judgePoll.stop();
            judgePoll = null;
        }
    }

    private void fetchResult(boolean terminal) {
        long id = submissionId;
        if (id <= 0) {
            return;
        }
        executor.execute(() -> {
            try {
                SubmissionResultResponse result = api.getResult(id);
                Platform.runLater(() -> {
                    lastStatus = result.status();
                    if (StatusText.isTerminal(result.status())) {
                        stopJudgePolling();
                        resultPanel.showResult(result);
                    } else {
                        resultPanel.showStatus(result.status(), id);
                    }
                });
            } catch (ClientException e) {
                if (terminal) {
                    Platform.runLater(() -> resultPanel.showError(
                            "结果获取失败：" + StudentApiClient.describe(e)));
                }
            }
        });
    }

    private void saveIfDirty() {
        if (loaded && dirty) {
            saveDraft();
        }
    }

    private void saveDraft() {
        try {
            drafts.save(problemId, codeArea.getText());
            dirty = false;
            saveHint.setText("草稿已保存 "
                    + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        } catch (IllegalStateException e) {
            saveHint.setText("草稿保存失败");
        }
    }

    /** 离开页面前确认；返回 true 表示可以离开。 */
    public boolean confirmDiscard() {
        if (!dirty) {
            return true;
        }
        ButtonType save = new ButtonType("保存并离开", ButtonBar.ButtonData.OK_DONE);
        ButtonType discard = new ButtonType("放弃修改", ButtonBar.ButtonData.NO);
        ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                "当前代码有未保存的修改。", save, discard, cancel);
        alert.setTitle("未保存的修改");
        alert.setHeaderText("是否保存草稿后离开？");
        Theme.applyToDialog(alert.getDialogPane());
        ButtonType result = alert.showAndWait().orElse(cancel);
        if (result == save) {
            saveDraft();
            return true;
        }
        return result == discard;
    }

    public boolean hasUnsavedChanges() {
        return dirty;
    }

    /** 离开页面时停止自动保存与判题轮询。 */
    public void dispose() {
        autosave.stop();
        stopJudgePolling();
    }

    private static boolean isDuplicate(ClientException e) {
        return e.httpStatus() == 409 || "SUBMIT_DUPLICATE".equals(e.code());
    }

    private static Long existingId(String message) {
        if (message == null) {
            return null;
        }
        Matcher matcher = ID_PATTERN.matcher(message);
        Long last = null;
        while (matcher.find()) {
            last = Long.parseLong(matcher.group(1));
        }
        return last;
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
