package com.pinkcandy.screenwolf;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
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
    // 是否强制使用设置中的缩放与动画速度，忽略各实体配置的数值
    private boolean forceAdjust;
    // 是否隐藏管理窗口品牌区的副标题
    private boolean hideSubtitle;
    // 管理窗口品牌区的副标题，为空时使用默认标语
    private String subtitle = "";
    // 用户自定义的 CSS 文本，用于改变窗口外观
    private String customCss = "";
    // 当前界面语言代码
    private String language = Lang.ZH_HANS;
    // 被用户手动禁用的宠物 id 集合，保持插入顺序以便稳定写回文件
    private final Set<String> disabledPets = new LinkedHashSet<>();
    // 被用户手动启用的宠物 id 集合，用于覆盖实体配置中的默认不启用
    private final Set<String> enabledPets = new LinkedHashSet<>();
    // 被用户手动取消放置的物品 id 集合，保持插入顺序
    private final Set<String> disabledItems = new LinkedHashSet<>();
    // 被用户手动放置的物品 id 集合，用于覆盖实体配置中的默认不放置
    private final Set<String> enabledItems = new LinkedHashSet<>();
    // 实体的自定义加载顺序，保存实体 id 列表；越靠前越先加载
    private final List<String> entityOrder = new ArrayList<>();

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

        int scale = parseInt(properties.getProperty("pixelScale"), DEFAULT_PIXEL_SCALE);
        settings.pixelScale = clamp(scale, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
        settings.animationSpeed = clamp(
            parseDouble(properties.getProperty("animationSpeed"), DEFAULT_SPEED),
            MIN_SPEED,
            MAX_SPEED
        );
        settings.alwaysOnTop = Boolean.parseBoolean(properties.getProperty("alwaysOnTop", "true"));
        settings.setCloseManagerOnStart(Boolean.parseBoolean(
            properties.getProperty("closeManagerOnStart", "false")
        ));
        settings.debugEnabled = Boolean.parseBoolean(properties.getProperty("debugEnabled", "false"));
        settings.forceAdjust = Boolean.parseBoolean(properties.getProperty("forceAdjust", "false"));
        settings.hideSubtitle = Boolean.parseBoolean(properties.getProperty("hideSubtitle", "false"));
        settings.subtitle = properties.getProperty("subtitle", "");
        settings.customCss = properties.getProperty("customCss", "");
        settings.language = Lang.normalize(properties.getProperty("language", Lang.ZH_HANS));
        readIds(properties.getProperty("disabledPets", ""), settings.disabledPets);
        readIds(properties.getProperty("enabledPets", ""), settings.enabledPets);
        readIds(properties.getProperty("disabledItems", ""), settings.disabledItems);
        readIds(properties.getProperty("enabledItems", ""), settings.enabledItems);
        for (String id : properties.getProperty("entityOrder", "").split(",")) {
            String trimmed = id.strip();
            if (!trimmed.isEmpty() && !settings.entityOrder.contains(trimmed)) {
                settings.entityOrder.add(trimmed);
            }
        }
        return settings;
    }

    /**
     * 读取 id 列表
     * 把逗号分隔的配置值拆分、去掉空白后加入指定集合
     */
    private static void readIds(String value, Set<String> target) {
        for (String id : value.split(",")) {
            String trimmed = id.strip();
            if (!trimmed.isEmpty()) {
                target.add(trimmed);
            }
        }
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
        properties.setProperty("forceAdjust", Boolean.toString(forceAdjust));
        properties.setProperty("hideSubtitle", Boolean.toString(hideSubtitle));
        properties.setProperty("subtitle", subtitle == null ? "" : subtitle);
        properties.setProperty("customCss", customCss == null ? "" : customCss);
        properties.setProperty("language", language);
        properties.setProperty("disabledPets", String.join(",", disabledPets));
        properties.setProperty("enabledPets", String.join(",", enabledPets));
        properties.setProperty("disabledItems", String.join(",", disabledItems));
        properties.setProperty("enabledItems", String.join(",", enabledItems));
        properties.setProperty("entityOrder", String.join(",", entityOrder));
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
     * 越界值被钳制到合法区间
     */
    public void setPixelScale(int value) {
        pixelScale = clamp(value, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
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
        // Linux 没有托盘，开始游戏后必须保留管理窗口，否则用户无法再打开它
        return closeManagerOnStart && !isLinux();
    }

    /**
     * 设置自动关闭开关
     * 设置开始游戏后是否自动关闭管理窗口
     */
    public void setCloseManagerOnStart(boolean value) {
        // Linux 下该选项固定为不启用
        closeManagerOnStart = !isLinux() && value;
    }

    /**
     * 判断当前是否为 Linux 系统
     */
    static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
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
     * 读取强制调整开关
     * 返回是否强制使用设置中的缩放与动画速度
     */
    public boolean forceAdjust() {
        return forceAdjust;
    }

    /**
     * 设置强制调整开关
     * 开启后忽略各实体配置的缩放与播放速度，统一使用设置中的数值
     */
    public void setForceAdjust(boolean value) {
        forceAdjust = value;
    }

    /**
     * 判断是否隐藏副标题
     * 是否隐藏管理窗口品牌区的副标题
     */
    public boolean hideSubtitle() {
        return hideSubtitle;
    }

    /**
     * 设置是否隐藏副标题
     * 开启后管理窗口品牌区不显示副标题
     */
    public void setHideSubtitle(boolean value) {
        hideSubtitle = value;
    }

    /**
     * 读取副标题
     * 返回管理窗口品牌区显示的副标题文本，空字符串表示使用默认标语
     */
    public String subtitle() {
        return subtitle == null ? "" : subtitle;
    }

    /**
     * 设置副标题
     * 传入 null 时按空字符串处理
     */
    public void setSubtitle(String value) {
        subtitle = value == null ? "" : value;
    }

    /**
     * 读取自定义样式
     * 返回用户填写的自定义 CSS 文本
     */
    public String customCss() {
        return customCss == null ? "" : customCss;
    }

    /**
     * 设置自定义样式
     * 传入 null 时按空字符串处理
     */
    public void setCustomCss(String value) {
        customCss = value == null ? "" : value;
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
     * 优先使用用户手动切换后的状态，没有手动切换时采用实体配置的默认启用状态
     */
    public boolean isPetEnabled(String petId, boolean defaultEnabled) {
        if (petId == null || petId.isBlank()) {
            return defaultEnabled;
        }
        if (enabledPets.contains(petId)) {
            return true;
        }
        if (disabledPets.contains(petId)) {
            return false;
        }
        return defaultEnabled;
    }

    /**
     * 设置宠物启用状态
     * 与实体默认启用状态一致时清除手动覆盖，否则记录本次手动切换
     */
    public void setPetEnabled(String petId, boolean enabled, boolean defaultEnabled) {
        if (petId == null || petId.isBlank()) {
            return;
        }
        if (enabled == defaultEnabled) {
            disabledPets.remove(petId);
            enabledPets.remove(petId);
        } else if (enabled) {
            disabledPets.remove(petId);
            enabledPets.add(petId);
        } else {
            enabledPets.remove(petId);
            disabledPets.add(petId);
        }
    }

    /**
     * 读取禁用宠物列表
     * 返回手动禁用宠物 id 的只读副本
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
     * 读取启用宠物列表
     * 返回手动启用宠物 id 的只读副本
     */
    public Set<String> enabledPetIds() {
        return Set.copyOf(enabledPets);
    }

    /**
     * 替换启用宠物列表
     * 用给定集合整体替换启用列表，空值与 null 会被忽略
     */
    public void setEnabledPetIds(Collection<String> petIds) {
        enabledPets.clear();
        if (petIds == null) {
            return;
        }
        for (String id : petIds) {
            if (id != null && !id.isBlank()) {
                enabledPets.add(id);
            }
        }
    }

    /**
     * 判断物品是否放置
     * 优先使用用户手动切换后的状态，没有手动切换时采用实体配置的默认启用状态
     */
    public boolean isItemEnabled(String itemId, boolean defaultEnabled) {
        if (itemId == null || itemId.isBlank()) {
            return defaultEnabled;
        }
        if (enabledItems.contains(itemId)) {
            return true;
        }
        if (disabledItems.contains(itemId)) {
            return false;
        }
        return defaultEnabled;
    }

    /**
     * 设置物品放置状态
     * 与实体默认启用状态一致时清除手动覆盖，否则记录本次手动切换
     */
    public void setItemEnabled(String itemId, boolean enabled, boolean defaultEnabled) {
        if (itemId == null || itemId.isBlank()) {
            return;
        }
        if (enabled == defaultEnabled) {
            disabledItems.remove(itemId);
            enabledItems.remove(itemId);
        } else if (enabled) {
            disabledItems.remove(itemId);
            enabledItems.add(itemId);
        } else {
            enabledItems.remove(itemId);
            disabledItems.add(itemId);
        }
    }

    /**
     * 读取未放置物品列表
     * 返回手动取消放置物品 id 的只读副本
     */
    public Set<String> disabledItemIds() {
        return Set.copyOf(disabledItems);
    }

    /**
     * 替换未放置物品列表
     * 用给定集合整体替换，空值与 null 会被忽略
     */
    public void setDisabledItemIds(Collection<String> itemIds) {
        disabledItems.clear();
        if (itemIds == null) {
            return;
        }
        for (String id : itemIds) {
            if (id != null && !id.isBlank()) {
                disabledItems.add(id);
            }
        }
    }

    /**
     * 读取已放置物品列表
     * 返回手动放置物品 id 的只读副本
     */
    public Set<String> enabledItemIds() {
        return Set.copyOf(enabledItems);
    }

    /**
     * 替换已放置物品列表
     * 用给定集合整体替换，空值与 null 会被忽略
     */
    public void setEnabledItemIds(Collection<String> itemIds) {
        enabledItems.clear();
        if (itemIds == null) {
            return;
        }
        for (String id : itemIds) {
            if (id != null && !id.isBlank()) {
                enabledItems.add(id);
            }
        }
    }

    /**
     * 读取实体加载顺序
     * 返回自定义的实体 id 顺序列表，列表为空表示按默认名称顺序加载
     */
    public List<String> entityOrder() {
        return List.copyOf(entityOrder);
    }

    /**
     * 设置实体加载顺序
     * 用给定 id 列表整体替换，空值与重复 id 会被忽略
     */
    public void setEntityOrder(Collection<String> ids) {
        entityOrder.clear();
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            if (id != null && !id.isBlank() && !entityOrder.contains(id)) {
                entityOrder.add(id);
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
