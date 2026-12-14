package com.pinkcandy.screenwolf.api.item;

import com.pinkcandy.screenwolf.api.entity.Entity;
import com.pinkcandy.screenwolf.api.entity.EntityContext;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.Signal;

/**
 * 物品插件接口
 *
 * 物品是桌面实体的另一种实现，拥有独立窗口与动画精灵，可放在背景层作装饰，也可放在覆盖层
 * 与宠物互动。宿主加载插件后按生命周期依次回调其中的方法。
 * <p>插件只需声明一个无参实现类，并在 item.properties 的 main 属性或物品服务描述文件中登记；
 * 大多数物品直接继承 AbstractItem 即可。所有回调都在 JavaFX 应用线程上调用。</p>
 */
public interface Item extends Entity {

    /**
     * 加载回调
     * 物品被放置到桌面时调用，用于保存运行上下文并完成初始化
     */
    void onLoad(ItemContext context);

    /**
     * 每帧回调
     * deltaNanos 为距上一次调用的纳秒间隔，默认不做任何处理
     */
    default void onTick(long deltaNanos) {
    }

    /**
     * 事件回调
     * 宿主分发指针与按键事件时调用，默认忽略全部事件
     */
    default void onEvent(PetEvent event) {
    }

    /**
     * 卸载回调
     * 物品从桌面移除前调用，用于释放资源，默认不做任何处理
     */
    default void onUnload() {
    }

    /**
     * 获取渲染层
     * 默认位于覆盖层，继承 AbstractItem 时返回描述中声明的层级
     */
    @Override
    default EntityLayer layer() {
        return EntityLayer.OVERLAY;
    }

    /**
     * 加载实体
     * 把通用入口桥接到 onLoad(ItemContext)
     */
    @Override
    default void load(EntityContext context) {
        onLoad((ItemContext) context);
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
     * 订阅的宠物或物品信号投递到当前物品时调用，默认忽略，子类可覆盖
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
