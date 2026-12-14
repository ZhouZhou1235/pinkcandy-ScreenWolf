package com.pinkcandy.screenwolf.loader;

/**
 * 宠物加载异常
 *
 * 宠物加载失败时抛出的受检异常，异常信息已整理为可直接展示的中文说明
 */
public final class PetLoadException extends Exception {
    /**
     * 创建实例
     * 只携带失败原因
     */
    public PetLoadException(String message) {
        super(message);
    }

    /**
     * 创建实例
     * 同时保留底层异常，便于排查读取或反射失败
     */
    public PetLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
