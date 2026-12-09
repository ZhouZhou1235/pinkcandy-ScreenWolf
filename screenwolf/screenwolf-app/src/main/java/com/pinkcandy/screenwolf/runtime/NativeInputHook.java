package com.pinkcandy.screenwolf.runtime;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseMotionListener;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 基于 JNativeHook 的系统级键盘/鼠标监听。
 *
 * <p>系统钩子在部分环境（无桌面、权限受限、Wayland）会失败，此时
 * {@link #tryStart(GlobalInput)} 返回 {@code null}，主程序继续运行。</p>
 */
final class NativeInputHook implements AutoCloseable {
    @SuppressWarnings("unused")
    private final GlobalInput input;
    private final NativeKeyListener keyListener;
    private final NativeMouseListener mouseListener;
    private final NativeMouseMotionListener motionListener;
    private volatile boolean active = true;

    private NativeInputHook(GlobalInput input) {
        this.input = input;
        this.keyListener = new NativeKeyListener() {
            @Override
            public void nativeKeyPressed(NativeKeyEvent event) {
                input.recordKeyPress();
            }
        };
        this.mouseListener = new NativeMouseListener() {
            @Override
            public void nativeMousePressed(NativeMouseEvent event) {
                input.recordMousePress();
            }

            @Override
            public void nativeMouseReleased(NativeMouseEvent event) {
                input.touch();
            }
        };
        this.motionListener = new NativeMouseMotionListener() {
            @Override
            public void nativeMouseMoved(NativeMouseEvent event) {
                input.touch();
            }

            @Override
            public void nativeMouseDragged(NativeMouseEvent event) {
                input.touch();
            }
        };
    }

    static NativeInputHook tryStart(GlobalInput input) {
        try {
            // JNativeHook 默认会打印大量 INFO 日志。
            Logger logger = Logger.getLogger(GlobalScreen.class.getPackage().getName());
            logger.setLevel(Level.WARNING);
            logger.setUseParentHandlers(false);

            GlobalScreen.registerNativeHook();
            NativeInputHook hook = new NativeInputHook(input);
            GlobalScreen.addNativeKeyListener(hook.keyListener);
            GlobalScreen.addNativeMouseListener(hook.mouseListener);
            GlobalScreen.addNativeMouseMotionListener(hook.motionListener);
            return hook;
        } catch (NativeHookException | RuntimeException | LinkageError e) {
            System.err.println("[screenwolf] 系统输入监听不可用，键鼠计数退化为应用内统计：" + e.getMessage());
            return null;
        }
    }

    boolean active() {
        return active;
    }

    @Override
    public void close() {
        if (!active) {
            return;
        }
        active = false;
        try {
            GlobalScreen.removeNativeKeyListener(keyListener);
            GlobalScreen.removeNativeMouseListener(mouseListener);
            GlobalScreen.removeNativeMouseMotionListener(motionListener);
            GlobalScreen.unregisterNativeHook();
        } catch (NativeHookException | RuntimeException ignored) {
            // 退出阶段忽略
        }
    }
}
