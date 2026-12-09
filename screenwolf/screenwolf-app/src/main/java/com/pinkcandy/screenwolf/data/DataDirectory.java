package com.pinkcandy.screenwolf.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 数据目录解析。
 *
 * <p>优先级从高到低：</p>
 * <ol>
 *   <li>命令行 {@code --data=<path>} 或 {@code --data <path>}</li>
 *   <li>JVM 参数 {@code -Dscreenwolf.data=<path>}</li>
 *   <li>环境变量 {@code SCREENWOLF_DATA}</li>
 *   <li>默认：工作目录下的 {@code data/}</li>
 * </ol>
 *
 * <p>相对路径按工作目录解析。数据目录结构：</p>
 * <pre>
 * data/
 * ├── settings.properties
 * ├── pets/            # 宠物 jar
 * ├── save/            # 每只宠物的存档
 * └── logs/
 * </pre>
 */
public final class DataDirectory {
    public static final String PROPERTY = "screenwolf.data";
    public static final String ENV = "SCREENWOLF_DATA";

    private DataDirectory() {
    }

    /** 解析并规范化数据目录（不创建）。 */
    public static Path resolve(List<String> args) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.equals("--data") && i + 1 < args.size()) {
                return normalize(args.get(i + 1));
            }
            if (arg.startsWith("--data=")) {
                return normalize(arg.substring("--data=".length()));
            }
        }
        String property = System.getProperty(PROPERTY);
        if (property != null && !property.isBlank()) {
            return normalize(property);
        }
        String env = System.getenv(ENV);
        if (env != null && !env.isBlank()) {
            return normalize(env);
        }
        return normalize("data");
    }

    /** 创建标准子目录。 */
    public static void prepare(Path root) throws IOException {
        Files.createDirectories(root);
        Files.createDirectories(root.resolve("pets"));
        Files.createDirectories(root.resolve("save"));
        Files.createDirectories(root.resolve("logs"));
    }

    private static Path normalize(String value) {
        Path path = Path.of(value.trim());
        if (!path.isAbsolute()) {
            path = Path.of(System.getProperty("user.dir")).resolve(path);
        }
        return path.toAbsolutePath().normalize();
    }
}
