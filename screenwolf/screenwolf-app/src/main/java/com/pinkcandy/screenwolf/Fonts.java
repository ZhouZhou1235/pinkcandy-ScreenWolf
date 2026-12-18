package com.pinkcandy.screenwolf;

import javafx.scene.text.Font;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 字体工具
 *
 * <p>按当前系统实际安装的字体选择界面字体与等宽字体，避免 Windows 专有字体在 Linux 上缺失。</p>
 */
public final class Fonts {
    // 界面字体候选，按优先级排列；Windows 与常见 Linux 桌面的中文字体都在其中
    private static final List<String> UI_CANDIDATES = List.of(
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "Noto Sans CJK SC",
        "Noto Sans SC",
        "Source Han Sans SC",
        "WenQuanYi Micro Hei",
        "WenQuanYi Zen Hei",
        "Droid Sans Fallback",
        "SimHei",
        "Segoe UI",
        "DejaVu Sans",
        "Liberation Sans",
        "sans-serif"
    );
    // 等宽字体候选，用于调试信息、日志与文件内容
    private static final List<String> MONO_CANDIDATES = List.of(
        "Consolas",
        "Cascadia Mono",
        "JetBrains Mono",
        "DejaVu Sans Mono",
        "Liberation Mono",
        "Noto Sans Mono",
        "Courier New",
        "monospace"
    );

    // 解析后的界面字体族名，延迟初始化
    private static volatile String uiFamily;
    // 解析后的等宽字体族名，延迟初始化
    private static volatile String monoFamily;

    /**
     * 禁止实例化
     * 只提供静态工具方法
     */
    private Fonts() {
    }

    /**
     * 取界面字体族名
     * 从候选列表里挑选系统已安装的第一个字体，全部不可用时返回默认无衬线字体
     */
    public static String uiFamily() {
        String cached = uiFamily;
        if (cached == null) {
            cached = pick(UI_CANDIDATES, "sans-serif");
            uiFamily = cached;
        }
        return cached;
    }

    /**
     * 取等宽字体族名
     * 从候选列表里挑选系统已安装的第一个等宽字体，全部不可用时返回默认等宽字体
     */
    public static String monoFamily() {
        String cached = monoFamily;
        if (cached == null) {
            cached = pick(MONO_CANDIDATES, "monospace");
            monoFamily = cached;
        }
        return cached;
    }

    /**
     * 创建界面字体
     * 按给定的字号返回当前系统的界面字体
     */
    public static Font ui(double size) {
        return Font.font(uiFamily(), size);
    }

    /**
     * 创建等宽字体
     * 按给定的字号返回当前系统的等宽字体
     */
    public static Font mono(double size) {
        return Font.font(monoFamily(), size);
    }

    /**
     * 从候选中挑选已安装字体
     * 无法读取字体列表时直接返回兜底字体名
     */
    private static String pick(List<String> candidates, String fallback) {
        try {
            Set<String> installed = new HashSet<>();
            for (String family : Font.getFamilies()) {
                installed.add(family.toLowerCase(Locale.ROOT));
            }
            for (String candidate : candidates) {
                if (installed.contains(candidate.toLowerCase(Locale.ROOT))) {
                    return candidate;
                }
            }
        } catch (RuntimeException ignored) {
            // 字体列表不可用时使用兜底字体
        }
        return fallback;
    }
}
