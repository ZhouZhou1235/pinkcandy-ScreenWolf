package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.storage.PetStorage;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * 每只宠物一个 {@code save/<id>.properties} 存档。
 *
 * <p>写入后标记为脏，由运行时定期或卸载时落盘。</p>
 */
final class PropertiesPetStorage implements PetStorage {
    private final Path file;
    private final Properties properties = new Properties();
    private boolean dirty;

    PropertiesPetStorage(Path saveDirectory, String petId) {
        this.file = saveDirectory.resolve(petId + ".properties");
        load();
    }

    private void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            System.err.println("[screenwolf] 读取宠物存档失败 " + file + "：" + e.getMessage());
        }
    }

    @Override
    public synchronized String get(String key, String fallback) {
        return properties.getProperty(key, fallback);
    }

    @Override
    public synchronized void put(String key, String value) {
        if (value == null) {
            remove(key);
            return;
        }
        if (!value.equals(properties.getProperty(key))) {
            properties.setProperty(key, value);
            dirty = true;
        }
    }

    @Override
    public synchronized int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    @Override
    public void putInt(String key, int value) {
        put(key, Integer.toString(value));
    }

    @Override
    public synchronized long getLong(String key, long fallback) {
        try {
            return Long.parseLong(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    @Override
    public void putLong(String key, long value) {
        put(key, Long.toString(value));
    }

    @Override
    public synchronized double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    @Override
    public void putDouble(String key, double value) {
        put(key, Double.toString(value));
    }

    @Override
    public synchronized boolean getBoolean(String key, boolean fallback) {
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
    public void putBoolean(String key, boolean value) {
        put(key, Boolean.toString(value));
    }

    @Override
    public synchronized void remove(String key) {
        if (properties.remove(key) != null) {
            dirty = true;
        }
    }

    @Override
    public synchronized void flush() {
        if (!dirty) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                properties.store(writer, "ScreenWolf pet save");
            }
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException e) {
            System.err.println("[screenwolf] 保存宠物存档失败 " + file + "：" + e.getMessage());
        }
    }
}
