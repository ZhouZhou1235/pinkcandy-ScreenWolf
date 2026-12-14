package com.pinkcandy.screenwolf.api.entity;

/**
 * 桌面实体类型
 *
 * 用于区分实体 jar 是宠物还是物品
 */
public enum EntityKind {
    // 宠物实体
    PET("pet"),
    // 物品实体
    ITEM("item");

    // 写入信号载荷的类型名
    private final String id;

    /**
     * 创建实例
     * 记录该类型在信号与日志中使用的名称
     */
    EntityKind(String id) {
        this.id = id;
    }

    /**
     * 获取类型名
     * 返回 pet 或 item，用于信号载荷
     */
    public String id() {
        return id;
    }
}
