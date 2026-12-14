package com.pinkcandy.screenwolf.api.entity;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.Signal;

/**
 * 桌面实体接口
 *
 * 宠物与物品的共同宿主契约。宿主只通过这里的生命周期方法驱动实体：
 * load 加载、tick 每帧推进、event 输入事件、signal 实体信号、unload 卸载。
 * <p>插件通常不直接实现本接口，而是继承 AbstractPet 或 AbstractItem（二者都继承 DesktopEntity）。
 * 所有回调都在 JavaFX 应用线程上调用。</p>
 */
public interface Entity {

    /**
     * 获取渲染层
     * 宠物固定返回 PET，物品返回背景或覆盖层
     */
    EntityLayer layer();

    /**
     * 加载实体
     * 宿主在窗口显示后调用，传入当前实体专属的上下文
     */
    void load(EntityContext context);

    /**
     * 每帧推进
     * deltaNanos 为距上一帧的纳秒间隔
     */
    void tick(long deltaNanos);

    /**
     * 输入事件
     * 宿主把窗口收到的指针与按键事件翻译为 PetEvent 后交给实体处理（宠物与物品共用）
     */
    void event(PetEvent event);

    /**
     * 实体信号
     * 订阅的信号投递到当前实体时调用
     */
    void signal(Signal signal);

    /**
     * 卸载实体
     * 宿主在关闭窗口前调用，用于释放资源
     */
    void unload();
}
