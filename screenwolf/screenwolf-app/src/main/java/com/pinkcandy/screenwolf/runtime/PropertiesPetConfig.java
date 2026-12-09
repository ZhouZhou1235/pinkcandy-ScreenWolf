package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.config.PetConfig;

import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 把宠物 jar 内的 {@code pet.properties} 包装成只读配置。
 */
final class PropertiesPetConfig implements PetConfig {
    private final Properties properties;

    PropertiesPetConfig(Properties properties) {
        this.properties = new Properties();
        this.properties.putAll(properties);
    }

    @Override
    public String get(String key, String fallback) {
        String value = properties.getProperty(key);
        return value == null ? fallback : value;
    }

    @Override
    public int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    @Override
    public double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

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

    @Override
    public Set<String> keys() {
        return properties.stringPropertyNames().stream().collect(Collectors.toUnmodifiableSet());
    }
}
