package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.entity.Entity;
import com.pinkcandy.screenwolf.api.entity.EntityContext;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.Signal;

/**
 * 宠物插件接口
 *
 * 宿主加载插件后按生命周期依次回调其中的方法。宠物是桌面实体的一种，渲染层固定为 PET。
 * <p>插件只需声明一个无参实现类，并在 pet.properties 的 main 属性或服务描述文件中登记；绝大多数宠物直接继承 AbstractPet 即可。
 * 所有回调都在 JavaFX 应用线程上调用。</p>
 */
public interface Pet extends Entity {

    /**
     * 加载回调
     * 宠物被加载时调用，用于保存运行上下文并完成初始化
     */
    void onLoad(PetContext context);

    /**
     * 每帧回调
     * deltaNanos 为距上一次调用的纳秒间隔，默认不做任何处理
     */
    default void onTick(long deltaNanos) {
    }

    /**
     * 事件回调
     * 宿主分发事件时调用，默认忽略全部事件
     */
    default void onEvent(PetEvent event) {
    }

    /**
     * 卸载回调
     * 宠物被卸载前调用，用于释放资源，默认不做任何处理
     */
    default void onUnload() {
    }

    /**
     * 获取渲染层
     * 宠物固定渲染在宠物层
     */
    @Override
    default EntityLayer layer() {
        return EntityLayer.PET;
    }

    /**
     * 加载实体
     * 把通用入口桥接到 onLoad(PetContext)
     */
    @Override
    default void load(EntityContext context) {
        onLoad((PetContext) context);
    }

    /**
     * 每帧推进
     * 把通用入口桥接到 onTick
     */
    @Override
    default void tick(long deltaNanos) {
        onTick(deltaNanos);
    }

    /**
     * 输入事件
     * 把通用入口桥接到 onEvent
     */
    @Override
    default void event(PetEvent event) {
        onEvent(event);
    }

    /**
     * 实体信号
     * 默认忽略全部信号，需要交互的宠物可订阅信号总线
     */
    @Override
    default void signal(Signal signal) {
    }

    /**
     * 卸载实体
     * 把通用入口桥接到 onUnload
     */
    @Override
    default void unload() {
        onUnload();
    }
}
