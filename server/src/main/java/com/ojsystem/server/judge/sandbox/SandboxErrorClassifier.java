package com.ojsystem.server.judge.sandbox;

/** 进程/容器两种后端共用的错误分类规则。 */
final class SandboxErrorClassifier {

    private SandboxErrorClassifier() {
    }

    /** fork / pthread_create 失败（容器 pids 限额或宿主进程限额）。 */
    static boolean processLimitExceeded(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("Resource temporarily unavailable")
                || text.contains("error=11")
                || text.contains("unable to create native thread")
                || text.contains("fork: retry");
    }

    static String classifyRuntimeError(String stderr) {
        if (stderr == null || stderr.isBlank()) {
            return "NON_ZERO_EXIT";
        }
        if (stderr.contains("Main method not found")
                || stderr.contains("Could not find or load main class")
                || stderr.contains("找不到主方法")
                || stderr.contains("主方法")
                || stderr.contains("main 方法")
                || stderr.contains("main方法")
                || stderr.contains("找不到或无法加载主类")) {
            return "NO_MAIN";
        }
        if (stderr.contains("java.lang.OutOfMemoryError")) {
            return "JVM_OOM";
        }
        if (stderr.contains("Network is unreachable")
                || stderr.contains("Connection timed out")
                || stderr.contains("Connect timed out")
                || stderr.contains("Connection refused")
                || stderr.contains("NoRouteToHost")
                || stderr.contains("SocketException")
                || stderr.contains("UnknownHostException")) {
            return "NETWORK_BLOCKED";
        }
        return "NON_ZERO_EXIT";
    }
}
