package com.pinkcandy.screenwolf.loader;

/**
 * 宠物加载失败。消息面向用户，已经带上宠物来源名称。
 */
public final class PetLoadException extends Exception {
    public PetLoadException(String message) {
        super(message);
    }

    public PetLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
