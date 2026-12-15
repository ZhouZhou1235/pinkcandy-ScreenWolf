package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.Signal;

/**
 * 宠物能力组件
 *
 * <p>可选玩法的组合扩展点，由具体宠物按需装配，生命周期、事件、信号和动画钩子由宠物基类驱动。</p>
 */
public interface PetFeature {

    /**
     * 绑定宠物
     * 组件被加入宠物时调用，保存宠物引用以便后续访问视图、输入与存档
     */
    default void attach(AbstractPet pet) {
    }

    /**
     * 读取配置
     * 在宠物基类完成自身配置后调用
     */
    default void onConfigure() {
    }

    /**
     * 每帧推进
     * 在宠物基类完成动画刷新后、调用 onTickPet 前调用
     */
    default void onTick(long deltaNanos, long nowNanos) {
    }

    /**
     * 主键按下
     */
    default void onPressed(PetEvent.Pressed event) {
    }

    /**
     * 拖拽中
     */
    default void onDragged(PetEvent.Dragged event) {
    }

    /**
     * 主键松开
     */
    default void onReleased(PetEvent.Released event) {
    }

    /**
     * 滚轮滚动
     */
    default void onWheel(PetEvent.Wheel event) {
    }

    /**
     * 点击
     * 基类处理完点击且未处于长按或拖拽收尾时调用
     */
    default void onClicked(PetEvent.Clicked event) {
    }

    /**
     * 长按
     */
    default void onLongPress(PetEvent.Released event, long heldMillis) {
    }

    /**
     * 收到实体信号
     */
    default void onSignal(Signal signal) {
    }

    /**
     * 宠物完成一次物品互动
     */
    default void onItemInteracted(String itemId) {
    }

    /**
     * 行走结束
     * 定时行走到达目标点时调用
     */
    default void onWalkFinished(long nowNanos) {
    }

    /**
     * 判断朝向是否被本组件锁定
     */
    default boolean facingLocked(long nowNanos) {
        return false;
    }

    /**
     * 提供动画
     * 返回非 null 表示本组件希望覆盖当前动画，多个组件按装配顺序优先
     */
    default String desiredAnimation(long nowNanos) {
        return null;
    }

    /**
     * 卸载前清理
     */
    default void onUnload() {
    }
}
