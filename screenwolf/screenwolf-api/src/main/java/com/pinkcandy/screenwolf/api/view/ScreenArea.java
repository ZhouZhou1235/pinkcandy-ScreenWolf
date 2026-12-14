package com.pinkcandy.screenwolf.api.view;

/**
 * 一块屏幕的工作区（不含任务栏、Dock 等系统保留区域）。
 *
 * <p>坐标与 {@link PetView#moveTo(double, double)} 一致，单位是逻辑像素。
 * 桌宠可以用它把散步、贴边、抛掷等行为限制在当前屏幕内。</p>
 *
 * @param x      左上角 X
 * @param y      左上角 Y
 * @param width  宽度
 * @param height 高度
 */
public record ScreenArea(double x, double y, double width, double height) {
    /** 无法获取屏幕信息时使用；宽度为 0，调用方应跳过需要边界的玩法。 */
    public static final ScreenArea EMPTY = new ScreenArea(0, 0, 0, 0);

    public ScreenArea {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("屏幕区域宽高不能为负数");
        }
    }

    public double maxX() {
        return x + width;
    }

    public double maxY() {
        return y + height;
    }

    public double centerX() {
        return x + width / 2.0;
    }

    public double centerY() {
        return y + height / 2.0;
    }

    public boolean isEmpty() {
        return width <= 0 || height <= 0;
    }

    /** 把一个宽为 {@code itemWidth} 的物体限制在本区域水平范围内。 */
    public double clampX(double value, double itemWidth) {
        double right = x + Math.max(0, width - itemWidth);
        return Math.max(x, Math.min(value, right));
    }

    /** 把一个高为 {@code itemHeight} 的物体限制在本区域垂直范围内。 */
    public double clampY(double value, double itemHeight) {
        double bottom = y + Math.max(0, height - itemHeight);
        return Math.max(y, Math.min(value, bottom));
    }
}
