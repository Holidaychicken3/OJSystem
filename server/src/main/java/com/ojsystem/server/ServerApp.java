package com.ojsystem.server;

import com.ojsystem.common.AppInfo;
import com.ojsystem.common.config.AppConfig;
import com.ojsystem.server.judge.JudgeConfig;
import com.ojsystem.server.judge.JudgeSupervisor;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 服务端启动类。
 *
 * <p>端口优先级：命令行参数 &gt; 系统属性 server.port &gt; 配置项 SERVER_PORT &gt; 默认 8080。</p>
 */
public final class ServerApp {

    private static final Logger log = LoggerFactory.getLogger(ServerApp.class);
    private static final int DEFAULT_PORT = 8080;

    public static void main(String[] args) throws IOException {
        int port = resolvePort(args);
        ApiServer server = ApiServer.start(port);
        JudgeSupervisor supervisor = JudgeSupervisor.startIfEnabled(JudgeConfig.fromEnvironment());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop();
            if (supervisor != null) {
                supervisor.stop();
            }
        }, "server-shutdown"));

        log.info("Config file: {}", AppConfig.loadedFile() == null ? "<none>" : AppConfig.loadedFile());
        log.info("{} v{} ready | pid={}", AppInfo.ARTIFACT, AppInfo.VERSION, ProcessHandle.current().pid());
        awaitTermination();
    }

    private static void awaitTermination() {
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Main thread interrupted, shutting down");
        }
    }

    private static int resolvePort(String[] args) {
        if (args.length > 0) {
            return parsePort(args[0]);
        }
        String fromProperty = System.getProperty("server.port");
        if (fromProperty != null && !fromProperty.isBlank()) {
            return parsePort(fromProperty);
        }
        return parsePort(AppConfig.get("SERVER_PORT", String.valueOf(DEFAULT_PORT)));
    }

    private static int parsePort(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("端口格式不正确：" + raw, e);
        }
    }

    private ServerApp() {
    }
}
