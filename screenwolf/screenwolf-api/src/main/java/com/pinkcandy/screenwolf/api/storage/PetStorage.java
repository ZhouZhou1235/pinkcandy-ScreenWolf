package com.pinkcandy.screenwolf.api.storage;

import java.util.Set;

/**
 * 宠物存档
 *
 * 每只宠物独立的数据，由宿主保存在数据目录的 save 目录下
 */
public interface PetStorage {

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
     * 写入字符串
     * value 为 null 时等同于删除该键
     */
    void put(String key, String value);

    /**
     * 读取整数
     * 缺失或无法解析时返回 fallback
     */
    int getInt(String key, int fallback);

    /**
     * 写入整数
     * 以字符串形式保存
     */
    void putInt(String key, int value);

    /**
     * 读取长整数
     * 缺失或无法解析时返回 fallback
     */
    long getLong(String key, long fallback);

    /**
     * 写入长整数
     * 以字符串形式保存
     */
    void putLong(String key, long value);

    /**
     * 读取浮点数
     * 缺失或无法解析时返回 fallback
     */
    double getDouble(String key, double fallback);

    /**
     * 写入浮点数
     * 以字符串形式保存
     */
    void putDouble(String key, double value);

    /**
     * 读取布尔值
     * 识别 true/1/yes/on 与 false/0/no/off
     */
    boolean getBoolean(String key, boolean fallback);

    /**
     * 写入布尔值
     * 以字符串形式保存
     */
    void putBoolean(String key, boolean value);

    /**
     * 删除键
     * 指定键及其对应的值会被移除，键不存在时无需处理
     */
    void remove(String key);

    /**
     * 立即写盘
     * 把内存中的改动写入存档文件，宿主也会定期以及卸载时调用
     */
    void flush();

    /**
     * 列出存档键
     * 返回当前存档中存在的全部键，默认空集合，用于信息窗口按实际存档内容原始展示
     */
    default Set<String> keys() {
        return Set.of();
    }
}
