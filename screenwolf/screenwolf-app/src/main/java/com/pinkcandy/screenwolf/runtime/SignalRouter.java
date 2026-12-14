package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalListener;
import com.pinkcandy.screenwolf.api.signal.Signals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 信号路由器
 *
 * <p>宿主侧的实体信号总线实现：保存全部实体的订阅关系，把实体发出的信号先放入队列，
 * 再在受控时机（每帧结束、输入事件处理完、实体加载或移除之后）调用 {@link #flush()} 统一投递。</p>
 *
 * <p>投递规则：信号名精确匹配的订阅者与订阅通配符的订阅者都能收到；定向信号只投递给目标实体；
 * 广播信号目标为空，所有订阅者都能收到。投递过程中产生的新信号继续进入同一轮队列，
 * 单轮投递数量超过上限时丢弃剩余信号并记录日志，避免两个实体互相触发形成死循环。</p>
 *
 * <p>全部方法只在 JavaFX 应用线程调用，因此直接使用普通集合。</p>
 */
final class SignalRouter {
    // 单轮 flush 允许的最大投递次数，防止信号循环触发耗尽资源
    private static final int MAX_DELIVERIES_PER_FLUSH = 4096;

    // 订阅记录，保存订阅者 id、信号名与监听器
    private record Subscription(String subscriberId, String name, SignalListener listener) {
    }

    // 已注册的实体会话，按 id 查找，用于投递信号
    private final Map<String, EntitySession> sessions = new LinkedHashMap<>();
    // 信号名到订阅列表的映射，通配符订阅存在 Signals.WILDCARD 下
    private final Map<String, List<Subscription>> subscriptions = new HashMap<>();
    // 待投递的信号队列
    private final ArrayDeque<Signal> queue = new ArrayDeque<>();
    // 是否正在投递，避免 flush 重入
    private boolean flushing;
    // 日志回调，允许为 null
    private final Consumer<String> logger;

    /**
     * 创建路由器
     * 保存日志回调，订阅表与队列初始为空
     */
    SignalRouter(Consumer<String> logger) {
        this.logger = logger;
    }

    /**
     * 注册实体会话
     * 同一 id 已存在时抛出 IllegalArgumentException，供运行时在启动阶段拒绝重复实体
     */
    void register(EntitySession session) {
        Objects.requireNonNull(session, "session");
        if (sessions.putIfAbsent(session.id(), session) != null) {
            throw new IllegalArgumentException("实体 id 重复：" + session.id());
        }
    }

    /**
     * 注销实体会话
     * 只移除与传入会话相同的注册项及其全部订阅，避免同 id 的失败会话误删其他实体；
     * 实体卸载后不再收到任何信号
     */
    void unregister(EntitySession session) {
        if (session == null) {
            return;
        }
        String id = session.id();
        if (sessions.get(id) != session) {
            return;
        }
        sessions.remove(id);
        removeSubscriptions(id);
    }

    /**
     * 判断会话是否存在
     * 是否已有使用该 id 的已注册会话
     */
    boolean hasSession(String id) {
        return sessions.containsKey(id);
    }

    /**
     * 添加订阅
     * 同一订阅者、信号名与监听器重复订阅时只保留一次
     */
    void subscribe(String subscriberId, String name, SignalListener listener) {
        Objects.requireNonNull(subscriberId, "subscriberId");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("信号名不能为空");
        }
        Objects.requireNonNull(listener, "listener");
        List<Subscription> list = subscriptions.computeIfAbsent(name, key -> new ArrayList<>());
        for (Subscription existing : list) {
            if (existing.subscriberId().equals(subscriberId) && existing.listener() == listener) {
                return;
            }
        }
        list.add(new Subscription(subscriberId, name, listener));
    }

    /**
     * 取消订阅
     * 只移除指定信号名、订阅者与监听器对应的记录
     */
    void unsubscribe(String subscriberId, String name, SignalListener listener) {
        List<Subscription> list = subscriptions.get(name);
        if (list == null) {
            return;
        }
        list.removeIf(sub -> sub.subscriberId().equals(subscriberId) && sub.listener() == listener);
        if (list.isEmpty()) {
            subscriptions.remove(name);
        }
    }

    /**
     * 清除某实体的全部订阅
     * 供实体卸载时调用
     */
    void removeSubscriptions(String subscriberId) {
        for (List<Subscription> list : subscriptions.values()) {
            list.removeIf(sub -> sub.subscriberId().equals(subscriberId));
        }
        subscriptions.values().removeIf(List::isEmpty);
    }

    /**
     * 发送信号
     * 只入队不立即投递，等待 flush 统一分发
     */
    void send(Signal signal) {
        if (signal != null) {
            queue.addLast(signal);
        }
    }

    /**
     * 丢弃待投递信号
     * 停止游戏时清理残留队列
     */
    void dropPending() {
        queue.clear();
    }

    /**
     * 重置路由器
     * 停止游戏时清空全部会话、订阅与待投递信号，避免运行时保留已卸载实体的引用
     */
    void reset() {
        sessions.clear();
        subscriptions.clear();
        queue.clear();
        flushing = false;
    }

    /**
     * 投递队列中的全部信号
     * 正在投递时直接返回；单轮投递次数超过上限时丢弃剩余信号并记录日志
     */
    void flush() {
        if (flushing) {
            return;
        }
        flushing = true;
        int delivered = 0;
        try {
            while (!queue.isEmpty()) {
                if (++delivered > MAX_DELIVERIES_PER_FLUSH) {
                    log("信号投递数量超过上限，已丢弃 " + queue.size() + " 条待投递信号");
                    queue.clear();
                    break;
                }
                Signal signal = queue.pollFirst();
                deliver(signal);
            }
        } finally {
            flushing = false;
        }
    }

    /**
     * 投递单个信号
     * 先通知精确订阅者，再通知通配符订阅者
     */
    private void deliver(Signal signal) {
        deliverTo(subscriptions.get(signal.name()), signal);
        if (!Signals.WILDCARD.equals(signal.name())) {
            deliverTo(subscriptions.get(Signals.WILDCARD), signal);
        }
    }

    /**
     * 投递给一组订阅者
     * 跳过不匹配目标 id 的记录，复制列表后再遍历以允许回调中修改订阅
     */
    private void deliverTo(List<Subscription> list, Signal signal) {
        if (list == null || list.isEmpty()) {
            return;
        }
        for (Subscription subscription : List.copyOf(list)) {
            if (!signal.isFor(subscription.subscriberId())) {
                continue;
            }
            EntitySession session = sessions.get(subscription.subscriberId());
            if (session != null) {
                session.deliverSignal(signal);
            }
        }
    }

    /**
     * 输出日志
     * 交给外部回调，回调缺失时静默丢弃
     */
    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }
}
