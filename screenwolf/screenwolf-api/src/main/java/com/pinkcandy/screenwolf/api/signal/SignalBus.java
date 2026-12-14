package com.pinkcandy.screenwolf.api.signal;

/**
 * 信号总线
 *
 * 每个实体通过上下文获得自己的总线视图：发送时宿主自动把来源写成当前实体 id，
 * 订阅只对当前实体生效，实体卸载时宿主会清理它的全部订阅。
 * <p>信号先进入宿主队列，在每帧结束或一次输入事件处理完后统一投递，投递过程中新产生的信号
 * 会在同一轮队列中继续派发，并设置数量上限避免循环触发拖垮程序。</p>
 */
public interface SignalBus {

    /**
     * 发送信号
     * 来源 id 会被宿主改写为当前实体 id，定向信号只投递给目标实体
     */
    void send(Signal signal);

    /**
     * 广播信号
     * 向所有订阅该名称的实体发送，载荷可以为 null
     */
    default void broadcast(String name, Object payload) {
        send(Signal.broadcast(name, "", payload));
    }

    /**
     * 定向发送信号
     * 只投递给 id 等于 targetId 的实体
     */
    default void sendTo(String targetId, String name, Object payload) {
        send(Signal.direct(name, "", targetId, payload));
    }

    /**
     * 订阅信号
     * 信号名传 {@link Signals#WILDCARD} 可接收全部信号；同一监听器重复订阅只保留一次
     */
    void subscribe(String name, SignalListener listener);

    /**
     * 取消订阅
     * 移除指定信号名下的该监听器
     */
    void unsubscribe(String name, SignalListener listener);

    /**
     * 清空订阅
     * 移除当前实体的全部订阅，宿主在实体卸载时也会自动调用
     */
    void clear();
}
