package com.ojsystem.server.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.json.Json;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 模型结构化输出解析与校验（FR-A-05、S7 §6.2）。
 */
public final class AnalysisResultParser {

    public static final int MAX_FIELD_CHARS = 2000;
    public static final int MAX_RAW_CHARS = 20_000;
    private static final int MAX_SNIPPET_LINES = 5;

    private static final Set<String> TYPES = Set.of(
            "COMPILE_ERROR", "SYNTAX", "NULL_POINTER", "INDEX_OUT_OF_BOUNDS", "ARITHMETIC",
            "FORMAT", "BOUNDARY", "COMPLEXITY", "MEMORY", "LOGIC", "UNKNOWN");

    public AnalysisResultView parse(String rawText, int codeLineCount) {
        String raw = rawText == null ? "" : rawText;
        long generatedAt = Instant.now().toEpochMilli();
        try {
            JsonNode root = Json.mapper().readTree(stripFence(raw));
            if (root == null || !root.isObject()) {
                return failed(raw, generatedAt);
            }
            JsonNode defectNodes = root.get("defects");
            if (defectNodes == null || !defectNodes.isArray()) {
                return failed(raw, generatedAt);
            }
            List<String> truncatedFields = new ArrayList<>();
            String summary = truncateText(text(root.get("summary")), "summary", truncatedFields);
            List<AnalysisDefectView> defects = new ArrayList<>();
            boolean lineAdjusted = false;
            for (int i = 0; i < defectNodes.size(); i++) {
                JsonNode node = defectNodes.get(i);
                if (node == null || !node.isObject()) {
                    return failed(raw, generatedAt);
                }
                String type = text(node.get("type"));
                if (type == null || type.isBlank()) {
                    return failed(raw, generatedAt);
                }
                if (!TYPES.contains(type)) {
                    type = "UNKNOWN";
                }
                JsonNode startNode = node.get("startLine");
                JsonNode endNode = node.get("endLine");
                if (!isInteger(startNode) || !isInteger(endNode)) {
                    return failed(raw, generatedAt);
                }
                int start = startNode.asInt();
                int end = endNode.asInt();
                int clampedStart = clampLine(start, codeLineCount);
                int clampedEnd = clampLine(end, codeLineCount);
                if (clampedStart != start || clampedEnd != end) {
                    lineAdjusted = true;
                }
                if (clampedStart > clampedEnd) {
                    int swap = clampedStart;
                    clampedStart = clampedEnd;
                    clampedEnd = swap;
                    lineAdjusted = true;
                }
                String prefix = "defects[" + i + "].";
                String reason = truncateText(text(node.get("reason")), prefix + "reason",
                        truncatedFields);
                String suggestion = truncateText(text(node.get("suggestion")),
                        prefix + "suggestion", truncatedFields);
                if (isBlank(reason) && isBlank(suggestion)) {
                    return failed(raw, generatedAt);
                }
                String snippet = truncateSnippet(truncateText(text(node.get("snippet")),
                        prefix + "snippet", truncatedFields));
                defects.add(new AnalysisDefectView(type, clampedStart, clampedEnd,
                        nullToEmpty(reason), nullToEmpty(suggestion), snippet));
            }
            return new AnalysisResultView("OK", nullToEmpty(summary), defects, truncatedFields,
                    lineAdjusted, null, null, null, generatedAt);
        } catch (Exception e) {
            return failed(raw, generatedAt);
        }
    }

    public AnalysisResultView failureEnvelope(String errorCode, String message) {
        return new AnalysisResultView("FAILED", null, List.of(), List.of(), false, null,
                errorCode, message, Instant.now().toEpochMilli());
    }

    private static AnalysisResultView failed(String raw, long generatedAt) {
        String rawText = raw.length() > MAX_RAW_CHARS ? raw.substring(0, MAX_RAW_CHARS) : raw;
        return new AnalysisResultView("FAILED", null, List.of(), List.of(), false, rawText,
                "PARSE_FAILED", "模型输出不是有效的分析 JSON", generatedAt);
    }

    private static String stripFence(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            text = firstNewline < 0 ? "" : text.substring(firstNewline + 1);
            if (text.endsWith("```")) {
                text = text.substring(0, text.length() - 3);
            }
        }
        return text.trim();
    }

    private static boolean isInteger(JsonNode node) {
        return node != null && node.isIntegralNumber() && node.canConvertToInt();
    }

    private static int clampLine(int line, int codeLineCount) {
        int max = Math.max(codeLineCount, 1);
        return Math.min(Math.max(line, 1), max);
    }

    private static String truncateText(String value, String field, List<String> truncatedFields) {
        if (value == null) {
            return null;
        }
        if (value.length() <= MAX_FIELD_CHARS) {
            return value;
        }
        truncatedFields.add(field);
        return value.substring(0, MAX_FIELD_CHARS);
    }

    private static String truncateSnippet(String snippet) {
        if (snippet == null) {
            return null;
        }
        String[] lines = snippet.split("\n", -1);
        if (lines.length <= MAX_SNIPPET_LINES) {
            return snippet;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < MAX_SNIPPET_LINES; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines[i]);
        }
        return builder.toString();
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isTextual()) {
            return node.asText();
        }
        return node.asText();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
