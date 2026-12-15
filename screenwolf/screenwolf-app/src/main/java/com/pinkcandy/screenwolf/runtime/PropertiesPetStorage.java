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
import java.util.Set;

/**
 * 宠物存档
 *
 * <p>以 properties 文件保存键值数据，写入内存后延迟原子落盘。</p>
 */
final class PropertiesPetStorage implements PetStorage {
    // 存档文件路径 save/<id>.properties
    private final Path file;
    // 内存中的键值，修改后等待 flush 落盘
    private final Properties properties = new Properties();
    // 是否存在尚未落盘的修改
    private boolean dirty;

    /**
     * 创建宠物存档
     * 按宠物 id 定位存档文件，并载入已有内容
     */
    PropertiesPetStorage(Path saveDirectory, String petId) {
        this.file = saveDirectory.resolve(petId + ".properties");
        load();
    }

    /**
     * 读取存档
     * 从磁盘载入已有内容；文件不存在时跳过，读取失败时打印错误并保留已读部分
     */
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

    /**
     * 清空存档
     * 清除内存中的键值并删除磁盘存档文件，供调试模式的“清除数据”使用
     */
    synchronized void clear() {
        properties.clear();
        dirty = false;
        try {
            Files.deleteIfExists(file);
            Files.deleteIfExists(file.resolveSibling(file.getFileName() + ".tmp"));
        } catch (IOException e) {
            System.err.println("[screenwolf] 删除宠物存档失败 " + file + "：" + e.getMessage());
        }
    }

    /**
     * 读取字符串
     * 取字符串值，键不存在时返回 fallback
     */
    @Override
    public synchronized String get(String key, String fallback) {
        return properties.getProperty(key, fallback);
    }

    /**
     * 写入字符串
     * 保存字符串值，值为 null 时改为删除；值没有变化时不标记脏，避免无谓落盘
     */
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

    /**
     * 读取整数
     * 把值按整数解析，缺失或解析失败时返回 fallback
     */
    @Override
    public synchronized int getInt(String key, int fallback) {
        try {
            return Integer.parseInt(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 写入整数
     * 把整数按十进制字符串保存
     */
    @Override
    public void putInt(String key, int value) {
        put(key, Integer.toString(value));
    }

    /**
     * 读取长整数
     * 把值按长整数解析，缺失或解析失败时返回 fallback
     */
    @Override
    public synchronized long getLong(String key, long fallback) {
        try {
            return Long.parseLong(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 写入长整数
     * 把长整数按十进制字符串保存
     */
    @Override
    public void putLong(String key, long value) {
        put(key, Long.toString(value));
    }

    /**
     * 读取浮点数
     * 把值按浮点数解析，缺失或解析失败时返回 fallback
     */
    @Override
    public synchronized double getDouble(String key, double fallback) {
        try {
            return Double.parseDouble(get(key, "").strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 写入浮点数
     * 把浮点数转成字符串保存
     */
    @Override
    public void putDouble(String key, double value) {
        put(key, Double.toString(value));
    }

    /**
     * 读取布尔值
     * 接受 true/false、1/0、yes/no、on/off，其他取值回退到 fallback
     */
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

    /**
     * 写入布尔值
     * 把布尔值转成 true/false 字符串保存
     */
    @Override
    public void putBoolean(String key, boolean value) {
        put(key, Boolean.toString(value));
    }

    /**
     * 删除键
     * 移除键值对，键确实存在时才标记脏
     */
    @Override
    public synchronized void remove(String key) {
        if (properties.remove(key) != null) {
            dirty = true;
        }
    }

    /**
     * 列出存档键
     * 返回当前内存存档中存在的全部键
     */
    @Override
    public synchronized Set<String> keys() {
        return Set.copyOf(properties.stringPropertyNames());
    }

    /**
     * 落盘存档
     * 把脏数据刷到磁盘：先写同目录临时文件，再原子替换目标文件。
     * 没有修改时直接返回；平台不支持原子移动时退化为普通替换。
     * 写入失败只打印错误，不抛给调用方，避免影响宠物卸载流程。
     */
    @Override
    public synchronized void flush() {
        if (!dirty) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                properties.store(writer, "ScreenWolf save");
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
