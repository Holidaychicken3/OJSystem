package com.ojsystem.server.judge.sandbox;

import com.ojsystem.server.judge.JudgeConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 按 {@code OJS_JUDGE_BACKEND} 选择沙箱后端；容器方案不可用时可通过配置回退到进程方案。 */
public final class SandboxFactory {

    private static final Logger log = LoggerFactory.getLogger(SandboxFactory.class);

    private SandboxFactory() {
    }

    public static Sandbox create(JudgeConfig config) {
        SandboxReadiness readiness = new SandboxReadiness(config);
        return create(config, readiness);
    }

    public static Sandbox create(JudgeConfig config, SandboxReadiness readiness) {
        if (config.containerBackend()) {
            log.info("Sandbox backend selected | backend=container | image={}", config.containerImage());
            return new ContainerSandbox(config, readiness);
        }
        log.info("Sandbox backend selected | backend=process");
        return new ProcessSandbox(config, readiness);
    }
}
