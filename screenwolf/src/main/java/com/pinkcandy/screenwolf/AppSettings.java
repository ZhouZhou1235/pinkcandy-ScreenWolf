package com.pinkcandy.screenwolf;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * 全局设置
 */
final class AppSettings {
    static final int MIN_PIXEL_SCALE = 1;
    static final int MAX_PIXEL_SCALE = 8;
    static final double MIN_SPEED = 0.25;
    static final double MAX_SPEED = 3.0;

    private static final int DEFAULT_PIXEL_SCALE = 4;
    private static final double DEFAULT_SPEED = 1.0;

    private int pixelScale = DEFAULT_PIXEL_SCALE;
    private double animationSpeed = DEFAULT_SPEED;
    private boolean alwaysOnTop = true;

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
            // 兼容旧版小数缩放：3.845 -> 4 倍像素缩放。
            scale = (int) Math.round(parseDouble(properties.getProperty("scale"), DEFAULT_PIXEL_SCALE));
        }
        settings.pixelScale = clamp(scale, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
        settings.animationSpeed = clamp(
            parseDouble(properties.getProperty("animationSpeed"), DEFAULT_SPEED),
            MIN_SPEED,
            MAX_SPEED
        );
        settings.alwaysOnTop = Boolean.parseBoolean(properties.getProperty("alwaysOnTop", "true"));
        return settings;
    }

    void save(Path file) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Properties properties = new Properties();
        properties.setProperty("pixelScale", Integer.toString(pixelScale));
        properties.setProperty("animationSpeed", Double.toString(animationSpeed));
        properties.setProperty("alwaysOnTop", Boolean.toString(alwaysOnTop));
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            properties.store(writer, "ScreenWolf settings");
        }
    }

    int pixelScale() {
        return pixelScale;
    }

    void setPixelScale(int value) {
        pixelScale = clamp(value, MIN_PIXEL_SCALE, MAX_PIXEL_SCALE);
    }

    double animationSpeed() {
        return animationSpeed;
    }

    void setAnimationSpeed(double value) {
        animationSpeed = clamp(value, MIN_SPEED, MAX_SPEED);
    }

    boolean alwaysOnTop() {
        return alwaysOnTop;
    }

    void setAlwaysOnTop(boolean value) {
        alwaysOnTop = value;
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    private static double parseDouble(String value, double fallback) {
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
