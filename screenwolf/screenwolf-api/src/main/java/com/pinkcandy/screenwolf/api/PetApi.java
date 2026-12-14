package com.pinkcandy.screenwolf.api;

import com.pinkcandy.screenwolf.api.pet.Pet;

/**
 * 宠物 API 常量
 *
 * 集中定义插件版本号、服务描述文件与默认入口实现等约定。
 * <p>
 * API 只依赖 JDK，不引用 JavaFX、JNA 等第三方库，因此插件可以把它作为 provided 依赖单独编译。
 * 宿主读取 pet.properties 中的 schema 字段作为插件版本号，必须与本类的 API 版本一致；未配置入口类时依次回退到服务描述文件与默认实现。
 */
public final class PetApi {

    // 宠物插件 API 的当前版本号，插件声明的 schema 必须与之相同
    public static final int VERSION = 2;

    // 入口类名的服务描述文件路径，可作为 pet.properties 中 main 属性的替代
    public static final String SERVICE_FILE = "META-INF/services/" + Pet.class.getName();

    // 未配置 main 且没有服务描述文件时使用的默认宠物实现类名
    public static final String DEFAULT_PET_CLASS = "com.pinkcandy.screenwolf.api.pet.BasicPet";

    /**
     * 禁止实例化
     * 私有构造方法，避免外部创建本类对象
     */
    private PetApi() {
    }
}
