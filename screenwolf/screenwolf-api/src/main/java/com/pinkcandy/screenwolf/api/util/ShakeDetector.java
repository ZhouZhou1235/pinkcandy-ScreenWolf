package com.pinkcandy.screenwolf.api.util;

/**
 * 摇晃检测器：在一段时间窗口内统计左右方向反转次数，判断是否发生了「快速摇晃」。
 *
 * <p>纯 Java 实现，方便宠物作者单独测试。拖动宠物和鼠标在宠物上快速来回移动都使用它。</p>
 */
public final class ShakeDetector {
    private final double minAmplitude;
    private final int requiredReversals;
    private final long windowNanos;
    private final double minStep;

    private boolean active;
    private double anchorX;
    private double lastX;
    private int direction;
    private int reversals;
    private long windowStart;

    /**
     * @param minAmplitude     一次有效摇晃的最小总位移（像素）
     * @param requiredReversals 触发所需的左右反转次数
     * @param windowMillis     统计时间窗口（毫秒）
     */
    public ShakeDetector(double minAmplitude, int requiredReversals, long windowMillis) {
        if (minAmplitude <= 0) {
            throw new IllegalArgumentException("minAmplitude 必须大于 0");
        }
        if (requiredReversals <= 0) {
            throw new IllegalArgumentException("requiredReversals 必须大于 0");
        }
        if (windowMillis <= 0) {
            throw new IllegalArgumentException("windowMillis 必须大于 0");
        }
        this.minAmplitude = minAmplitude;
        this.requiredReversals = requiredReversals;
        this.windowNanos = windowMillis * 1_000_000L;
        this.minStep = Math.max(1.0, minAmplitude / (requiredReversals * 6.0));
    }

    /** 默认参数：48 像素、3 次反转、600 毫秒。 */
    public static ShakeDetector standard() {
        return new ShakeDetector(48, 3, 600);
    }

    /**
     * 传入当前水平坐标与时间，返回是否刚刚检测到一次摇晃。
     */
    public boolean accept(double x, long nowNanos) {
        if (!active) {
            reset(x, nowNanos);
            return false;
        }
        if (nowNanos - windowStart > windowNanos) {
            // 窗口过期：以当前点重新开始统计，保留方向信息。
            windowStart = nowNanos;
            anchorX = x;
            lastX = x;
            reversals = 0;
            return false;
        }
        double dx = x - lastX;
        lastX = x;
        if (Math.abs(dx) < minStep) {
            return false;
        }
        int newDirection = dx > 0 ? 1 : -1;
        if (direction != 0 && newDirection != direction) {
            reversals++;
        }
        direction = newDirection;
        if (reversals >= requiredReversals && Math.abs(x - anchorX) >= minAmplitude) {
            reset(x, nowNanos);
            return true;
        }
        return false;
    }

    /** 清空统计状态。 */
    public void reset() {
        active = false;
        reversals = 0;
        direction = 0;
    }

    private void reset(double x, long nowNanos) {
        active = true;
        anchorX = x;
        lastX = x;
        direction = 0;
        reversals = 0;
        windowStart = nowNanos;
    }
}
