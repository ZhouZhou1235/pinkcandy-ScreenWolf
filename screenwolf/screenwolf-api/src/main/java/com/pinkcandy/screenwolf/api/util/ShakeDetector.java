package com.pinkcandy.screenwolf.api.util;

/**
 * 摇晃检测器
 *
 * 在固定时间窗内统计横坐标的移动方向反转次数，用于识别拖动或悬停时的摇晃手势。
 * <p>
 * 只有反转次数达到要求且总位移超过幅度阈值时才判定为一次摇晃，判定成功后自动重新开始统计。
 */
public final class ShakeDetector {
    // 判定为摇晃所需的最小横向位移幅度
    private final double minAmplitude;
    // 一个时间窗内需要出现的方向反转次数
    private final int requiredReversals;
    // 统计时间窗的长度，单位为纳秒
    private final long windowNanos;
    // 单次采样可被计入的最小位移，用于过滤细微抖动
    private final double minStep;

    // 是否已开始统计，未开始时首次采样只用于记录起点
    private boolean active;
    // 当前时间窗起点的横坐标，用于计算总位移
    private double anchorX;
    // 上一次采样到的横坐标
    private double lastX;
    // 当前移动方向，1 为向右，-1 为向左，0 表示尚未确定
    private int direction;
    // 当前时间窗内已记录的方向反转次数
    private int reversals;
    // 当前时间窗的起始纳秒时间戳
    private long windowStart;

    /**
     * 校验参数
     * 三个参数必须为正数，并按幅度与反转次数推算单次采样的最小有效步长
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

    /**
     * 创建默认实例
     * 使用默认参数：幅度 48、反转 3 次、时间窗 600 毫秒
     */
    public static ShakeDetector standard() {
        return new ShakeDetector(48, 3, 600);
    }

    /**
     * 送入采样
     * 传入一次横坐标采样，反转次数与幅度同时达标时返回 true 并重新开始统计
     */
    public boolean accept(double x, long nowNanos) {
        if (!active) {
            reset(x, nowNanos);
            return false;
        }
        if (nowNanos - windowStart > windowNanos) {
            // 时间窗已过期，以当前点重新开始统计并清零反转次数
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

    /**
     * 重置统计
     * 结束当前统计并清空方向与反转计数，下次采样重新记录起点
     */
    public void reset() {
        active = false;
        reversals = 0;
        direction = 0;
    }

    /**
     * 开启新时间窗
     * 以给定坐标和时间戳作为起点
     */
    private void reset(double x, long nowNanos) {
        active = true;
        anchorX = x;
        lastX = x;
        direction = 0;
        reversals = 0;
        windowStart = nowNanos;
    }
}
