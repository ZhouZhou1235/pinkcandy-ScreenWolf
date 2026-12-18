package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.input.InputSnapshot;

import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * 全局输入
 *
 * <p>统计键鼠按键次数、空闲时间与指针位置；系统钩子不可用时退化为应用内统计。</p>
 */
public final class GlobalInput implements AutoCloseable {
    // 键盘按下累计次数，系统钩子与应用内兜底都计入这里
    private final AtomicLong keyPresses = new AtomicLong();
    // 鼠标按下累计次数，系统钩子与应用内兜底都计入这里
    private final AtomicLong mousePresses = new AtomicLong();
    // 最近一次活动的时间戳（纳秒），用于计算空闲时长
    private final AtomicLong lastActivityNanos = new AtomicLong(System.nanoTime());
    // 上次轮询鼠标位置的时间戳（纳秒），用于限制 AWT 轮询频率
    private final AtomicLong pointerPollNanos = new AtomicLong();
    // 最近一次读取到的鼠标屏幕 X 坐标
    private volatile double pointerX;
    // 最近一次读取到的鼠标屏幕 Y 坐标
    private volatile double pointerY;
    // 是否已成功读取过鼠标位置
    private volatile boolean pointerKnown;
    // 系统级输入钩子，安装失败时为 null
    private NativeInputHook hook;

    /**
     * 启动系统监听
     * 注册系统级键鼠钩子，并立即强制读取一次鼠标位置。
     * 已经安装过钩子时只返回当前状态，不会重复注册。
     */
    public boolean start() {
        if (hook != null) {
            return hook.active();
        }
        hook = NativeInputHook.tryStart(this);
        updatePointer(true);
        return hook != null && hook.active();
    }

    /**
     * 判断系统钩子可用
     * 系统级钩子是否安装成功且仍然有效
     */
    public boolean nativeAvailable() {
        return hook != null && hook.active();
    }

    /**
     * 记录键盘按下
     * 累加一次键盘按下，供系统钩子回调调用
     */
    public void recordKeyPress() {
        keyPresses.incrementAndGet();
        touch();
    }

    /**
     * 记录鼠标按下
     * 累加一次鼠标按下，供系统钩子回调调用
     */
    public void recordMousePress() {
        mousePresses.incrementAndGet();
        touch();
    }

    /**
     * 记录应用内按键
     * 应用窗口内的键盘事件兜底。
     * 系统钩子可用时只刷新活动时间，避免同一次按键被重复计数。
     */
    public void recordAppKeyPress() {
        if (!nativeAvailable()) {
            recordKeyPress();
        } else {
            touch();
        }
    }

    /**
     * 记录应用内点击
     * 应用窗口内的鼠标按下兜底。
     * 系统钩子可用时只刷新活动时间，避免同一次点击被重复计数。
     */
    public void recordAppMousePress() {
        if (!nativeAvailable()) {
            recordMousePress();
        } else {
            touch();
        }
    }

    /**
     * 刷新活动时间
     * 只更新时间戳而不计数，用于鼠标移动这类有活动但不是点击的场景
     */
    public void touch() {
        lastActivityNanos.set(System.nanoTime());
    }

    /**
     * 取键盘按下次数
     * 累计键盘按下次数
     */
    public long keyPressCount() {
        return keyPresses.get();
    }

    /**
     * 取鼠标按下次数
     * 累计鼠标按下次数
     */
    public long mousePressCount() {
        return mousePresses.get();
    }

    /**
     * 取空闲毫秒数
     * 距最近一次活动的毫秒数，结果不会为负
     */
    public long idleMillis() {
        return Math.max(0L, (System.nanoTime() - lastActivityNanos.get()) / 1_000_000L);
    }

    /**
     * 取鼠标 X 坐标
     * 鼠标屏幕 X 坐标，读取前可能先做一次限频轮询
     */
    public double pointerX() {
        updatePointer(false);
        return pointerX;
    }

    /**
     * 取鼠标 Y 坐标
     * 鼠标屏幕 Y 坐标，读取前可能先做一次限频轮询
     */
    public double pointerY() {
        updatePointer(false);
        return pointerY;
    }

    /**
     * 判断坐标是否已知
     * 是否已经成功读取过鼠标位置，未读取前坐标没有意义
     */
    public boolean pointerKnown() {
        updatePointer(false);
        return pointerKnown;
    }

    /**
     * 创建输入快照
     * 为宠物生成只读输入视图，指针是否在宠物身上由窗口提供的回调判断
     */
    public InputSnapshot snapshot(BooleanSupplier pointerInside) {
        return new Snapshot(this, pointerInside);
    }

    /**
     * 写入指针坐标
     * 首次读取直接记录，之后坐标变化时刷新活动时间
     */
    private void applyPointer(double x, double y) {
        if (pointerKnown && (x != pointerX || y != pointerY)) {
            // 没有系统钩子时，鼠标移动就是唯一的活动来源，避免被误判为长时间无操作
            touch();
        }
        pointerX = x;
        pointerY = y;
        pointerKnown = true;
    }

    /**
     * 更新鼠标位置
     * 轮询一次鼠标坐标，并顺带刷新活动时间。
     * 系统钩子缺失时鼠标移动是唯一的活动信号，所以位置变化也记一次活动。
     * Linux 下优先使用 X11 的 XQueryPointer，其余情况回退到 AWT 读取。
     * 非强制调用最多每 40ms 一次，并用 CAS 保证并发时只有一次真正读取。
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
            if (LinuxWindow.available()) {
                double[] nativePosition = LinuxWindow.pointerPosition();
                if (nativePosition != null) {
                    applyPointer(nativePosition[0], nativePosition[1]);
                    return;
                }
            }
            PointerInfo info = MouseInfo.getPointerInfo();
            if (info != null) {
                Point point = info.getLocation();
                applyPointer(point.x, point.y);
            }
        } catch (RuntimeException ignored) {
            // 无图形环境时保持上一次位置
        }
    }

    /**
     * 关闭全局输入
     * 释放系统钩子并停止统计，重复调用无副作用
     */
    @Override
    public void close() {
        if (hook != null) {
            hook.close();
            hook = null;
        }
    }

    /**
     * 输入快照
     *
     * <p>某一时刻的只读输入视图，把全局计数与窗口提供的指针判定组合成
     * {@link InputSnapshot} 交给宠物，宠物因此不需要直接持有 {@link GlobalInput}</p>
     */
    private static final class Snapshot implements InputSnapshot {
        // 计数与时间数据的来源
        private final GlobalInput source;
        // 判断指针是否停在宠物窗口内的回调，由具体窗口提供
        private final BooleanSupplier pointerInside;

        /**
         * 创建输入快照
         * 保存数据来源与指针判定回调
         */
        private Snapshot(GlobalInput source, BooleanSupplier pointerInside) {
            this.source = source;
            this.pointerInside = pointerInside;
        }

        /**
         * 读取键盘计数
         * 直接取来源的键盘计数，不缓存
         */
        @Override
        public long keyPressCount() {
            return source.keyPressCount();
        }

        /**
         * 读取鼠标计数
         * 直接取来源的鼠标计数，不缓存
         */
        @Override
        public long mousePressCount() {
            return source.mousePressCount();
        }

        /**
         * 读取鼠标 X 坐标
         * 取来源的鼠标 X 坐标
         */
        @Override
        public double pointerX() {
            return source.pointerX();
        }

        /**
         * 读取鼠标 Y 坐标
         * 取来源的鼠标 Y 坐标
         */
        @Override
        public double pointerY() {
            return source.pointerY();
        }

        /**
         * 判断指针是否在内
         * 调用窗口回调判断指针是否落在宠物身上
         */
        @Override
        public boolean pointerInside() {
            return pointerInside.getAsBoolean();
        }

        /**
         * 读取空闲毫秒数
         * 取来源的空闲毫秒数
         */
        @Override
        public long idleMillis() {
            return source.idleMillis();
        }

        /**
         * 取当前纳秒时间
         * 返回单调时钟的纳秒值，供宠物计算帧间隔
         */
        @Override
        public long nowNanos() {
            return System.nanoTime();
        }
    }
}
