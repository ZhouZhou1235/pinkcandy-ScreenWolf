package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.config.PetConfig;

import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 宠物只读配置
 *
 * <p>把宠物 jar 内的 {@code pet.properties} 包装成只读 {@link PetConfig}。</p>
 *
 * <p>构造时会复制一份，宠物运行期间外部再改原始 Properties 也不会影响已读配置。</p>
 */
final class PropertiesPetConfig implements PetConfig {
    // 配置副本，构造时从宠物的属性复制而来
    private final Properties properties;

    /**
     * 创建只读配置
     * 复制传入的属性，避免外部后续修改影响配置
     */
    PropertiesPetConfig(Properties properties) {
        this.properties = new Properties();
        this.properties.putAll(properties);
    }

    /**
     * 读取字符串配置
     * 取字符串值，键不存在时返回 fallback
     */
    @Override
    public String get(String key, String fallback) {
        String value = properties.getProperty(key);
        return value == null ? fallback : value;
    }

    /**
     * 读取整数配置
     * 把配置值按整数解析，缺失或解析失败时返回 fallback
     */
    @Override
    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 读取浮点配置
     * 把配置值按浮点数解析，缺失或解析失败时返回 fallback
     */
    @Override
    public double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 读取布尔配置
     * 接受 true/false、1/0、yes/no、on/off，其他取值回退到 fallback
     */
    @Override
    public boolean getBoolean(String key, boolean fallback) {
        String value = get(key, null);
        if (value == null) {
            return fallback;
        }
        return switch (value.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    /**
     * 读取全部配置键
     * 返回所有配置键的不可变集合
     */
    @Override
    public Set<String> keys() {
        return properties.stringPropertyNames().stream().collect(Collectors.toUnmodifiableSet());
    }
}
