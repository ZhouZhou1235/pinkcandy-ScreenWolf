package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;

/**
 * 宠物 jar 的入口接口（SPI）。
 *
 * <p>一个宠物 jar 只需要声明一个无参实现类，并在 {@code pet.properties} 的
 * {@code main} 属性或 {@code META-INF/services/} 中登记。绝大多数宠物继承
 * {@link AbstractPet} 即可，不需要直接实现本接口。</p>
 *
 * <p>所有回调都在 JavaFX 应用线程上调用。</p>
 */
public interface Pet {
    /** 宠物被加载后调用一次。 */
    void onLoad(PetContext context);

    /** 每帧调用，{@code deltaNanos} 是距上一帧的纳秒数。 */
    default void onTick(long deltaNanos) {
    }

    /** 收到交互事件时调用。 */
    default void onEvent(PetEvent event) {
    }

    /** 宠物被卸载前调用一次，用于保存数据和释放资源。 */
    default void onUnload() {
    }
}
