package com.pinkcandy.screenwolf.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 数据目录
 *
 * <p>解析并规范化程序的数据目录，优先级从高到低：</p>
 * <ol>
 *   <li>命令行 {@code --data=<path>} 或 {@code --data <path>}</li>
 *   <li>JVM 参数 {@code -Dscreenwolf.data=<path>}</li>
 *   <li>环境变量 {@code SCREENWOLF_DATA}</li>
 *   <li>默认：工作目录下的 {@code data/}</li>
 * </ol>
 *
 * <p>相对路径按工作目录解析，数据目录结构如下：</p>
 * <pre>
 * data/
 * ├── settings.properties
 * ├── entities/        # 实体 jar（宠物、物品等）
 * ├── save/            # 每个实体的存档
 * └── logs/
 * </pre>
 */
public final class DataDirectory {
    // 实体 jar 目录名，宠物与物品等所有实体 jar 都放在这里
    public static final String ENTITIES_DIR = "entities";
    // 覆盖数据目录的 JVM 系统属性名
    public static final String PROPERTY = "screenwolf.data";
    // 覆盖数据目录的环境变量名
    public static final String ENV = "SCREENWOLF_DATA";

    /**
     * 禁止实例化
     * 只提供静态工具方法，外部不能创建对象
     */
    private DataDirectory() {
    }

    /**
     * 解析数据目录
     * 按优先级定位并规范化，只计算路径不创建目录。
     * 命令行、系统属性、环境变量依次检查，都没命中时回落到工作目录下的 data 目录。
     */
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

    /**
     * 准备子目录
     * 建立数据目录及 entities、save、logs 三个标准子目录，已存在时直接通过
     */
    public static void prepare(Path root) throws IOException {
        Files.createDirectories(root);
        Files.createDirectories(root.resolve(ENTITIES_DIR));
        Files.createDirectories(root.resolve("save"));
        Files.createDirectories(root.resolve("logs"));
    }

    /**
     * 规范化路径
     * 把配置值转成绝对且唯一的路径，相对路径基于工作目录
     */
    private static Path normalize(String value) {
        Path path = Path.of(value.trim());
        if (!path.isAbsolute()) {
            path = Path.of(System.getProperty("user.dir")).resolve(path);
        }
        return path.toAbsolutePath().normalize();
    }
}
