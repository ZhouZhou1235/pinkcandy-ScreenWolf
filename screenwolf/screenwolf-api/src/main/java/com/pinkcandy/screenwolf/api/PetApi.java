package com.pinkcandy.screenwolf.api;

import com.pinkcandy.screenwolf.api.item.Item;
import com.pinkcandy.screenwolf.api.pet.Pet;

/**
 * 插件 API 常量
 *
 * 集中定义插件版本号、服务描述文件与默认入口实现等约定。
 * <p>
 * API 只依赖 JDK，不引用 JavaFX、JNA 等第三方库，因此插件可以把它作为 provided 依赖单独编译。
 * 宿主读取实体配置中的 schema 字段作为插件版本号，必须与本类的 API 版本一致；未配置入口类时，
 * 宠物依次回退到宠物服务描述文件与 BasicPet，物品依次回退到物品服务描述文件与 BasicItem。
 */
public final class PetApi {

    // 插件 API 的固定版本号，实体配置声明的 schema 必须与之相同
    public static final int VERSION = 2;

    // 宠物入口类名的服务描述文件路径，可作为 pet.properties 中 main 属性的替代
    public static final String SERVICE_FILE = "META-INF/services/" + Pet.class.getName();

    // 物品入口类名的服务描述文件路径，可作为 item.properties 中 main 属性的替代
    public static final String ITEM_SERVICE_FILE = "META-INF/services/" + Item.class.getName();

    // 未配置 main 且没有宠物服务描述文件时使用的默认宠物实现类名
    public static final String DEFAULT_PET_CLASS = "com.pinkcandy.screenwolf.api.pet.BasicPet";

    // 未配置 main 且没有物品服务描述文件时使用的默认物品实现类名
    public static final String DEFAULT_ITEM_CLASS = "com.pinkcandy.screenwolf.api.item.BasicItem";

    /**
     * 禁止实例化
     * 私有构造方法，避免外部创建本类对象
     */
    private PetApi() {
    }
}
