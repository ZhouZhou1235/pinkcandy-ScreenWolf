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
 * 系统输入钩子
 *
 * <p>基于 JNativeHook 的系统级键盘与鼠标监听，把按键、点击、移动事件转发给
 * {@link GlobalInput} 累计。</p>
 *
 * <p>系统钩子依赖本地库，在无桌面会话、权限受限或 Wayland 环境下可能安装失败；
 * 此时 {@link #tryStart(GlobalInput)} 返回 {@code null}，主程序继续运行，
 * 键鼠计数退化为应用窗口内的统计。</p>
 */
final class NativeInputHook implements AutoCloseable {
    // 构造时绑定的输入统计对象，监听器通过构造参数引用它，字段仅作留存
    @SuppressWarnings("unused")
    private final GlobalInput input;
    // 系统键盘监听器，按下时计入键盘计数
    private final NativeKeyListener keyListener;
    // 系统鼠标监听器，按下时计数，松开只刷新活动时间
    private final NativeMouseListener mouseListener;
    // 系统鼠标移动监听器，移动与拖拽只刷新活动时间
    private final NativeMouseMotionListener motionListener;
    // 钩子是否仍处于已注册状态，关闭后置为 false
    private volatile boolean active = true;

    /**
     * 创建输入钩子
     * 装配三个系统监听器。
     * 所有事件都转发给传入的输入统计对象。
     */
    private NativeInputHook(GlobalInput input) {
        this.input = input;
        this.keyListener = new NativeKeyListener() {
            /**
             * 处理键盘按下
             * 键盘按下时累加按键次数
             */
            @Override
            public void nativeKeyPressed(NativeKeyEvent event) {
                input.recordKeyPress();
            }
        };
        this.mouseListener = new NativeMouseListener() {
            /**
             * 处理鼠标按下
             * 鼠标按下时累加点击次数
             */
            @Override
            public void nativeMousePressed(NativeMouseEvent event) {
                input.recordMousePress();
            }

            /**
             * 处理鼠标松开
             * 鼠标松开只刷新活动时间，不计入点击次数，避免一次点击被算两次
             */
            @Override
            public void nativeMouseReleased(NativeMouseEvent event) {
                input.touch();
            }
        };
        this.motionListener = new NativeMouseMotionListener() {
            /**
             * 处理鼠标移动
             * 鼠标移动只刷新活动时间
             */
            @Override
            public void nativeMouseMoved(NativeMouseEvent event) {
                input.touch();
            }

            /**
             * 处理鼠标拖拽
             * 鼠标拖拽只刷新活动时间
             */
            @Override
            public void nativeMouseDragged(NativeMouseEvent event) {
                input.touch();
            }
        };
    }

    /**
     * 尝试安装钩子
     * 注册系统钩子并挂上三个监听器。
     * 本地库缺失或系统不允许时吞掉异常并返回 null，由调用方退化为应用内统计。
     */
    static NativeInputHook tryStart(GlobalInput input) {
        try {
            // JNativeHook 默认会打印大量 INFO 日志，这里只保留警告以上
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

    /**
     * 判断钩子是否有效
     * 钩子是否仍处于已注册状态
     */
    boolean active() {
        return active;
    }

    /**
     * 卸载系统钩子
     * 注销三个监听器并释放钩子，重复调用直接返回
     */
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
            // 退出阶段忽略注销异常，避免打断关闭流程
        }
    }
}
