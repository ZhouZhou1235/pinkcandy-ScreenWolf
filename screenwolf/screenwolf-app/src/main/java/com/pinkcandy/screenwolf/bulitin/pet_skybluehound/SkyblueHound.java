package com.pinkcandy.screenwolf.bulitin.pet_skybluehound;

import com.pinkcandy.screenwolf.api.pet.AbstractPet;
import com.pinkcandy.screenwolf.api.pet.BubbleFeature;
import com.pinkcandy.screenwolf.api.pet.ContextMenuFeature;
import com.pinkcandy.screenwolf.api.pet.FollowFeature;
import com.pinkcandy.screenwolf.api.pet.ItemInteractionFeature;

/**
 * 内置宠物 蓝狗
 *
 * <p>构造时组合物品互动、跟随我、气泡与右键菜单组件。</p>
 */
public final class SkyblueHound extends AbstractPet {

    /**
     * 装配蓝狗的能力组件
     * 物品互动负责追随并拾起物品，跟随我负责朝鼠标移动，气泡负责自定义气泡与触发概率，
     * 右键菜单把跟随我、气泡与信息窗口连接起来
     */
    public SkyblueHound() {
        FollowFeature follow = new FollowFeature();
        BubbleFeature bubble = new BubbleFeature();
        addFeature(new ItemInteractionFeature());
        addFeature(follow);
        addFeature(bubble);
        addFeature(new ContextMenuFeature(follow, bubble));
        addFeature(new OperationReportFeature());
    }
}
