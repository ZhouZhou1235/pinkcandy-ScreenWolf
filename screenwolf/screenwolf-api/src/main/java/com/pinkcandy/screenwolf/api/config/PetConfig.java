package com.pinkcandy.screenwolf.api.config;

import java.util.Set;

/**
 * 宠物 jar 内 {@code pet.properties} 的只读视图。
 */
public interface PetConfig {
    /** 读取字符串；不存在时返回 {@code fallback}。 */
    String get(String key, String fallback);

    /** 读取字符串；不存在时返回 {@code null}。 */
    default String get(String key) {
        return get(key, null);
    }

    int getInt(String key, int fallback);

    double getDouble(String key, double fallback);

    boolean getBoolean(String key, boolean fallback);

    /** 所有键。 */
    Set<String> keys();
}
