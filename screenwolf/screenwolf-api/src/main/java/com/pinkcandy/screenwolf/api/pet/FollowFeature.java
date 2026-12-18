package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.Signal;

import java.util.Locale;

/**
 * 宠物跟随我组件
 *
 * <p>开启后朝鼠标移动并保持距离，遇到其它交互事件时自动关闭。</p>
 */
public final class FollowFeature implements PetFeature {
    // 所属宠物
    private AbstractPet pet;
    // 是否开启跟随我
    private boolean followEnabled;
    // 跟随我时与鼠标保持的距离，单位像素
    private double keepDistance;
    // 跟随我的移动速度，单位像素每秒
    private double speed;

    @Override
    public void attach(AbstractPet pet) {
        this.pet = pet;
    }

    /**
     * 读取跟随参数
     */
    @Override
    public void onConfigure() {
        this.keepDistance = Math.max(0.0, pet.featureConfig().getDouble("behavior.followKeepDistance", 140.0));
        this.speed = Math.max(1.0, pet.featureConfig().getDouble("behavior.followSpeed", 420.0));
    }

    /**
     * 每帧推进跟随移动
     */
    @Override
    public void onTick(long deltaNanos, long nowNanos) {
        if (!isFollowMeMoving()) {
            return;
        }
        double dt = Math.max(0.0, Math.min(0.05, deltaNanos / 1_000_000_000.0));
        if (dt <= 0.0) {
            return;
        }
        double centerX = pet.view().x() + pet.view().width() / 2.0;
        double centerY = pet.view().y() + pet.view().height() / 2.0;
        double pointerX = pet.featureInput().pointerX();
        double pointerY = pet.featureInput().pointerY();
        double dx = pointerX - centerX;
        double dy = pointerY - centerY;
        double distance = Math.hypot(dx, dy);
        if (distance <= keepDistance || distance <= 0.0001) {
            return;
        }
        double step = Math.min(speed * dt, distance - keepDistance);
        if (step <= 0.0) {
            return;
        }
        pet.moveBy(dx / distance * step, dy / distance * step);
        pet.faceTo(pointerX);
    }

    /**
     * 跟随移动时提供行走动画
     */
    @Override
    public String desiredAnimation(long nowNanos) {
        return isFollowMeMoving() ? pet.animationWalk() : null;
    }

    /**
     * 主键按下视为点击或拖拽，关闭跟随我
     */
    @Override
    public void onPressed(PetEvent.Pressed event) {
        if (event.button() == PetEvent.Button.PRIMARY) {
            stopFollowing("点击或拖拽宠物");
        }
    }

    /**
     * 滚轮滚动关闭跟随我
     */
    @Override
    public void onWheel(PetEvent.Wheel event) {
        stopFollowing("滚动滚轮");
    }

    /**
     * 点击宠物关闭跟随我
     */
    @Override
    public void onClicked(PetEvent.Clicked event) {
        if (event.button() == PetEvent.Button.PRIMARY) {
            stopFollowing("点击宠物");
        }
    }

    /**
     * 物品互动等信号关闭跟随我
     */
    @Override
    public void onSignal(Signal signal) {
        if (signal != null && signal.name() != null && signal.name().startsWith("item.")) {
            stopFollowing("物品互动");
        }
    }

    /**
     * 判断当前平台是否支持跟随我
     * Linux 下全局鼠标位置在 Wayland 等环境下无法稳定获取，因此禁用该功能
     */
    public static boolean isSupported() {
        String os = System.getProperty("os.name", "");
        return !os.toLowerCase(Locale.ROOT).contains("linux");
    }

    /**
     * 切换跟随我
     */
    public void toggleFollow() {
        if (!isSupported()) {
            followEnabled = false;
            pet.featureLog("跟随我：当前系统不支持");
            return;
        }
        followEnabled = !followEnabled;
        pet.featureLog("跟随我：" + (followEnabled ? "开启" : "关闭"));
    }

    /**
     * 判断是否开启跟随我
     */
    public boolean isFollowing() {
        return followEnabled && isSupported();
    }

    /**
     * 关闭跟随我并记录原因
     */
    public void stopFollowing(String reason) {
        if (!followEnabled) {
            return;
        }
        followEnabled = false;
        pet.featureLog("跟随我：关闭（" + reason + "）");
    }

    /**
     * 判断跟随我是否正在移动
     */
    private boolean isFollowMeMoving() {
        return followEnabled
            && isSupported()
            && !pet.isResting()
            && !pet.isDragging()
            && !pet.isDizzy()
            && !pet.isMoving()
            && pet.distanceToPointer() > keepDistance + 0.5;
    }
}
