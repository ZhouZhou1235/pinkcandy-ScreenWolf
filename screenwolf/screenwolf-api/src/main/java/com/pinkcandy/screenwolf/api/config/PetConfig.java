package com.pinkcandy.screenwolf.api.config;

import java.util.Set;

/**
 * 宠物配置
 *
 * 宠物 jar 内 pet.properties 的只读视图，可按类型读取配置项
 */
public interface PetConfig {

    /**
     * 读取字符串
     * 键不存在时返回 fallback
     */
    String get(String key, String fallback);

    /**
     * 读取可空字符串
     * 键不存在时返回 null
     */
    default String get(String key) {
        return get(key, null);
    }

    /**
     * 读取整数
     * 缺失或无法解析时返回 fallback
     */
    int getInt(String key, int fallback);

    /**
     * 读取浮点数
     * 缺失或无法解析时返回 fallback
     */
    double getDouble(String key, double fallback);

    /**
     * 读取布尔值
     * 识别 true/1/yes/on 与 false/0/no/off，其余取值返回 fallback
     */
    boolean getBoolean(String key, boolean fallback);

    /**
     * 列出配置键
     * 当前所有配置键的只读集合
     */
    Set<String> keys();
}
