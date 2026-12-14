package com.pinkcandy.screenwolf.api.view;

/**
 * 宠物在屏幕上的展示接口，由主程序实现。
 *
 * <p>宠物代码只通过这个接口控制精灵、位置和窗口，不接触 JavaFX。</p>
 */
public interface PetView {
    /**
     * 切换到指定动画并循环播放。动画不存在时忽略（可通过 {@link #hasAnimation} 判断）。
     */
    void play(String animation);

    /** 当前动画名；尚未播放任何动画时可能为 {@code null}。 */
    String currentAnimation();

    /** 是否存在指定动画。 */
    boolean hasAnimation(String animation);

    /** 是否水平翻转（镜像）当前帧。 */
    void setFlipX(boolean flip);

    boolean isFlipX();

    /** 设置像素缩放倍数；运行时按整数倍做最近邻放大。 */
    void setScale(double scale);

    double scale();

    /** 把宠物窗口左上角移动到屏幕坐标。 */
    void moveTo(double screenX, double screenY);

    /**
     * 宠物当前所在屏幕的工作区。
     *
     * <p>默认返回 {@link ScreenArea#EMPTY}，桌面宠物需要屏幕边界时先判断
     * {@link ScreenArea#isEmpty()}。桌宠可以据此实现散步、贴边和抛掷。</p>
     */
    default ScreenArea workArea() {
        return ScreenArea.EMPTY;
    }

    /** 设置窗口是否始终置顶。 */
    void setAlwaysOnTop(boolean value);

    /** 设置窗口不透明度，范围 0.0–1.0。 */
    void setOpacity(double opacity);

    double x();

    double y();

    /** 窗口当前宽度（帧宽 × 缩放）。 */
    double width();

    /** 窗口当前高度（帧高 × 缩放）。 */
    double height();
}
