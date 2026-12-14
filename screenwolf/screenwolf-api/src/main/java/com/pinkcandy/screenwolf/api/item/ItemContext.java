package com.pinkcandy.screenwolf.api.item;

import com.pinkcandy.screenwolf.api.entity.EntityContext;
import com.pinkcandy.screenwolf.api.view.ItemView;

/**
 * 物品运行上下文
 *
 * 在通用实体上下文基础上，把描述符与视图收窄为物品版本
 */
public interface ItemContext extends EntityContext {

    /**
     * 获取物品描述
     * 当前物品的描述信息，包含层级、交互开关与动画表
     */
    @Override
    ItemDescriptor descriptor();

    /**
     * 获取物品视图
     * 物品窗口视图，用于控制动画与窗口外观
     */
    @Override
    ItemView view();
}
