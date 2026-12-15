package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.EntitySignal;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.signal.Signals;

/**
 * 宠物物品互动组件
 *
 * <p>收到物品信号后追逐并使用物品，提供抓取打断与互动冷却。</p>
 */
public final class ItemInteractionFeature implements PetFeature {
    // 所属宠物
    private AbstractPet pet;
    // 是否启用物品互动，来自 behavior.interactItems 配置
    private boolean interactItemsEnabled;
    // 走向物品的速度，单位像素每秒
    private double itemInteractSpeed;
    // 允许走向物品的最远距离，超出后忽略激活信号
    private double itemInteractRange;
    // 同一个物品的使用冷却，单位毫秒
    private long itemCooldownMillis;
    // 到达物品旁后至少保持朝向物品的时长，单位纳秒
    private long itemFacingLingerNanos;
    // 移动中的物品中心与宠物中心距离小于等于该值时立即触发互动，单位像素
    private double itemCatchDistance;
    // 正在前往使用的物品 id，为空表示没有待完成的物品互动
    private String pendingItemId;
    // 等待互动的物品中心横坐标，用于朝向
    private double pendingItemX;
    // 物品互动期间锁定朝向的截止时刻，纳秒时间戳；Long.MAX_VALUE 表示正在前往物品途中
    private long itemFacingUntilNanos;

    @Override
    public void attach(AbstractPet pet) {
        this.pet = pet;
    }

    /**
     * 读取配置并订阅物品信号
     */
    @Override
    public void onConfigure() {
        PetConfig config = pet.featureConfig();
        this.interactItemsEnabled = config.getBoolean("behavior.interactItems", true);
        this.itemInteractSpeed = Math.max(12.0, config.getDouble("behavior.itemInteractSpeed", 600.0));
        this.itemInteractRange = Math.max(0.0, config.getDouble("behavior.itemInteractRange", 600.0));
        this.itemCooldownMillis = Math.max(0L, (long) (config.getDouble("behavior.itemCooldownSeconds", 1.5) * 1000));
        this.itemFacingLingerNanos = (long) (Math.max(0.0, config.getDouble("behavior.itemFacingSeconds", 2.0)) * 1_000_000_000L);
        this.itemCatchDistance = Math.max(0.0, config.getDouble("behavior.itemCatchDistance", 72.0));

        if (interactItemsEnabled) {
            SignalBus bus = pet.featureSignals();
            bus.subscribe(Signals.ITEM_ACTIVATED, this::onSignal);
            bus.subscribe(Signals.ITEM_LANDED, this::onSignal);
            bus.subscribe(Signals.ITEM_MOVING, this::onSignal);
            bus.subscribe(Signals.ITEM_GRABBED, this::onSignal);
            bus.subscribe(Signals.ITEM_REMOVED, this::onSignal);
        }
    }

    /**
     * 主键按下时取消正在进行的物品互动
     */
    @Override
    public void onPressed(PetEvent.Pressed event) {
        if (event.button() == PetEvent.Button.PRIMARY) {
            pendingItemId = null;
            itemFacingUntilNanos = 0L;
        }
    }

    /**
     * 正在前往或使用物品时锁定朝向
     */
    @Override
    public boolean facingLocked(long nowNanos) {
        return pendingItemId != null || nowNanos < itemFacingUntilNanos;
    }

    /**
     * 行走到达物品旁后完成互动
     */
    @Override
    public void onWalkFinished(long nowNanos) {
        finishItemInteraction(nowNanos);
    }

    /**
     * 卸载前清除未完成的物品互动
     */
    @Override
    public void onUnload() {
        pendingItemId = null;
        itemFacingUntilNanos = 0L;
        if (pet != null) {
            pet.stopMoving();
        }
    }

    /**
     * 处理物品互动信号
     */
    @Override
    public void onSignal(Signal signal) {
        if (!interactItemsEnabled || signal == null) {
            return;
        }
        if (Signals.ITEM_ACTIVATED.equals(signal.name()) || Signals.ITEM_LANDED.equals(signal.name())) {
            onItemActivatedSignal(signal);
        } else if (Signals.ITEM_MOVING.equals(signal.name())) {
            onItemMovingSignal(signal);
        } else if (Signals.ITEM_GRABBED.equals(signal.name())) {
            onItemGrabbedSignal(signal);
        } else if (Signals.ITEM_REMOVED.equals(signal.name())) {
            onItemRemovedSignal(signal);
        }
    }

    /**
     * 处理移动中的物品信号
     */
    private void onItemMovingSignal(Signal signal) {
        if (!interactItemsEnabled || !(signal.payload() instanceof EntitySignal item)) {
            return;
        }
        if (!"item".equals(item.kind()) || item.entityId().equals(pet.featureId())) {
            return;
        }
        if (pet.isDragging() || pet.isDizzy()) {
            return;
        }
        if (!pet.featureReady("item-use:" + item.entityId())) {
            return;
        }
        double petCenterX = pet.view().x() + pet.view().width() / 2.0;
        double petCenterY = pet.view().y() + pet.view().height() / 2.0;
        double distance = Math.hypot(item.centerX() - petCenterX, item.centerY() - petCenterY);
        if (distance > itemInteractRange) {
            if (item.entityId().equals(pendingItemId)) {
                pendingItemId = null;
                itemFacingUntilNanos = 0L;
                pet.stopMoving();
            }
            return;
        }
        if (distance <= itemCatchDistance) {
            catchMovingItem(item);
        } else {
            startItemInteraction(item);
        }
    }

    /**
     * 立即与移动中的物品互动
     */
    private void catchMovingItem(EntitySignal item) {
        long now = pet.featureInput().nowNanos();
        String itemId = item.entityId();
        if (pet.featureCooldown("item-use:" + itemId, itemCooldownMillis)) {
            return;
        }
        pendingItemId = null;
        pet.stopMoving();
        pet.faceTo(item.centerX());
        pet.touch();
        itemFacingUntilNanos = Math.max(pet.touchUntilNanos(), now + itemFacingLingerNanos);
        sendItemUsed(itemId);
    }

    /**
     * 处理物品被点击或拖拽的信号
     */
    private void onItemGrabbedSignal(Signal signal) {
        if (pendingItemId == null
            || !(signal.payload() instanceof EntitySignal item)
            || !"item".equals(item.kind())
            || !pendingItemId.equals(item.entityId())) {
            return;
        }
        String itemId = pendingItemId;
        pendingItemId = null;
        itemFacingUntilNanos = 0L;
        pet.stopMoving();
        pet.featureCooldown("item-use:" + itemId, Math.max(1000L, itemCooldownMillis));
    }

    /**
     * 处理物品激活或落点信号
     */
    private void onItemActivatedSignal(Signal signal) {
        if (!interactItemsEnabled || !(signal.payload() instanceof EntitySignal item)) {
            return;
        }
        if (!"item".equals(item.kind()) || item.entityId().equals(pet.featureId())) {
            return;
        }
        if (pet.isDragging() || pet.isDizzy()) {
            return;
        }
        if (!pet.featureReady("item-use:" + item.entityId())) {
            return;
        }
        startItemInteraction(item);
    }

    /**
     * 处理物品移除信号
     */
    private void onItemRemovedSignal(Signal signal) {
        if (pendingItemId != null
            && signal.payload() instanceof EntitySignal item
            && pendingItemId.equals(item.entityId())) {
            pendingItemId = null;
            itemFacingUntilNanos = 0L;
            pet.stopMoving();
        }
    }

    /**
     * 开始走向物品
     */
    private void startItemInteraction(EntitySignal item) {
        double petCenterX = pet.view().x() + pet.view().width() / 2.0;
        double petCenterY = pet.view().y() + pet.view().height() / 2.0;
        double distance = Math.hypot(item.centerX() - petCenterX, item.centerY() - petCenterY);
        if (distance > itemInteractRange) {
            return;
        }
        double targetX = item.centerX() - pet.view().width() / 2.0;
        double targetY = item.bottom() - pet.view().height();
        pendingItemId = item.entityId();
        pendingItemX = item.centerX();
        itemFacingUntilNanos = Long.MAX_VALUE;
        pet.faceTo(pendingItemX);
        pet.walkTo(targetX, targetY, itemInteractSpeed);
    }

    /**
     * 完成物品互动
     */
    private void finishItemInteraction(long now) {
        String itemId = pendingItemId;
        pendingItemId = null;
        if (itemId == null) {
            itemFacingUntilNanos = 0L;
            return;
        }
        if (pet.featureCooldown("item-use:" + itemId, itemCooldownMillis)) {
            itemFacingUntilNanos = 0L;
            return;
        }
        pet.touch();
        itemFacingUntilNanos = Math.max(pet.touchUntilNanos(), now + itemFacingLingerNanos);
        sendItemUsed(itemId);
    }

    /**
     * 发送使用物品信号
     */
    private void sendItemUsed(String itemId) {
        EntitySignal self = new EntitySignal(
            pet.featureId(),
            "pet",
            "used",
            pet.view().x(),
            pet.view().y(),
            pet.view().width(),
            pet.view().height()
        );
        pet.featureSignals().sendTo(itemId, Signals.ITEM_USED, self);
        pet.notifyItemInteracted(itemId);
        pet.featureLog("与物品互动：" + itemId);
    }
}
