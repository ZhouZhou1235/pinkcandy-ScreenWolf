package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.input.InputSnapshot;

import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * 全局输入统计：键盘/鼠标按下次数、最后活动时间、鼠标位置。
 *
 * <p>优先使用 JNativeHook 监听系统级事件；不可用时退化为只统计应用内事件
 * （见 {@link #nativeAvailable()}），宠物仍然能正常互动，只是计数不是全局的。</p>
 */
public final class GlobalInput implements AutoCloseable {
    private final AtomicLong keyPresses = new AtomicLong();
    private final AtomicLong mousePresses = new AtomicLong();
    private final AtomicLong lastActivityNanos = new AtomicLong(System.nanoTime());
    private final AtomicLong pointerPollNanos = new AtomicLong();
    private volatile double pointerX;
    private volatile double pointerY;
    private volatile boolean pointerKnown;
    private NativeInputHook hook;

    /** 启动系统级监听；返回是否成功。 */
    public boolean start() {
        if (hook != null) {
            return hook.active();
        }
        hook = NativeInputHook.tryStart(this);
        updatePointer(true);
        return hook != null && hook.active();
    }

    public boolean nativeAvailable() {
        return hook != null && hook.active();
    }

    public void recordKeyPress() {
        keyPresses.incrementAndGet();
        touch();
    }

    public void recordMousePress() {
        mousePresses.incrementAndGet();
        touch();
    }

    /**
     * 应用内兜底计数：系统钩子可用时不重复计数，不可用时至少统计本程序窗口内的事件。
     */
    public void recordAppKeyPress() {
        if (!nativeAvailable()) {
            recordKeyPress();
        } else {
            touch();
        }
    }

    public void recordAppMousePress() {
        if (!nativeAvailable()) {
            recordMousePress();
        } else {
            touch();
        }
    }

    /** 记录一次「有活动」但不计入点击数（例如鼠标移动）。 */
    public void touch() {
        lastActivityNanos.set(System.nanoTime());
    }

    public long keyPressCount() {
        return keyPresses.get();
    }

    public long mousePressCount() {
        return mousePresses.get();
    }

    public long idleMillis() {
        return Math.max(0L, (System.nanoTime() - lastActivityNanos.get()) / 1_000_000L);
    }

    public double pointerX() {
        updatePointer(false);
        return pointerX;
    }

    public double pointerY() {
        updatePointer(false);
        return pointerY;
    }

    public boolean pointerKnown() {
        updatePointer(false);
        return pointerKnown;
    }

    /** 为主程序与每只宠物提供只读快照。 */
    public InputSnapshot snapshot(BooleanSupplier pointerInside) {
        return new Snapshot(this, pointerInside);
    }

    /**
     * 每帧轮询鼠标位置。AWT 的 {@link MouseInfo} 调用不算便宜，因此最多每 40ms 一次。
     */
    public void updatePointer(boolean force) {
        long now = System.nanoTime();
        long last = pointerPollNanos.get();
        if (!force && now - last < 40_000_000L) {
            return;
        }
        if (!pointerPollNanos.compareAndSet(last, now)) {
            return;
        }
        try {
            PointerInfo info = MouseInfo.getPointerInfo();
            if (info != null) {
                Point point = info.getLocation();
                if (pointerKnown && (point.x != pointerX || point.y != pointerY)) {
                    // 没有系统钩子时，鼠标移动也算活动，避免误判「长时间无操作」。
                    touch();
                }
                pointerX = point.x;
                pointerY = point.y;
                pointerKnown = true;
            }
        } catch (RuntimeException ignored) {
            // 无图形环境时保持上一次位置
        }
    }

    @Override
    public void close() {
        if (hook != null) {
            hook.close();
            hook = null;
        }
    }

    private static final class Snapshot implements InputSnapshot {
        private final GlobalInput source;
        private final BooleanSupplier pointerInside;

        private Snapshot(GlobalInput source, BooleanSupplier pointerInside) {
            this.source = source;
            this.pointerInside = pointerInside;
        }

        @Override
        public long keyPressCount() {
            return source.keyPressCount();
        }

        @Override
        public long mousePressCount() {
            return source.mousePressCount();
        }

        @Override
        public double pointerX() {
            return source.pointerX();
        }

        @Override
        public double pointerY() {
            return source.pointerY();
        }

        @Override
        public boolean pointerInside() {
            return pointerInside.getAsBoolean();
        }

        @Override
        public long idleMillis() {
            return source.idleMillis();
        }

        @Override
        public long nowNanos() {
            return System.nanoTime();
        }
    }
}
