package com.pinkcandy.screenwolf.bulitin.pet_skybluehound;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseListener;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.pet.AbstractPet;
import com.pinkcandy.screenwolf.api.pet.PetFeature;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 蓝狗键鼠操作报数组件
 *
 * <p>统计本次游戏运行后的键盘与鼠标按下次数，每满 100 次弹出报数气泡并播放 special 动画；
 * 单项达到 5000 次后改为弹出休息提醒。长按键盘产生的重复事件与鼠标移动不计入。</p>
 */
public final class OperationReportFeature implements PetFeature {
    // 每次报数的操作次数步长
    private static final long REPORT_STEP = 100L;
    // 触发休息提醒的键盘或鼠标次数阈值
    private static final long REST_THRESHOLD = 5000L;
    // 报数气泡显示时长，单位毫秒
    private static final long BUBBLE_MILLIS = 3000L;
    // 报数时 special 动画持续时间，单位毫秒
    private static final long SPECIAL_MILLIS = 1200L;

    // 所属宠物
    private AbstractPet pet;
    // 本次游戏独立统计的键盘操作次数
    private final AtomicLong keyOperations = new AtomicLong();
    // 本次游戏独立统计的鼠标操作次数
    private final AtomicLong mouseOperations = new AtomicLong();
    // 当前按下的按键，用于过滤长按重复事件
    private final Set<Integer> heldKeys = ConcurrentHashMap.newKeySet();
    // 系统钩子不可用时的键盘计数基线
    private long fallbackKeyBaseline;
    // 系统钩子不可用时的鼠标计数基线
    private long fallbackMouseBaseline;
    // 上一次已报数的键盘次数
    private long lastKeyReported;
    // 上一次已报数的鼠标次数
    private long lastMouseReported;
    // special 动画结束时刻，纳秒时间戳
    private long specialUntilNanos;
    // 是否已注册本组件的全局输入监听
    private boolean nativeListening;
    // 本组件的键盘监听器
    private NativeKeyListener keyListener;
    // 本组件的鼠标监听器
    private NativeMouseListener mouseListener;

    @Override
    public void attach(AbstractPet pet) {
        this.pet = pet;
    }

    /**
     * 记录回退计数基线并创建全局输入监听器
     */
    @Override
    public void onConfigure() {
        if (pet == null) {
            return;
        }
        InputSnapshot input = pet.context().input();
        fallbackKeyBaseline = input.keyPressCount();
        fallbackMouseBaseline = input.mousePressCount();
        keyListener = new NativeKeyListener() {
            /**
             * 只统计首次按下的按键，长按重复事件不计数
             */
            @Override
            public void nativeKeyPressed(NativeKeyEvent event) {
                if (heldKeys.add(event.getKeyCode())) {
                    keyOperations.incrementAndGet();
                }
            }

            /**
             * 按键松开后移除按住标记
             */
            @Override
            public void nativeKeyReleased(NativeKeyEvent event) {
                heldKeys.remove(event.getKeyCode());
            }
        };
        mouseListener = new NativeMouseListener() {
            /**
             * 只统计鼠标按下，不监听鼠标移动
             */
            @Override
            public void nativeMousePressed(NativeMouseEvent event) {
                mouseOperations.incrementAndGet();
            }
        };
        attachNativeListenersIfReady();
    }

    /**
     * 每帧检查操作次数并触发报数或休息提醒
     */
    @Override
    public void onTick(long deltaNanos, long nowNanos) {
        if (pet == null) {
            return;
        }
        attachNativeListenersIfReady();
        long keys;
        long mice;
        if (nativeListening) {
            keys = keyOperations.get();
            mice = mouseOperations.get();
        } else {
            InputSnapshot input = pet.context().input();
            keys = Math.max(0L, input.keyPressCount() - fallbackKeyBaseline);
            mice = Math.max(0L, input.mousePressCount() - fallbackMouseBaseline);
        }
        while (lastKeyReported + REPORT_STEP <= keys) {
            lastKeyReported += REPORT_STEP;
            reportKey(lastKeyReported, keys + mice);
        }
        while (lastMouseReported + REPORT_STEP <= mice) {
            lastMouseReported += REPORT_STEP;
            reportMouse(lastMouseReported, keys + mice);
        }
    }

    /**
     * 报数期间提供 special 动画
     */
    @Override
    public String desiredAnimation(long nowNanos) {
        return nowNanos < specialUntilNanos ? "special" : null;
    }

    /**
     * 卸载时移除本组件注册的全局输入监听
     */
    @Override
    public void onUnload() {
        if (nativeListening) {
            try {
                GlobalScreen.removeNativeKeyListener(keyListener);
                GlobalScreen.removeNativeMouseListener(mouseListener);
            } catch (Throwable ignored) {
                // 卸载阶段忽略监听注销异常
            }
            nativeListening = false;
        }
        heldKeys.clear();
    }

    /**
     * 系统全局输入钩子可用时注册本组件的长短按过滤监听器
     */
    private void attachNativeListenersIfReady() {
        if (nativeListening || keyListener == null || mouseListener == null) {
            return;
        }
        try {
            if (!GlobalScreen.isNativeHookRegistered()) {
                return;
            }
            GlobalScreen.addNativeKeyListener(keyListener);
            GlobalScreen.addNativeMouseListener(mouseListener);
            nativeListening = true;
        } catch (Throwable ignored) {
            // 注册失败时继续使用输入快照计数
        }
    }

    /**
     * 报告键盘操作次数，达到阈值后改为休息提醒
     */
    private void reportKey(long count, long total) {
        if (count >= REST_THRESHOLD) {
            showRest(total);
            return;
        }
        showReportBubble(count + "次键盘");
    }

    /**
     * 报告鼠标操作次数，达到阈值后改为休息提醒
     */
    private void reportMouse(long count, long total) {
        if (count >= REST_THRESHOLD) {
            showRest(total);
            return;
        }
        showReportBubble(count + "次鼠标");
    }

    /**
     * 弹出休息提醒气泡并播放 special 动画
     */
    private void showRest(long total) {
        showReportBubble("已累计" + total + "次 休息一下吧");
    }

    /**
     * 显示报数气泡并同时触发 special 动画
     */
    private void showReportBubble(String text) {
        specialUntilNanos = pet.context().input().nowNanos() + SPECIAL_MILLIS * 1_000_000L;
        pet.context().showBubble(text, BUBBLE_MILLIS);
    }
}
