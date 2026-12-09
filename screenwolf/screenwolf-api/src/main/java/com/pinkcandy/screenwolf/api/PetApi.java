package com.pinkcandy.screenwolf.api;

import com.pinkcandy.screenwolf.api.pet.Pet;

/**
 * 宠物 API 的版本与约定。
 *
 * <p>API 只依赖 JDK，不依赖 JavaFX、JNA 或任何第三方库，因此宠物作者可以只把
 * {@code screenwolf-api} 作为 {@code provided} 依赖来编写自己的宠物 jar。</p>
 */
public final class PetApi {
    /** 当前 API 版本；与宠物 jar 内 {@code pet.properties} 的 {@code schema} 对应。 */
    public static final int VERSION = 2;

    /** {@link java.util.ServiceLoader} 服务文件路径，可作为 {@code main} 属性的替代。 */
    public static final String SERVICE_FILE = "META-INF/services/" + Pet.class.getName();

    /** 没有声明入口类时使用的内置宠物实现。 */
    public static final String DEFAULT_PET_CLASS = "com.pinkcandy.screenwolf.api.pet.BasicPet";

    private PetApi() {
    }
}
