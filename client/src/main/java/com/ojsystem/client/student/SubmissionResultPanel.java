package com.ojsystem.client.student;

import com.ojsystem.client.net.ClientException;
import com.ojsystem.client.ui.AnalysisText;
import com.ojsystem.client.ui.StatusBadge;
import com.ojsystem.client.ui.StatusText;
import com.ojsystem.client.ui.Theme;
import com.ojsystem.client.ui.Toast;
import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.api.SubmissionResultResponse;
import java.util.List;
import java.util.concurrent.Executor;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** P-04 判题结果面板：总体状态、用例胶囊、编译诊断与按需 AI 分析（S7）。 */
public final class SubmissionResultPanel extends VBox {

    private static final long POLL_TIMEOUT_MS = 90_000;

    private final HBox header = new HBox(10);
    private final FlowPane cases = new FlowPane(6, 6);
    private final Label hint = new Label();
    private final TextArea diagnostics = new TextArea();
    private final Button refreshButton = new Button("刷新");
    private final Button aiButton = new Button("查看 AI 分析");
    private final VBox aiSection = new VBox(8);
    private final Label aiTitle = new Label("AI 分析");
    private final Label aiHint = new Label();
    private final VBox aiContent = new VBox(8);
    private final VBox aiBody = new VBox(8, aiHint, aiContent);
    private final ScrollPane aiScroll = new ScrollPane(aiBody);

    private final StudentApiClient api;
    private final Executor executor;
    private long submissionId;
    private long analysisSubmissionId;
    private Timeline pollTimeline;
    private long pollStartedAt;
    private Runnable onRefresh;

    public SubmissionResultPanel() {
        this(null, null);
    }

    public SubmissionResultPanel(StudentApiClient api, Executor executor) {
        super(10);
        this.api = api;
        this.executor = executor;
        setPadding(new Insets(14));
        setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 10;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 10;");
        header.setAlignment(Pos.CENTER_LEFT);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        refreshButton.setStyle("-fx-background-color: transparent; -fx-text-fill: "
                + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        refreshButton.setVisible(false);
        refreshButton.setManaged(false);
        refreshButton.setOnAction(event -> {
            if (onRefresh != null) {
                onRefresh.run();
            }
        });
        aiButton.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-border-color: " + Theme.PRIMARY
                + "; -fx-text-fill: " + Theme.PRIMARY + "; -fx-background-radius: 6;"
                + " -fx-border-radius: 6;");
        aiButton.setVisible(false);
        aiButton.setManaged(false);
        aiButton.setOnAction(event -> startAnalysis());
        header.getChildren().addAll(new Label("判题结果"), spacer, refreshButton, aiButton);

        hint.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        hint.setWrapText(true);

        diagnostics.setEditable(false);
        diagnostics.setPrefRowCount(6);
        diagnostics.setStyle("-fx-font-family: " + Theme.FONT_CODE + "; -fx-font-size: 12px;");
        diagnostics.setVisible(false);
        diagnostics.setManaged(false);

        aiHint.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        aiHint.setWrapText(true);
        aiSection.setPadding(new Insets(10));
        aiSection.setStyle("-fx-background-color: " + Theme.BACKGROUND + ";"
                + " -fx-background-radius: 8;");
        aiScroll.setFitToWidth(true);
        aiScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        aiScroll.setMinHeight(0);
        aiScroll.setMaxHeight(280);
        aiScroll.prefHeightProperty().bind(javafx.beans.binding.Bindings.min(280.0,
                aiBody.prefHeightProperty().add(4)));
        aiScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");
        aiSection.getChildren().addAll(aiTitle, aiScroll);
        aiSection.setVisible(false);
        aiSection.setManaged(false);

        ScrollPane caseScroll = new ScrollPane(cases);
        caseScroll.setFitToWidth(true);
        caseScroll.setPrefHeight(64);
        caseScroll.setMaxHeight(96);
        caseScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        getChildren().addAll(header, hint, caseScroll, diagnostics, aiSection);
        showIdle();
    }

    /** 嵌入外层滚动容器时直接展开 AI 内容，避免嵌套滚动吞掉滚轮事件。 */
    public void setEmbeddedInScroll(boolean embedded) {
        if (embedded) {
            aiScroll.setContent(null);
            aiSection.getChildren().setAll(aiTitle, aiBody);
            return;
        }
        aiSection.getChildren().setAll(aiTitle, aiScroll);
        aiScroll.setContent(aiBody);
        aiScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        aiScroll.setMaxHeight(280);
        aiScroll.prefHeightProperty().unbind();
        aiScroll.prefHeightProperty().bind(javafx.beans.binding.Bindings.min(280.0,
                aiBody.prefHeightProperty().add(4)));
    }

    /** 设置手动刷新回调；只读面板不设置。 */
    public void setOnRefresh(Runnable onRefresh) {
        this.onRefresh = onRefresh;
        updateRefreshVisibility();
    }

    private void updateRefreshVisibility() {
        boolean visible = onRefresh != null && submissionId > 0;
        refreshButton.setVisible(visible);
        refreshButton.setManaged(visible);
    }

    /** 尚未提交时的初始状态。 */
    private void showIdle() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().setAll(new Label("判题结果"), spacer, refreshButton, aiButton);
        refreshButton.setVisible(false);
        refreshButton.setManaged(false);
        aiButton.setVisible(false);
        aiButton.setManaged(false);
        hint.setText("尚未提交，提交后可在此查看判题结果");
        cases.setVisible(false);
        cases.setManaged(false);
        diagnostics.setVisible(false);
        diagnostics.setManaged(false);
        hideAnalysis();
    }

    /** 提交成功后先展示排队中。 */
    public void showPlaceholder(long submissionId) {
        switchSubmission(submissionId);
        hint.setText("提交编号 " + submissionId + "，正在等待判题…");
        showStatus("QUEUED", submissionId);
    }

    /** 收到 SSE 或轮询结果前更新状态文案。 */
    public void showStatus(String status, long submissionId) {
        switchSubmission(submissionId);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().setAll(new Label("判题结果"),
                new StatusBadge(status), spacer, refreshButton, aiButton);
        updateRefreshVisibility();
        aiButton.setVisible(false);
        aiButton.setManaged(false);
        if (StatusText.isJudging(status)) {
            hint.setText("判题中…提交编号 " + submissionId);
        } else if ("SYSTEM_ERROR".equals(status)) {
            hint.setText("服务异常，请联系管理员。提交编号 " + submissionId);
        } else {
            hint.setText("提交编号 " + submissionId);
        }
        if (!StatusText.isTerminal(status)) {
            diagnostics.setVisible(false);
            diagnostics.setManaged(false);
        }
    }

    public void showResult(SubmissionResultResponse result) {
        if (result == null) {
            return;
        }
        switchSubmission(result.submissionId());
        String status = result.status();
        Label title = new Label("判题结果");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        header.getChildren().setAll(title, new StatusBadge(status), spacer,
                metrics(result), refreshButton, aiButton);
        updateRefreshVisibility();

        boolean compileError = "COMPILE_ERROR".equals(status);
        boolean canAnalyse = api != null && executor != null
                && StatusText.supportsAiEntry(status);
        aiButton.setVisible(canAnalyse);
        aiButton.setManaged(canAnalyse);

        cases.getChildren().clear();
        if (!compileError && result.cases() != null) {
            for (SubmissionResultResponse.CaseView item : result.cases()) {
                cases.getChildren().add(casePill(item));
            }
        }
        cases.setVisible(!compileError);
        cases.setManaged(!compileError);

        if ("SYSTEM_ERROR".equals(status)) {
            hint.setText("服务异常，请联系管理员。提交编号 " + submissionId
                    + "；这不是你的代码问题。");
        } else if ("ACCEPTED".equals(status)) {
            hint.setText("已通过全部用例。提交编号 " + submissionId);
        } else {
            hint.setText("提交编号 " + submissionId);
        }

        if (compileError && result.compileMessage() != null
                && !result.compileMessage().isBlank()) {
            List<String> lines = result.compileMessage().lines().limit(50).toList();
            diagnostics.setText(String.join("\n", lines));
            diagnostics.setVisible(true);
            diagnostics.setManaged(true);
        } else {
            diagnostics.setVisible(false);
            diagnostics.setManaged(false);
        }
    }

    public void showError(String message) {
        showStatus("SYSTEM_ERROR", submissionId);
        hint.setText(message);
    }

    public long submissionId() {
        return submissionId;
    }

    /** 历史页只读展示（无 AI 入口）。 */
    public static SubmissionResultPanel readOnly(SubmissionResultResponse result) {
        return readOnly(result, null, null);
    }

    /** 历史页只读展示，可携带客户端以便按需分析。 */
    public static SubmissionResultPanel readOnly(SubmissionResultResponse result,
                                                 StudentApiClient api, Executor executor) {
        SubmissionResultPanel panel = new SubmissionResultPanel(api, executor);
        panel.showResult(result);
        return panel;
    }

    private void switchSubmission(long id) {
        submissionId = id;
        if (analysisSubmissionId != id) {
            analysisSubmissionId = id;
            hideAnalysis();
        }
    }

    private void hideAnalysis() {
        stopPolling();
        aiHint.setText("");
        aiContent.getChildren().clear();
        aiSection.setVisible(false);
        aiSection.setManaged(false);
        aiButton.setDisable(false);
        aiButton.setText("查看 AI 分析");
    }

    private void startAnalysis() {
        if (api == null || executor == null || submissionId <= 0) {
            return;
        }
        long id = submissionId;
        aiButton.setDisable(true);
        aiButton.setText("分析中…");
        aiSection.setVisible(true);
        aiSection.setManaged(true);
        aiHint.setText("正在提交分析请求…");
        aiContent.getChildren().clear();
        executor.execute(() -> {
            try {
                AnalysisTaskView view = api.requestAnalysis(id);
                Platform.runLater(() -> handle(view, id));
            } catch (ClientException e) {
                Platform.runLater(() -> failAnalysis(StudentApiClient.describe(e)));
            }
        });
    }

    private void handle(AnalysisTaskView view, long id) {
        if (view == null || id != submissionId) {
            return;
        }
        String status = view.status();
        if (List.of("SUCCEEDED", "FAILED", "TIMEOUT").contains(status)) {
            stopPolling();
            aiButton.setDisable(false);
            aiButton.setText("查看 AI 分析");
            if (view.result() != null) {
                renderResult(view.result());
            } else {
                failAnalysis(AnalysisText.failure(view.errorCode()));
            }
            return;
        }
        aiHint.setText("PENDING".equals(status) ? "分析排队中…" : "AI 正在分析，请稍候…");
        ensurePolling(id);
    }

    private void ensurePolling(long id) {
        if (pollTimeline != null) {
            return;
        }
        pollStartedAt = System.currentTimeMillis();
        pollTimeline = new Timeline(new KeyFrame(Duration.seconds(1), event -> pollOnce(id)));
        pollTimeline.setCycleCount(Timeline.INDEFINITE);
        pollTimeline.play();
    }

    private void pollOnce(long id) {
        if (System.currentTimeMillis() - pollStartedAt > POLL_TIMEOUT_MS) {
            failAnalysis("分析超时，可稍后重试");
            return;
        }
        executor.execute(() -> {
            try {
                AnalysisTaskView view = api.analysis(id);
                Platform.runLater(() -> handle(view, id));
            } catch (ClientException e) {
                Platform.runLater(() -> failAnalysis(StudentApiClient.describe(e)));
            }
        });
    }

    private void failAnalysis(String message) {
        stopPolling();
        aiSection.setVisible(true);
        aiSection.setManaged(true);
        aiHint.setText(message);
        aiContent.getChildren().clear();
        aiButton.setDisable(false);
        aiButton.setText("查看 AI 分析");
    }

    private void stopPolling() {
        if (pollTimeline != null) {
            pollTimeline.stop();
            pollTimeline = null;
        }
    }

    private void renderResult(AnalysisResultView result) {
        aiContent.getChildren().clear();
        aiSection.setVisible(true);
        aiSection.setManaged(true);
        if (!"OK".equals(result.parseStatus())) {
            if (result.rawText() != null && !result.rawText().isBlank()) {
                aiHint.setText("结果为纯文本，仅供参考");
                TextArea raw = new TextArea(result.rawText());
                raw.setEditable(false);
                raw.setWrapText(true);
                raw.setPrefRowCount(8);
                raw.setStyle("-fx-font-family: " + Theme.FONT_CODE + "; -fx-font-size: 12px;");
                aiContent.getChildren().add(raw);
            } else {
                aiHint.setText(AnalysisText.failure(result.errorCode()));
            }
            return;
        }
        if (result.summary() != null && !result.summary().isBlank()) {
            aiHint.setText(result.summary());
        } else {
            aiHint.setText("分析完成");
        }
        if (result.defects() == null || result.defects().isEmpty()) {
            aiContent.getChildren().add(new Label("未发现明确缺陷"));
            return;
        }
        for (AnalysisDefectView defect : result.defects()) {
            aiContent.getChildren().add(defectCard(defect));
        }
        if (result.truncatedFields() != null && !result.truncatedFields().isEmpty()) {
            Label truncated = new Label("部分内容过长已截断");
            truncated.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
            aiContent.getChildren().add(truncated);
        }
    }

    private VBox defectCard(AnalysisDefectView defect) {
        String position = defect.endLine() > defect.startLine()
                ? "第 " + defect.startLine() + "–" + defect.endLine() + " 行"
                : "第 " + defect.startLine() + " 行";
        Label title = new Label(AnalysisText.type(defect.type()) + " · " + position);
        title.setStyle("-fx-font-weight: bold; -fx-text-fill: " + Theme.TEXT_PRIMARY + ";");
        Label reason = new Label("可能原因：" + nullToEmpty(defect.reason()));
        reason.setWrapText(true);
        Label suggestion = new Label("修改建议：" + nullToEmpty(defect.suggestion()));
        suggestion.setWrapText(true);
        VBox card = new VBox(4, title, reason, suggestion);
        card.setPadding(new Insets(8));
        card.setStyle("-fx-background-color: " + Theme.SURFACE + "; -fx-background-radius: 6;"
                + " -fx-border-color: " + Theme.BORDER + "; -fx-border-radius: 6;");
        if (defect.snippet() != null && !defect.snippet().isBlank()) {
            TextArea snippet = new TextArea(defect.snippet());
            snippet.setEditable(false);
            snippet.setWrapText(false);
            snippet.setPrefRowCount(Math.min(5, defect.snippet().split("\n", -1).length));
            snippet.setStyle("-fx-font-family: " + Theme.FONT_CODE + "; -fx-font-size: 12px;");
            card.getChildren().add(snippet);
        }
        return card;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static Label metrics(SubmissionResultResponse result) {
        StringBuilder text = new StringBuilder();
        if (result.elapsedMs() != null) {
            text.append(result.elapsedMs()).append(" ms");
        }
        if (result.heapPeakMb() != null) {
            text.append("  ·  堆 ").append(result.heapPeakMb()).append(" MB");
        }
        if (result.rssPeakMb() != null) {
            text.append("  ·  RSS ").append(result.rssPeakMb()).append(" MB");
        }
        Label label = new Label(text.toString());
        label.setStyle("-fx-text-fill: " + Theme.TEXT_SECONDARY + "; -fx-font-size: 12px;");
        return label;
    }

    private static Label casePill(SubmissionResultResponse.CaseView item) {
        boolean passed = "PASSED".equals(item.status());
        Label pill = new Label("用例 " + item.caseNo() + (passed ? " ✓" : " ✗"));
        String color = passed ? Theme.SUCCESS : Theme.DANGER;
        pill.setStyle("-fx-background-color: " + color + "1A; -fx-text-fill: " + color + ";"
                + " -fx-background-radius: 11; -fx-padding: 2 8; -fx-font-size: 12px;");
        StringBuilder tooltip = new StringBuilder(StatusText.text(item.status()));
        tooltip.append(" · ").append(item.elapsedMs()).append(" ms");
        if (item.heapPeakMb() != null) {
            tooltip.append(" · 堆 ").append(item.heapPeakMb()).append(" MB");
        }
        if (item.rssPeakMb() != null) {
            tooltip.append(" · RSS ").append(item.rssPeakMb()).append(" MB");
        }
        pill.setTooltip(new Tooltip(tooltip.toString()));
        return pill;
    }
}
