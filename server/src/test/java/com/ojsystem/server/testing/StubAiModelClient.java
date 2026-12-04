package com.ojsystem.server.testing;

import com.ojsystem.server.ai.AiCallException;
import com.ojsystem.server.ai.AiModelClient;
import com.ojsystem.server.ai.AnalysisCompletion;
import com.ojsystem.server.ai.AnalysisRequest;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** 可编程模型替身：记录调用次数、支持延迟/失败切换，供分析 IT 使用。 */
public final class StubAiModelClient implements AiModelClient {

    private final AtomicInteger calls = new AtomicInteger();
    private volatile Supplier<String> response = () -> AnalysisSamples.OK_JSON;
    private volatile RuntimeException failure;
    private volatile long delayMs;

    @Override
    public AnalysisCompletion complete(AnalysisRequest request) {
        calls.incrementAndGet();
        if (delayMs > 0) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiCallException("AI_UNAVAILABLE", "测试中断");
            }
        }
        RuntimeException current = failure;
        if (current != null) {
            throw current;
        }
        return new AnalysisCompletion(response.get(), "stub-model", delayMs);
    }

    public StubAiModelClient respondWith(String json) {
        this.response = () -> json;
        this.failure = null;
        return this;
    }

    public StubAiModelClient respondWith(Supplier<String> supplier) {
        this.response = supplier;
        this.failure = null;
        return this;
    }

    public StubAiModelClient failWith(RuntimeException exception) {
        this.failure = exception;
        return this;
    }

    public StubAiModelClient delay(long millis) {
        this.delayMs = millis;
        return this;
    }

    public int calls() {
        return calls.get();
    }

    public void resetCalls() {
        calls.set(0);
    }

    /** 测试样例：固定返回一个可解析的结构。 */
    public static final class AnalysisSamples {
        public static final String OK_JSON = """
                {"summary":"空指针风险","defects":[{"type":"NULL_POINTER",\
                "startLine":2,"endLine":3,"reason":"未判断数组元素是否为 null",\
                "suggestion":"先检查元素是否为 null","snippet":"if (a[i] == null) return;"}]}
                """;

        private AnalysisSamples() {
        }
    }
}
