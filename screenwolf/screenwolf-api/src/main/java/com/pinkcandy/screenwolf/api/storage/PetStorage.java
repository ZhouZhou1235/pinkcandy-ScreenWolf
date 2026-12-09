package com.pinkcandy.screenwolf.api.storage;

/**
 * 每只宠物独立的数据存储，保存在数据目录的 {@code save/} 下。
 *
 * <p>主程序负责落盘时机；宠物代码随时写入即可，退出或定期会自动保存。</p>
 */
public interface PetStorage {
    String get(String key, String fallback);

    default String get(String key) {
        return get(key, null);
    }

    void put(String key, String value);

    int getInt(String key, int fallback);

    void putInt(String key, int value);

    long getLong(String key, long fallback);

    void putLong(String key, long value);

    double getDouble(String key, double fallback);

    void putDouble(String key, double value);

    boolean getBoolean(String key, boolean fallback);

    void putBoolean(String key, boolean value);

    void remove(String key);

    /** 立即写盘。 */
    void flush();
}
