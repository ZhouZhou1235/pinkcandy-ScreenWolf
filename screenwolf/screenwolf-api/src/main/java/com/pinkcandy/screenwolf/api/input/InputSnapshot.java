package com.pinkcandy.screenwolf.api.input;

/**
 * 全局输入状态的只读快照。
 *
 * <p>键盘/鼠标计数是电脑级的（由主程序通过系统钩子统计），不是只统计宠物窗口内的事件。
 * 这样宠物可以做出「打字很久了，提醒休息」之类的反应。</p>
 */
public interface InputSnapshot {
    /** 程序启动以来系统范围内的键盘按下次数。 */
    long keyPressCount();

    /** 程序启动以来系统范围内的鼠标按下次数。 */
    long mousePressCount();

    /** 鼠标当前的屏幕 X 坐标。 */
    double pointerX();

    /** 鼠标当前的屏幕 Y 坐标。 */
    double pointerY();

    /** 鼠标当前是否在宠物窗口内。 */
    boolean pointerInside();

    /** 距离上一次观察到任何输入（键盘/鼠标）过去了多少毫秒。 */
    long idleMillis();

    /** 单调递增的纳秒时钟，用于计时。 */
    long nowNanos();
}
