package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.entity.EntityContext;
import com.pinkcandy.screenwolf.api.view.PetView;

/**
 * 宠物运行上下文
 *
 * 在通用实体上下文基础上，把描述符与视图收窄为宠物版本
 */
public interface PetContext extends EntityContext {

    /**
     * 获取宠物描述
     * 当前宠物的描述信息，包含动画表与来源路径
     */
    @Override
    PetDescriptor descriptor();

    /**
     * 获取宠物视图
     * 宠物窗口视图，用于控制动画与窗口外观
     */
    @Override
    PetView view();
}
