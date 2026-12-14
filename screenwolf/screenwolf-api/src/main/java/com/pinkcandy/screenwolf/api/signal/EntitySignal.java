package com.pinkcandy.screenwolf.api.signal;

/**
 * 实体信号载荷
 *
 * 描述发送信号的实体在屏幕上的身份与位置，作为信号 payload 使用。
 * x、y 为实体窗口左上角的屏幕坐标，width、height 为窗口显示尺寸。
 *
 * @param entityId 实体 id
 * @param kind 实体类型名，pet 或 item
 * @param action 动作名，如 activated、placed、used
 * @param x 窗口左上角横坐标
 * @param y 窗口左上角纵坐标
 * @param width 窗口显示宽度
 * @param height 窗口显示高度
 */
public record EntitySignal(
    String entityId,
    String kind,
    String action,
    double x,
    double y,
    double width,
    double height
) {

    /**
     * 计算中心横坐标
     * 实体窗口中心的屏幕横坐标
     */
    public double centerX() {
        return x + width / 2.0;
    }

    /**
     * 计算中心纵坐标
     * 实体窗口中心的屏幕纵坐标
     */
    public double centerY() {
        return y + height / 2.0;
    }

    /**
     * 计算底边纵坐标
     * 实体窗口底边的屏幕纵坐标，宠物站到物品旁时用来对齐脚底
     */
    public double bottom() {
        return y + height;
    }
}
