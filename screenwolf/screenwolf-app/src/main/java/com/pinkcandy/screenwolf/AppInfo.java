package com.pinkcandy.screenwolf;

/**
 * 程序元信息，集中放在一处，供管理页 / 关于页 / 日志使用。
 */
final class AppInfo {
    static final String NAME = "屏幕有狼";
    static final String AUTHOR = "大蓝狗周周";
    static final String VERSION = resolveVersion();
    static final String TAGLINE = "周周的桌面宠物游戏";

    private AppInfo() {
    }

    private static String resolveVersion() {
        String version = AppInfo.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "development" : version;
    }
}
