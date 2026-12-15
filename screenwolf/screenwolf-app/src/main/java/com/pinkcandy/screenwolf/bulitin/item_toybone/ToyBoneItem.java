package com.pinkcandy.screenwolf.bulitin.item_toybone;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.item.AbstractItem;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.Signals;

/**
 * 内置物品 玩具骨头
 *
 * <p>自行广播吸引宠物互动的物品信号，并在被宠物使用时停止滑动、播放使用动画。</p>
 */
public final class ToyBoneItem extends AbstractItem {
    // 被拾起后 use 动画的持续时间，单位纳秒
    private long pickupNanos = 1_400_000_000L;
    // 本次被拾起的结束时刻，纳秒时间戳
    private long pickupUntilNanos;

    /**
     * 读取玩具骨头配置
     * 调用基类完成通用物品初始化后，读取被拾起时使用动画的持续时间并订阅 item.used 信号
     */
    @Override
    protected void onConfigure() {
        super.onConfigure();
        this.pickupNanos = Math.max(100L, (long) (config().getDouble("item.useSeconds", 1.4) * 1000)) * 1_000_000L;
        signals().subscribe(Signals.ITEM_USED, this::onSignal);
    }

    /**
     * 调整动画
     * 被宠物拾起期间优先播放 use 动画，其余状态交给物品基类
     */
    @Override
    protected String desiredAnimation(long nowNanos) {
        if (nowNanos < pickupUntilNanos) {
            return animationUse();
        }
        return super.desiredAnimation(nowNanos);
    }

    /**
     * 点击激活
     * 广播 item.activated，通知附近宠物靠近并拾起骨头
     */
    @Override
    protected void onItemClicked(PetEvent.Clicked event) {
        signals().broadcast(Signals.ITEM_ACTIVATED, selfSignal("activated"));
    }

    /**
     * 被抓取
     * 广播 item.grabbed，通知正在靠近的宠物停止靠近
     */
    @Override
    protected void onItemDragStarted(PetEvent.Pressed event) {
        signals().broadcast(Signals.ITEM_GRABBED, selfSignal("grabbed"));
    }

    /**
     * 每帧回调
     * 投掷滑动过程中广播当前位置，宠物进入范围后会立即靠近或触发互动
     */
    @Override
    protected void onTickItem(long deltaNanos) {
        if (isSliding()) {
            signals().broadcast(Signals.ITEM_MOVING, selfSignal("moving"));
        }
    }

    /**
     * 落点
     * 投掷停稳或原地落下时广播 item.landed，通知附近宠物靠近新落点互动
     */
    @Override
    protected void onItemLanded() {
        signals().broadcast(Signals.ITEM_LANDED, selfSignal("landed"));
    }

    /**
     * 响应信号
     * 收到定向发给自己的 item.used 时停止投掷滑行、播放 use 动画并记录拾起来源
     */
    @Override
    protected void onSignal(Signal signal) {
        if (signal == null
            || !Signals.ITEM_USED.equals(signal.name())
            || !signal.isFor(id())) {
            return;
        }
        stopSliding();
        pickupUntilNanos = input().nowNanos() + pickupNanos;
        play(animationUse());
        log("被宠物拾起：" + signal.sourceId());
    }
}
