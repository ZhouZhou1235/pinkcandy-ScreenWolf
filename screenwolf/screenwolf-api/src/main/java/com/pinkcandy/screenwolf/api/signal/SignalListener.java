package com.pinkcandy.screenwolf.api.signal;

/**
 * 信号监听器
 *
 * 订阅某个信号名后，每当有匹配的信号投递给当前实体时被调用。
 * 回调在 JavaFX 应用线程上执行，抛出的异常会被宿主记录日志而不会中断其他订阅者。
 */
@FunctionalInterface
public interface SignalListener {

    /**
     * 处理信号
     * 收到订阅的信号时调用，signal 的 sourceId 为发送方实体 id
     */
    void onSignal(Signal signal);
}
