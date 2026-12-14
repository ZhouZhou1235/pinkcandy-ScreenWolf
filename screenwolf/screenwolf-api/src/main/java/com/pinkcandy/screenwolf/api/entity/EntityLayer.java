package com.pinkcandy.screenwolf.api.entity;

/**
 * 实体渲染层
 *
 * 宿主按固定顺序渲染各层窗口：先背景物品，再宠物，最后覆盖物品。
 * 宠物始终位于 {@link #PET} 层，物品通过 item.properties 的 layer 选择
 * {@link #BACKGROUND}（如狗窝）或 {@link #OVERLAY}（如玩具骨头）。
 */
public enum EntityLayer {
    // 背景物品层，显示在宠物下方
    BACKGROUND,
    // 宠物层，宠物固定位于该层
    PET,
    // 覆盖物品层，显示在宠物上方
    OVERLAY
}
