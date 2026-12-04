package com.ojsystem.server.testing;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.ai.AiCallException;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.ai.AiModelClient;
import com.ojsystem.server.auth.PasswordHasher;
import com.ojsystem.server.auth.SessionStore;
import com.ojsystem.server.dao.UserDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.judge.JudgeConfig;
import com.ojsystem.server.sse.EventHub;
import java.time.Clock;
import java.time.Duration;

/** 登录与 SSE 测试的公共装配。 */
public final class AuthTestSupport {

    public static final String PASSWORD = "Test@12345";
    public static final int HASH_ITERATIONS = 1_000;

    public static ServerContext context(ConnectionProvider provider) {
        return context(provider, Duration.ofSeconds(10), EventHub.DEFAULT_HISTORY_CAPACITY);
    }

    public static ServerContext context(ConnectionProvider provider, Duration heartbeat,
                                        int historyCapacity) {
        return context(provider, heartbeat, historyCapacity, disabledAiConfig(),
                request -> {
                    throw new AiCallException("AI_DISABLED", "测试默认关闭 AI 调用");
                });
    }

    /** 注入 AI 配置与模型替身；用于分析接口与 worker 测试。 */
    public static ServerContext context(ConnectionProvider provider, AiConfig aiConfig,
                                        AiModelClient aiModelClient) {
        return context(provider, Duration.ofSeconds(10), EventHub.DEFAULT_HISTORY_CAPACITY,
                aiConfig, aiModelClient);
    }

    public static ServerContext context(ConnectionProvider provider, Duration heartbeat,
                                        int historyCapacity, AiConfig aiConfig,
                                        AiModelClient aiModelClient) {
        Clock clock = Clock.systemUTC();
        SessionStore sessions = new SessionStore(Duration.ofMinutes(30), clock);
        EventHub eventHub = new EventHub(clock, historyCapacity, EventHub.DEFAULT_QUEUE_CAPACITY);
        return new ServerContext(provider, sessions, new PasswordHasher(HASH_ITERATIONS),
                eventHub, heartbeat, clock, JudgeConfig.fromEnvironment(), aiConfig, aiModelClient);
    }

    /** 未启用 AI 的测试配置，避免测试机环境变量触发真实模型调用。 */
    public static AiConfig disabledAiConfig() {
        return new AiConfig(false, "", "", "", Duration.ofSeconds(1), 0, 1, 60_000, 50);
    }

    public static User createUser(ConnectionProvider provider, String account, Role role,
                                  String className, boolean enabled) {
        return new UserDao(provider).insert(new User(null, account, "测试-" + account,
                new PasswordHasher(HASH_ITERATIONS).hash(PASSWORD.toCharArray()),
                role, className, enabled, null, null));
    }

    private AuthTestSupport() {
    }
}
