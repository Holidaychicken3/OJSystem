package com.ojsystem.server;

import com.ojsystem.common.config.AppConfig;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.ai.AiModelClient;
import com.ojsystem.server.ai.AnalysisService;
import com.ojsystem.server.ai.AnalysisSupervisor;
import com.ojsystem.server.ai.OpenAiCompatibleClient;
import com.ojsystem.server.auth.AuthService;
import com.ojsystem.server.auth.PasswordHasher;
import com.ojsystem.server.auth.SessionStore;
import com.ojsystem.server.dao.AdminDao;
import com.ojsystem.server.dao.AnalysisDao;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.dao.UserDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.DatabaseConfig;
import com.ojsystem.server.db.DriverManagerConnectionProvider;
import com.ojsystem.server.judge.JudgeConfig;
import com.ojsystem.server.judge.SubmissionService;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxFactory;
import com.ojsystem.server.sse.EventHub;
import com.ojsystem.server.sse.SseEndpoint;
import com.ojsystem.server.student.StudentAnalysisService;
import com.ojsystem.server.student.StudentApi;
import com.ojsystem.server.student.StudentChecklistService;
import com.ojsystem.server.student.StudentEventPoller;
import com.ojsystem.server.student.StudentProblemDao;
import com.ojsystem.server.student.StudentProblemService;
import com.ojsystem.server.teacher.DataPipelineService;
import com.ojsystem.server.teacher.ScriptService;
import com.ojsystem.server.teacher.TalkQueueService;
import com.ojsystem.server.teacher.TeacherApi;
import com.ojsystem.server.teacher.TeacherProblemService;
import com.ojsystem.server.teacher.TeacherSubmissionService;
import com.ojsystem.server.teacher.TeachingAnalysisService;
import java.time.Clock;
import java.time.Duration;

/**
 * 服务端运行期依赖。测试可手工构造，生产由 {@link #fromEnvironment()} 从环境变量装配。
 *
 * <p>可配置项：{@code OJS_SESSION_TTL_MINUTES}（默认 480）、
 * {@code OJS_SSE_HEARTBEAT_SECONDS}（默认 10）。</p>
 */
public final class ServerContext {

    private final UserDao userDao;
    private final AdminDao adminDao;
    private final ProblemDao problemDao;
    private final SubmissionDao submissionDao;
    private final SessionStore sessions;
    private final AuthService authService;
    private final SubmissionService submissionService;
    private final EventHub eventHub;
    private final SseEndpoint sseEndpoint;
    private final Duration heartbeatInterval;
    private final JudgeConfig judgeConfig;
    private final Sandbox sandbox;
    private final TeacherApi teacherApi;
    private final StudentApi studentApi;
    private final StudentEventPoller studentEventPoller;
    private final AnalysisDao analysisDao;
    private final AiConfig aiConfig;
    private final AiModelClient aiModelClient;
    private final AnalysisSupervisor analysisSupervisor;

    public ServerContext(ConnectionProvider provider, SessionStore sessions, PasswordHasher hasher,
                         EventHub eventHub, Duration heartbeatInterval, Clock clock) {
        this(provider, sessions, hasher, eventHub, heartbeatInterval, clock,
                JudgeConfig.fromEnvironment());
    }

    public ServerContext(ConnectionProvider provider, SessionStore sessions, PasswordHasher hasher,
                         EventHub eventHub, Duration heartbeatInterval, Clock clock,
                         JudgeConfig judgeConfig) {
        this(provider, sessions, hasher, eventHub, heartbeatInterval, clock, judgeConfig,
                AiConfig.fromEnvironment(), null);
    }

    /**
     * 完整装配；测试可注入 {@link AiConfig} 与 {@link AiModelClient} 替身。
     */
    public ServerContext(ConnectionProvider provider, SessionStore sessions, PasswordHasher hasher,
                         EventHub eventHub, Duration heartbeatInterval, Clock clock,
                         JudgeConfig judgeConfig, AiConfig aiConfig, AiModelClient aiModelClient) {
        this.userDao = new UserDao(provider);
        this.adminDao = new AdminDao(provider);
        this.problemDao = new ProblemDao(provider);
        this.submissionDao = new SubmissionDao(provider);
        this.sessions = sessions;
        this.authService = new AuthService(userDao, adminDao, sessions, hasher);
        this.submissionService = new SubmissionService(submissionDao, problemDao, clock);
        this.eventHub = eventHub;
        this.heartbeatInterval = heartbeatInterval;
        this.judgeConfig = judgeConfig;
        this.aiConfig = aiConfig;
        this.aiModelClient = aiModelClient == null
                ? new OpenAiCompatibleClient(aiConfig) : aiModelClient;
        this.analysisDao = new AnalysisDao(provider);
        this.sseEndpoint = new SseEndpoint(sessions, eventHub, heartbeatInterval, clock);
        this.sandbox = SandboxFactory.create(judgeConfig);
        AnalysisService analysisService = new AnalysisService(submissionDao, problemDao,
                analysisDao, this.aiModelClient, aiConfig);
        this.analysisSupervisor = new AnalysisSupervisor(analysisDao, analysisService, aiConfig);
        TeacherProblemService problemService = new TeacherProblemService(problemDao);
        this.teacherApi = new TeacherApi(problemService,
                new ScriptService(problemDao, sandbox),
                new DataPipelineService(problemDao, sandbox),
                new TeacherSubmissionService(problemDao, submissionDao),
                new TalkQueueService(submissionDao),
                new TeachingAnalysisService(problemDao, submissionDao, analysisDao, aiConfig));
        this.studentApi = new StudentApi(new StudentProblemService(
                new StudentProblemDao(provider)),
                new StudentAnalysisService(submissionDao, analysisDao),
                new StudentChecklistService(submissionDao));
        this.studentEventPoller = new StudentEventPoller(submissionDao, eventHub);
    }

    /** 启动后台组件（判题状态投递器 + AI 分析调度器）；由 ApiServer 在上下文创建后调用。 */
    public void start() {
        studentEventPoller.start();
        analysisSupervisor.start();
    }

    /** 停止后台组件；先停 AI 分析再停事件投递。 */
    public void stop() {
        analysisSupervisor.close();
        studentEventPoller.close();
    }

    public static ServerContext fromEnvironment() {
        Clock clock = Clock.systemUTC();
        ConnectionProvider provider =
                new DriverManagerConnectionProvider(DatabaseConfig.fromEnvironment());
        SessionStore sessions = new SessionStore(
                Duration.ofMinutes(longEnv("OJS_SESSION_TTL_MINUTES", 480)), clock);
        EventHub eventHub = new EventHub(clock);
        return new ServerContext(provider, sessions, new PasswordHasher(), eventHub,
                Duration.ofSeconds(longEnv("OJS_SSE_HEARTBEAT_SECONDS", 10)), clock);
    }

    public UserDao userDao() {
        return userDao;
    }

    public AdminDao adminDao() {
        return adminDao;
    }

    public ProblemDao problemDao() {
        return problemDao;
    }

    public SubmissionDao submissionDao() {
        return submissionDao;
    }

    public SubmissionService submissionService() {
        return submissionService;
    }

    public JudgeConfig judgeConfig() {
        return judgeConfig;
    }

    public SessionStore sessions() {
        return sessions;
    }

    public AuthService authService() {
        return authService;
    }

    public EventHub eventHub() {
        return eventHub;
    }

    public SseEndpoint sseEndpoint() {
        return sseEndpoint;
    }

    public Sandbox sandbox() {
        return sandbox;
    }

    public TeacherApi teacherApi() {
        return teacherApi;
    }

    public StudentApi studentApi() {
        return studentApi;
    }

    public StudentEventPoller studentEventPoller() {
        return studentEventPoller;
    }

    public AnalysisDao analysisDao() {
        return analysisDao;
    }

    public AiConfig aiConfig() {
        return aiConfig;
    }

    public AiModelClient aiModelClient() {
        return aiModelClient;
    }

    public AnalysisSupervisor analysisSupervisor() {
        return analysisSupervisor;
    }

    public Duration heartbeatInterval() {
        return heartbeatInterval;
    }

    private static long longEnv(String name, long defaultValue) {
        String value = AppConfig.get(name, null);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
