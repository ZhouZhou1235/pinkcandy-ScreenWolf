package com.pinkcandy.screenwolf.api.view;

/**
 * 实体视图
 *
 * 宠物与物品共用的窗口视图接口，插件通过它控制动画、朝向、缩放、位置与窗口外观
 */
public interface EntityView {

    /**
     * 播放动画
     * 切换到指定动画并从头播放，动画不存在或与当前动画相同时不做任何处理
     */
    void play(String animation);

    /**
     * 获取当前动画
     * 尚未播放任何动画时可能为 null
     */
    String currentAnimation();

    /**
     * 判断动画是否存在
     * 检查是否存在指定名称的动画资源
     */
    boolean hasAnimation(String animation);

    /**
     * 设置水平翻转
     * 用于让实体面朝左或朝右
     */
    void setFlipX(boolean flip);

    /**
     * 判断是否翻转
     * 当前是否处于水平翻转状态
     */
    boolean isFlipX();

    /**
     * 设置缩放比例
     * 实现按最近邻放大并把过小的值限制到允许的下限
     */
    void setScale(double scale);

    /**
     * 获取缩放比例
     * 当前的显示缩放比例
     */
    double scale();

    /**
     * 移动窗口
     * 把实体窗口移动到指定的屏幕坐标，超出屏幕边界时由实现自动收回
     */
    void moveTo(double screenX, double screenY);

    /**
     * 获取工作区域
     * 实体所在屏幕的可用工作区域，默认实现返回空区域表示未提供该信息
     */
    default ScreenArea workArea() {
        return ScreenArea.EMPTY;
    }

    /**
     * 设置窗口置顶
     * 实体窗口是否始终显示在其他窗口之上
     */
    void setAlwaysOnTop(boolean value);

    /**
     * 设置不透明度
     * 取值 0 到 1，超出范围时由实现截断
     */
    void setOpacity(double opacity);

    /**
     * 获取窗口横坐标
     * 实体窗口左上角的屏幕横坐标
     */
    double x();

    /**
     * 获取窗口纵坐标
     * 实体窗口左上角的屏幕纵坐标
     */
    double y();

    /**
     * 获取窗口宽度
     * 实体窗口的显示宽度，由动画帧宽乘以缩放比例得到
     */
    double width();

    /**
     * 获取窗口高度
     * 实体窗口的显示高度，由动画帧高乘以缩放比例得到
     */
    double height();
}
