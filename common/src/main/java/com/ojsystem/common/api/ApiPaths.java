package com.ojsystem.common.api;

/** 协议路径常量，服务端路由与客户端调用共用。 */
public final class ApiPaths {

    public static final String HEALTH = "/api/health";
    public static final String LOGIN = "/api/auth/login";
    public static final String REGISTER = "/api/auth/register";
    public static final String LOGOUT = "/api/auth/logout";
    public static final String SESSION = "/api/auth/session";
    public static final String EVENTS = "/api/events";
    public static final String SUBMISSIONS = "/api/submissions";
    public static final String SUBMISSION_PREFIX = "/api/submissions/";
    public static final String STUDENT_PROBLEMS = "/api/student/problems";
    public static final String STUDENT_PROBLEMS_PREFIX = "/api/student/problems/";
    public static final String STUDENT_SUBMISSIONS_PREFIX = "/api/student/submissions/";
    public static final String STUDENT_CHECKLIST = "/api/student/checklist";
    public static final String ANALYSIS_SUFFIX = "/analysis";
    public static final String TEACHER_PROBLEMS = "/api/teacher/problems";
    public static final String TEACHER_PROBLEMS_PREFIX = "/api/teacher/problems/";
    public static final String TEACHER_VERSIONS_PREFIX = "/api/teacher/versions/";
    public static final String TEACHER_SUBMISSIONS = "/api/teacher/submissions";
    public static final String TEACHER_SUBMISSIONS_PREFIX = "/api/teacher/submissions/";
    public static final String TEACHER_TALK_QUEUE = "/api/teacher/talk-queue";
    public static final String TEACHER_TALK_QUEUE_PREFIX = "/api/teacher/talk-queue/";
    public static final String TEACHER_ANALYSIS = "/api/teacher/analysis";
    public static final String AI_SUMMARY_SUFFIX = "/ai-summary";

    private ApiPaths() {
    }
}
