package com.pinkcandy.screenwolf.api.input;

/**
 * 输入状态快照
 *
 * 某一时刻的全局输入状态，插件据此感知键鼠活动与鼠标指针位置
 */
public interface InputSnapshot {

    /**
     * 获取键盘按下次数
     * 实体累计经历的键盘按下次数，会从实体存档中恢复并在运行期间继续增长
     */
    long keyPressCount();

    /**
     * 获取鼠标按下次数
     * 实体累计经历的鼠标按下次数，会从实体存档中恢复并在运行期间继续增长
     */
    long mousePressCount();

    /**
     * 获取指针横坐标
     * 鼠标指针当前所在的屏幕坐标，宠物与物品都可用它朝向指针
     */
    double pointerX();

    /**
     * 获取指针纵坐标
     * 鼠标指针当前所在的屏幕坐标
     */
    double pointerY();

    /**
     * 判断指针是否在窗口内
     * 鼠标指针当前是否位于当前实体窗口内
     */
    boolean pointerInside();

    /**
     * 获取空闲毫秒数
     * 距最近一次键鼠活动经过的毫秒数，用于判断用户是否空闲
     */

    long idleMillis();

    /**
     * 获取纳秒时间戳
     * 快照取样时的单调纳秒时间戳，与 System.nanoTime 同源
     */
    long nowNanos();
}
