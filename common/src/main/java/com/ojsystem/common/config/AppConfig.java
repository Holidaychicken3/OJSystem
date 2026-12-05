package com.ojsystem.common.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 统一配置读取入口。
 *
 * <p>优先级：JVM 系统属性 &gt; 配置文件 &gt; 环境变量 &gt; 调用方默认值。
 * 配置文件是日常使用的主入口；环境变量仅在没有对应配置项时兜底，便于容器与 CI 注入。</p>
 *
 * <p>配置文件查找顺序：</p>
 * <ol>
 *   <li>{@code -Dojsystem.config=<path>}</li>
 *   <li>环境变量 {@code OJS_CONFIG_FILE}</li>
 *   <li>当前目录及上四级目录下的 {@code ojsystem.properties} 或 {@code config/ojsystem.properties}</li>
 *   <li>{@code ~/.ojsystem/ojsystem.properties}</li>
 * </ol>
 */
public final class AppConfig {

    private static final String CONFIG_PROPERTY = "ojsystem.config";
    private static final String CONFIG_ENV = "OJS_CONFIG_FILE";
    private static final String FILE_NAME = "ojsystem.properties";
    private static final Properties FILE = load();

    private AppConfig() {
    }

    /** 读取配置；未配置时返回 defaultValue。 */
    public static String get(String name, String defaultValue) {
        String value = System.getProperty(name);
        if (isBlank(value)) {
            value = FILE.getProperty(name);
        }
        if (isBlank(value)) {
            value = System.getenv(name);
        }
        return isBlank(value) ? defaultValue : value.trim();
    }

    /** 实际加载的配置文件路径；未找到时为 null。 */
    public static Path loadedFile() {
        return loadedPath;
    }

    private static Path loadedPath;

    private static Properties load() {
        Path path = resolvePath();
        loadedPath = path;
        Properties properties = new Properties();
        if (path == null) {
            return properties;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            System.err.println("[OJSystem] 读取配置文件失败：" + path + "（" + e.getMessage() + "）");
        }
        return properties;
    }

    private static Path resolvePath() {
        String explicit = System.getProperty(CONFIG_PROPERTY);
        if (isBlank(explicit)) {
            explicit = System.getenv(CONFIG_ENV);
        }
        if (!isBlank(explicit)) {
            return Path.of(explicit.trim());
        }

        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int depth = 0; depth <= 4 && dir != null; depth++) {
            Path direct = dir.resolve(FILE_NAME);
            if (Files.isRegularFile(direct)) {
                return direct;
            }
            Path nested = dir.resolve("config").resolve(FILE_NAME);
            if (Files.isRegularFile(nested)) {
                return nested;
            }
            dir = dir.getParent();
        }

        Path home = Path.of(System.getProperty("user.home"), ".ojsystem", FILE_NAME);
        return Files.isRegularFile(home) ? home : null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
