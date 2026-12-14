package com.pinkcandy.screenwolf;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;

/**
 * 全局设置
 *
 * 应用级设置的模型与持久化，涵盖像素缩放、动画速度、窗口行为、语言、调试开关与宠物启用状态。
 * <p>设置以 UTF-8 编码的 properties 文件保存，读取时越界数值会被钳制，文件缺失或损坏则回退默认值。</p>
 */
public final class AppSettings {
    // 像素缩放倍数的下限
    static final int MIN_PIXEL_SCALE = 1;
    // 像素缩放倍数的上限
    static final int MAX_PIXEL_SCALE = 8;
    // 动画速度倍率的下限
    static final double MIN_SPEED = 0.25;
    // 动画速度倍率的上限
    static final double MAX_SPEED = 3.0;

    // 默认像素缩放倍数
    private static final int DEFAULT_PIXEL_SCALE = 3;
    // 默认动画速度倍率
    private static final double DEFAULT_SPEED = 1.0;

    // 当前像素缩放倍数，决定宠物图像的整数放大倍率
    private int pixelScale = DEFAULT_PIXEL_SCALE;
    // 当前动画速度倍率，播放时用来缩放每帧的时间步长
    private double animationSpeed = DEFAULT_SPEED;
    // 宠物窗口是否始终置顶
    private boolean alwaysOnTop = true;
    // 开始游戏后是否自动关闭管理窗口
    private boolean closeManagerOnStart;
    // 是否显示调试入口与调试输出窗口
    private boolean debugEnabled;
    // 当前界面语言代码
    private String language = Lang.ZH_HANS;
    // 用户是否显式设置过缩放倍数，未设置时可随屏幕自动适配
    private boolean pixelScaleExplicit;
    // 被禁用的宠物 id 集合，保持插入顺序以便稳定写回文件
    private final Set<String> disabledPets = new LinkedHashSet<>();

    /**
     * 读取设置
     * 从指定文件加载。文件不存在或读取失败时返回默认设置，越界的数值会被钳制到合法区间。
     */
    static AppSettings load(Path file) {
        AppSettings settings = new AppSettings();
        if (!Files.isRegularFile(file)) {
            return settings;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            return settings;
        }

        int scale = parseInt(properties.getProperty("pixelScale"), -1);
        if (scale < 0) {
            // 旧版本只写入 scale 键，此处保持兼容读取
            String legacy = properties.getProperty("scale");
            if (legacy != null) {
                settings.pixelScaleExplicit = true;
            }
            scale = (int) Math.round(parseDouble(legacy, DEFAULT_PIXEL_SCALE));
        } else {
            settings.pixelScaleExplicit = true;
        }
        settings.pixelScale = clamp(scale, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
        settings.animationSpeed = clamp(
            parseDouble(properties.getProperty("animationSpeed"), DEFAULT_SPEED),
            MIN_SPEED,
            MAX_SPEED
        );
        settings.alwaysOnTop = Boolean.parseBoolean(properties.getProperty("alwaysOnTop", "true"));
        settings.closeManagerOnStart = Boolean.parseBoolean(
            properties.getProperty("closeManagerOnStart", "false")
        );
        settings.debugEnabled = Boolean.parseBoolean(properties.getProperty("debugEnabled", "false"));
        settings.language = Lang.normalize(properties.getProperty("language", Lang.ZH_HANS));
        String disabled = properties.getProperty("disabledPets", "");
        for (String id : disabled.split(",")) {
            String trimmed = id.strip();
            if (!trimmed.isEmpty()) {
                settings.disabledPets.add(trimmed);
            }
        }
        return settings;
    }

    /**
     * 保存设置
     * 把当前设置写入指定文件，必要时先创建父目录
     */
    void save(Path file) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Properties properties = new Properties();
        properties.setProperty("pixelScale", Integer.toString(pixelScale));
        properties.setProperty("animationSpeed", Double.toString(animationSpeed));
        properties.setProperty("alwaysOnTop", Boolean.toString(alwaysOnTop));
        properties.setProperty("closeManagerOnStart", Boolean.toString(closeManagerOnStart));
        properties.setProperty("debugEnabled", Boolean.toString(debugEnabled));
        properties.setProperty("language", language);
        properties.setProperty("disabledPets", String.join(",", disabledPets));
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(writer, "ScreenWolf settings");
        }
    }

    /**
     * 读取缩放倍数
     * 返回当前像素缩放倍数
     */
    public int pixelScale() {
        return pixelScale;
    }

    /**
     * 设置缩放倍数
     * 越界值被钳制并标记为显式设置
     */
    public void setPixelScale(int value) {
        pixelScale = clamp(value, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
        pixelScaleExplicit = true;
    }

    /**
     * 判断缩放是否显式设置
     * 返回用户是否显式设置过缩放倍数
     */
    public boolean hasExplicitPixelScale() {
        return pixelScaleExplicit;
    }

    /**
     * 读取动画速度
     * 返回当前动画速度倍率
     */
    public double animationSpeed() {
        return animationSpeed;
    }

    /**
     * 设置动画速度
     * 越界值被钳制到合法区间
     */
    public void setAnimationSpeed(double value) {
        animationSpeed = clamp(value, MIN_SPEED, MAX_SPEED);
    }

    /**
     * 读取置顶状态
     * 返回宠物窗口是否始终置顶
     */
    public boolean alwaysOnTop() {
        return alwaysOnTop;
    }

    /**
     * 设置置顶状态
     * 设置宠物窗口是否始终置顶
     */
    public void setAlwaysOnTop(boolean value) {
        alwaysOnTop = value;
    }

    /**
     * 读取自动关闭开关
     * 返回开始游戏后是否自动关闭管理窗口
     */
    public boolean closeManagerOnStart() {
        return closeManagerOnStart;
    }

    /**
     * 设置自动关闭开关
     * 设置开始游戏后是否自动关闭管理窗口
     */
    public void setCloseManagerOnStart(boolean value) {
        closeManagerOnStart = value;
    }

    /**
     * 读取调试开关
     * 返回是否开启调试模式
     */
    public boolean isDebugEnabled() {
        return debugEnabled;
    }

    /**
     * 设置调试开关
     * 决定是否显示调试入口与调试输出窗口
     */
    public void setDebugEnabled(boolean value) {
        debugEnabled = value;
    }

    /**
     * 读取界面语言
     * 返回当前界面语言代码
     */
    public String language() {
        return language;
    }

    /**
     * 设置界面语言
     * 写入前先规范化为受支持的代码
     */
    public void setLanguage(String value) {
        language = Lang.normalize(value);
    }

    /**
     * 判断宠物是否启用
     * id 为空时视为启用
     */
    public boolean isPetEnabled(String petId) {
        return petId == null || petId.isBlank() || !disabledPets.contains(petId);
    }

    /**
     * 设置宠物启用状态
     * 启用或禁用指定宠物，空 id 直接忽略
     */
    public void setPetEnabled(String petId, boolean enabled) {
        if (petId == null || petId.isBlank()) {
            return;
        }
        if (enabled) {
            disabledPets.remove(petId);
        } else {
            disabledPets.add(petId);
        }
    }

    /**
     * 读取禁用宠物列表
     * 返回禁用宠物 id 的只读副本
     */
    public Set<String> disabledPetIds() {
        return Set.copyOf(disabledPets);
    }

    /**
     * 替换禁用宠物列表
     * 用给定集合整体替换禁用列表，空值与 null 会被忽略
     */
    public void setDisabledPetIds(Collection<String> petIds) {
        disabledPets.clear();
        if (petIds == null) {
            return;
        }
        for (String id : petIds) {
            if (id != null && !id.isBlank()) {
                disabledPets.add(id);
            }
        }
    }

    /**
     * 解析整数
     * 把字符串解析为整数，解析失败时返回回退值
     */
    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    /**
     * 解析浮点数
     * 把字符串解析为浮点数，解析失败时返回回退值
     */
    private static double parseDouble(String value, double fallback) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    /**
     * 钳制整数
     * 把整数钳制到指定区间
     */
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 钳制浮点数
     * 把浮点数钳制到指定区间
     */
    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
