package com.pinkcandy.screenwolf.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 数据目录
 *
 * <p>解析并规范化程序数据目录，优先级依次为命令行、JVM 参数、环境变量与默认目录。</p>
 * <p>开发环境默认使用工作目录下的 data；jpackage 打包后的程序优先使用程序目录旁的 data，
 * 该目录不可写时改用用户目录下的可写数据目录。</p>
 */
public final class DataDirectory {
    // 实体 jar 目录名，宠物与物品等所有实体 jar 都放在这里
    public static final String ENTITIES_DIR = "entities";
    // 覆盖数据目录的 JVM 系统属性名
    public static final String PROPERTY = "screenwolf.data";
    // 覆盖数据目录的环境变量名
    public static final String ENV = "SCREENWOLF_DATA";
    // jpackage 启动器注入的系统属性名，存在即表示程序由打包后的启动器运行
    private static final String LAUNCHER_PROPERTY = "jpackage.app-path";
    // 打包后的程序在用户目录下使用的数据文件夹名
    private static final String PACKAGED_FOLDER = "ScreenWolf";

    /**
     * 禁止实例化
     * 只提供静态工具方法，外部不能创建对象
     */
    private DataDirectory() {
    }

    /**
     * 解析数据目录
     * 按优先级定位并规范化，只计算路径不创建目录。
     * 命令行、系统属性、环境变量依次检查，都没命中时，打包后的程序使用程序目录旁或用户目录下
     * 可写的 data 目录，开发环境回落到工作目录下的 data 目录。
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
        // 打包后的程序可能被放进只读目录，或被资源管理器、开始菜单以任意工作目录启动，
        // 写相对路径 data 会创建失败导致实体无法加载，因此不再依赖启动时的工作目录
        String launcher = System.getProperty(LAUNCHER_PROPERTY);
        if (launcher != null && !launcher.isBlank()) {
            return packagedDefault(launcher);
        }
        return normalize("data");
    }

    /**
     * 打包程序的默认数据目录
     * 程序目录可写时放在程序旁的 data 目录，整个程序文件夹可以直接拷贝迁移；
     * 程序目录只读时 Windows 改用 LOCALAPPDATA 或 APPDATA，Linux 改用 XDG_DATA_HOME 或 ~/.local/share，
     * 其它情况回落到用户主目录下的隐藏目录
     */
    private static Path packagedDefault(String launcher) {
        try {
            Path appHome = Path.of(launcher).toAbsolutePath().normalize().getParent();
            if (appHome != null) {
                Path portable = appHome.resolve("data");
                boolean usable = !Files.exists(portable) || Files.isDirectory(portable);
                Path probeDirectory = Files.isDirectory(portable) ? portable : appHome;
                if (usable && isWritableDirectory(probeDirectory)) {
                    return portable;
                }
            }
        } catch (RuntimeException ignored) {
            // 启动器路径异常时直接回落到用户目录
        }
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (os.contains("win")) {
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null && !localAppData.isBlank()) {
                return normalize(Path.of(localAppData, PACKAGED_FOLDER, "data").toString());
            }
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return normalize(Path.of(appData, PACKAGED_FOLDER, "data").toString());
            }
        } else if (os.contains("mac")) {
            String home = System.getProperty("user.home");
            if (home != null && !home.isBlank()) {
                return normalize(Path.of(home, "Library", "Application Support", PACKAGED_FOLDER, "data").toString());
            }
        } else {
            // Linux 等 XDG 桌面优先使用 XDG_DATA_HOME，其次 ~/.local/share
            String xdgDataHome = System.getenv("XDG_DATA_HOME");
            if (xdgDataHome != null && !xdgDataHome.isBlank()) {
                return normalize(Path.of(xdgDataHome, PACKAGED_FOLDER, "data").toString());
            }
            String home = System.getProperty("user.home");
            if (home != null && !home.isBlank()) {
                return normalize(Path.of(home, ".local", "share", PACKAGED_FOLDER, "data").toString());
            }
        }
        return normalize(Path.of(System.getProperty("user.home"), "." + PACKAGED_FOLDER, "data").toString());
    }

    /**
     * 判断目录是否可写
     * 在目录中创建并删除一个临时探测文件，能完成就说明当前进程有写入权限
     */
    private static boolean isWritableDirectory(Path directory) {
        try {
            Path probe = Files.createTempFile(directory, ".screenwolf-write-", ".tmp");
            Files.deleteIfExists(probe);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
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
