package com.pinkcandy.screenwolf;

/**
 * 程序元信息
 *
 * 集中提供名称、标语、作者与系统版本号。
 * <p>管理窗口、托盘、日志与实体描述共用这里的版本；版本命名格式为 YYYY.MM_N，
 * 例如 2026.12_1 表示 2026 年 12 月的第 1 次版本。</p>
 */
public final class AppInfo {
    // 系统版本号，优先取 jar 清单中的实现版本，未打包时回落到当前系统版本
    public static final String VERSION = resolveVersion();

    /**
     * 创建实例
     * 私有构造方法，该类型只承载静态成员
     */
    private AppInfo() {
    }

    /**
     * 读取应用名称
     * 按当前语言返回中文或英文名称
     */
    static String name() {
        return Lang.t("屏幕有狼", "Screen Wolf");
    }

    /**
     * 读取应用标语
     * 显示在管理窗口的品牌区
     */
    static String tagline() {
        return Lang.t("周周制作的桌面宠物程序", "A desktop pet game by pinkcandyzhou");
    }

    /**
     * 读取作者署名
     * 显示在管理窗口底部信息栏
     */
    static String author() {
        return Lang.t("大蓝狗周周", "pinkcandyzhou");
    }

    /**
     * 解析版本号
     * 从包清单读取实现版本，读取不到时返回 development
     */
    private static String resolveVersion() {
        String version = AppInfo.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "development" : version;
    }
}
