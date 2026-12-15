package com.pinkcandy.screenwolf.api.signal;

import java.util.Objects;

/**
 * 实体信号
 *
 * @param name 信号名，不能为空白
 * @param sourceId 发送方实体 id，由宿主填写
 * @param targetId 目标实体 id，空字符串表示广播
 * @param payload 附带载荷，可以为 null
 */
public record Signal(String name, String sourceId, String targetId, Object payload) {

    /**
     * 校验并补全
     * 信号名不能为空白，来源与目标为空时补为空字符串
     */
    public Signal {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("信号名不能为空");
        }
        sourceId = sourceId == null ? "" : sourceId;
        targetId = targetId == null ? "" : targetId;
    }

    /**
     * 创建广播信号
     * 目标为空字符串，所有订阅该名称的实体都会收到
     */
    public static Signal broadcast(String name, String sourceId, Object payload) {
        return new Signal(name, sourceId, "", payload);
    }

    /**
     * 创建定向信号
     * 只有 id 等于 targetId 的订阅者会收到
     */
    public static Signal direct(String name, String sourceId, String targetId, Object payload) {
        Objects.requireNonNull(targetId, "targetId");
        return new Signal(name, sourceId, targetId, payload);
    }

    /**
     * 判断是否广播
     * 目标为空时是广播信号
     */
    public boolean isBroadcast() {
        return targetId.isEmpty();
    }

    /**
     * 判断是否发给指定实体
     * 广播信号对任意实体都为真，定向信号只匹配目标 id
     */
    public boolean isFor(String entityId) {
        return targetId.isEmpty() || targetId.equals(entityId);
    }
}
