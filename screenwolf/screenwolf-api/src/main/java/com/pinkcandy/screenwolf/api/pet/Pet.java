package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;

/**
 * 宠物插件接口
 *
 * 宿主加载插件后按生命周期依次回调其中的方法。
 * <p>
 * 插件只需声明一个无参实现类，并在 pet.properties 的 main 属性或服务描述文件中登记；绝大多数宠物直接继承 AbstractPet 即可。
 * 所有回调都在 JavaFX 应用线程上调用。
 */
public interface Pet {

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
}
