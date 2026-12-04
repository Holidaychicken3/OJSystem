package com.ojsystem.server.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.AnalysisResultView;
import org.junit.jupiter.api.Test;

/** FR-A-05 / S7 §6.2：结构化输出解析、校验与降级。 */
class AnalysisResultParserTest {

    private final AnalysisResultParser parser = new AnalysisResultParser();

    @Test
    void parsesValidJsonAndDefectFields() {
        AnalysisResultView result = parser.parse("""
                {"summary":"有风险","defects":[{"type":"NULL_POINTER","startLine":2,"endLine":3,\
                "reason":"未判空","suggestion":"加判空","snippet":"if (x == null) return;"}]}
                """, 10);

        assertEquals("OK", result.parseStatus());
        assertEquals("有风险", result.summary());
        assertEquals(1, result.defects().size());
        assertEquals("NULL_POINTER", result.defects().get(0).type());
        assertEquals(2, result.defects().get(0).startLine());
        assertFalse(result.lineAdjusted());
    }

    @Test
    void stripsMarkdownFence() {
        AnalysisResultView result = parser.parse("""
                ```json
                {"summary":"ok","defects":[]}
                ```
                """, 3);

        assertEquals("OK", result.parseStatus());
        assertTrue(result.defects().isEmpty());
    }

    @Test
    void nonJsonFallsBackToRawText() {
        AnalysisResultView result = parser.parse("这不是 JSON", 3);

        assertEquals("FAILED", result.parseStatus());
        assertEquals("PARSE_FAILED", result.errorCode());
        assertEquals("这不是 JSON", result.rawText());
    }

    @Test
    void missingDefectsFails() {
        assertEquals("FAILED", parser.parse("{\"summary\":\"ok\"}", 3).parseStatus());
    }

    @Test
    void unknownTypeMapsToUnknownAndMissingTypeFails() {
        assertEquals("UNKNOWN", parser.parse("""
                {"summary":"","defects":[{"type":"WHATEVER","startLine":1,"endLine":1,\
                "reason":"r","suggestion":"s"}]}
                """, 3).defects().get(0).type());

        assertEquals("FAILED", parser.parse("""
                {"summary":"","defects":[{"startLine":1,"endLine":1,"reason":"r","suggestion":"s"}]}
                """, 3).parseStatus());
    }

    @Test
    void stringLineNumberFails() {
        assertEquals("FAILED", parser.parse("""
                {"summary":"","defects":[{"type":"LOGIC","startLine":"1","endLine":1,\
                "reason":"r","suggestion":"s"}]}
                """, 3).parseStatus());
    }

    @Test
    void clampsAndSwapsLineNumbers() {
        AnalysisResultView result = parser.parse("""
                {"summary":"","defects":[{"type":"LOGIC","startLine":9,"endLine":2,\
                "reason":"r","suggestion":"s"}]}
                """, 4);

        assertEquals(2, result.defects().get(0).startLine());
        assertEquals(4, result.defects().get(0).endLine());
        assertTrue(result.lineAdjusted());
    }

    @Test
    void truncatesLongFieldsAndSnippet() {
        String longText = "x".repeat(2100);
        AnalysisResultView result = parser.parse("""
                {"summary":"%s","defects":[{"type":"LOGIC","startLine":1,"endLine":1,\
                "reason":"%s","suggestion":"s","snippet":"1\\n2\\n3\\n4\\n5\\n6"}]}
                """.formatted("s".repeat(2100), longText), 2);

        assertEquals("OK", result.parseStatus());
        assertEquals(AnalysisResultParser.MAX_FIELD_CHARS, result.summary().length());
        assertTrue(result.truncatedFields().contains("summary"));
        assertTrue(result.truncatedFields().contains("defects[0].reason"));
        assertEquals(5, result.defects().get(0).snippet().split("\n", -1).length);
    }

    @Test
    void emptyReasonAndSuggestionFails() {
        assertEquals("FAILED", parser.parse("""
                {"summary":"","defects":[{"type":"LOGIC","startLine":1,"endLine":1,\
                "reason":"","suggestion":""}]}
                """, 3).parseStatus());
    }

    @Test
    void failureEnvelopeHasErrorCode() {
        AnalysisResultView envelope = parser.failureEnvelope("AI_TIMEOUT", "超时");
        assertNotNull(envelope.errorCode());
        assertEquals("FAILED", envelope.parseStatus());
    }
}
