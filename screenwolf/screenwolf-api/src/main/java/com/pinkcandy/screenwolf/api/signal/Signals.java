package com.pinkcandy.screenwolf.api.signal;

/**
 * 信号名常量
 */
public final class Signals {

    // 通配订阅名，订阅它可以收到所有信号
    public static final String WILDCARD = "*";

    // 宿主在宠物加载完成后广播，载荷为宠物自己的 EntitySignal
    public static final String PET_SPAWNED = "pet.spawned";

    // 宿主在物品放置到桌面后广播，载荷为物品自己的 EntitySignal
    public static final String ITEM_PLACED = "item.placed";

    // 宿主在物品从桌面移除前广播，载荷为物品自己的 EntitySignal
    public static final String ITEM_REMOVED = "item.removed";

    // 物品被点击激活时广播，载荷为物品自己的 EntitySignal
    public static final String ITEM_ACTIVATED = "item.activated";

    // 可投掷物品被抛出后停稳时广播，载荷为物品落点处的 EntitySignal，附近宠物会靠近互动
    public static final String ITEM_LANDED = "item.landed";

    // 玩家在物品上按下主键（点击或开始拖拽）时广播，载荷为物品自己的 EntitySignal
    public static final String ITEM_GRABBED = "item.grabbed";

    // 可投掷物品滑动过程中每帧广播当前位置，附近的宠物会靠近或立即互动
    public static final String ITEM_MOVING = "item.moving";

    // 宠物使用物品后向该物品定向发送，载荷为宠物自己的 EntitySignal
    public static final String ITEM_USED = "item.used";

    /**
     * 禁止实例化
     * 常量类，不允许实例化
     */
    private Signals() {
    }
}
