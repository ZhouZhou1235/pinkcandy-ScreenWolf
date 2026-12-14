package com.pinkcandy.screenwolf.api.view;

/**
 * 屏幕区域
 *
 * 屏幕的工作区，x、y 为左上角屏幕坐标，width、height 为区域宽高，不含任务栏等系统保留区域
 */
public record ScreenArea(double x, double y, double width, double height) {

    // 无法获取屏幕信息时使用的空区域，宽高均为 0
    public static final ScreenArea EMPTY = new ScreenArea(0, 0, 0, 0);

    /**
     * 校验宽高
     * 紧凑构造方法，保证宽高不为负数
     */
    public ScreenArea {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("屏幕区域宽高不能为负数");
        }
    }

    /**
     * 获取右边界
     * 区域右边界所在的横坐标
     */
    public double maxX() {
        return x + width;
    }

    /**
     * 获取下边界
     * 区域下边界所在的纵坐标
     */
    public double maxY() {
        return y + height;
    }

    /**
     * 获取中心横坐标
     * 区域中心点的横坐标
     */
    public double centerX() {
        return x + width / 2.0;
    }

    /**
     * 获取中心纵坐标
     * 区域中心点的纵坐标
     */
    public double centerY() {
        return y + height / 2.0;
    }

    /**
     * 判断是否为空
     * 区域的宽或高小于等于零
     */
    public boolean isEmpty() {
        return width <= 0 || height <= 0;
    }

    /**
     * 限制横坐标
     * 把横坐标限制在区域横向可容纳的范围内，itemWidth 为要放入的元素宽度
     */
    public double clampX(double value, double itemWidth) {
        double right = x + Math.max(0, width - itemWidth);
        return Math.max(x, Math.min(value, right));
    }

    /**
     * 限制纵坐标
     * 把纵坐标限制在区域纵向可容纳的范围内，itemHeight 为要放入的元素高度
     */
    public double clampY(double value, double itemHeight) {
        double bottom = y + Math.max(0, height - itemHeight);
        return Math.max(y, Math.min(value, bottom));
    }
}
