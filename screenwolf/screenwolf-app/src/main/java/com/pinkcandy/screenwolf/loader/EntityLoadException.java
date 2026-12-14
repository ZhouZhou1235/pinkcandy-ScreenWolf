package com.pinkcandy.screenwolf.loader;

/**
 * 实体加载异常
 *
 * 加载宠物或物品 jar 失败时抛出，消息面向用户，可直接展示
 */
public final class EntityLoadException extends Exception {

    /**
     * 创建实例
     * 只记录错误说明
     */
    public EntityLoadException(String message) {
        super(message);
    }

    /**
     * 创建实例
     * 记录错误说明与原始原因
     */
    public EntityLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
