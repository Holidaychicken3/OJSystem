package com.ojsystem.server.judge.sandbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 从 JVM GC 日志解析堆使用峰值（近似值）。 */
final class GcLog {

    private static final Pattern USED_BEFORE_GC = Pattern.compile("(\\d+)M->");

    static Integer parsePeakMb(Path gcLog) {
        if (gcLog == null || !Files.isRegularFile(gcLog)) {
            return null;
        }
        try {
            List<String> lines = Files.readAllLines(gcLog, StandardCharsets.UTF_8);
            int peak = 0;
            boolean found = false;
            for (String line : lines) {
                Matcher matcher = USED_BEFORE_GC.matcher(line);
                while (matcher.find()) {
                    int used = Integer.parseInt(matcher.group(1));
                    peak = Math.max(peak, used);
                    found = true;
                }
            }
            // 没有 GC 记录时堆占用很小，返回 0 是有效测量而非“取不到”
            return found ? peak : 0;
        } catch (IOException e) {
            return null;
        }
    }

    private GcLog() {
    }
}
