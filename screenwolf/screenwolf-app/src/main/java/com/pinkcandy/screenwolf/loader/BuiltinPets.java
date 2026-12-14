package com.pinkcandy.screenwolf.loader;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置宠物
 *
 * 登记随程序发布的宠物 id、classpath 根目录与展示名。内置宠物的 id 固定，
 * 用于阻止外部 jar 覆盖；加载时还会校验 pet.properties 中的 id 与注册表一致，避免资源目录放错。
 */
public final class BuiltinPets {
    // 内置宠物登记表，顺序即加载顺序
    private static final List<BuiltinPet> BUILTINS = List.of(
        new BuiltinPet("demo_wolf", "builtin/demo_wolf/", "内置宠物「小灰狼」"),
        new BuiltinPet("skybluehound", "builtin/skybluehound/", "内置宠物「蓝狗」")
    );

    /**
     * 禁止实例化
     * 工具类，不允许实例化
     */
    private BuiltinPets() {
    }

    /**
     * 判断内置 id
     * 判断 id 是否属于内置宠物，空值一律视为非内置
     */
    public static boolean isBuiltinId(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        for (BuiltinPet builtin : BUILTINS) {
            if (builtin.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 加载内置宠物
     * 加载全部内置宠物，任一失败则关闭已加载实例并抛出异常
     */
    public static List<LoadedPet> loadAll() throws PetLoadException {
        List<LoadedPet> pets = new ArrayList<>();
        for (BuiltinPet builtin : BUILTINS) {
            try (ClasspathPetSource source = new ClasspathPetSource(builtin.root(), builtin.displayName())) {
                LoadedPet loaded = PetLoader.load(source);
                if (!builtin.id().equals(loaded.id())) {
                    loaded.close();
                    throw new PetLoadException(
                        "内置宠物 id 与注册表不一致（期望 " + builtin.id() + "，实际 " + loaded.id() + "）"
                    );
                }
                pets.add(loaded);
            } catch (PetLoadException | RuntimeException e) {
                closeAll(pets);
                pets.clear();
                String message = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.toString()
                    : e.getMessage();
                throw new PetLoadException("内置宠物加载失败：" + message, e);
            }
        }
        return List.copyOf(pets);
    }

    /**
     * 关闭已加载宠物
     * 逐个关闭，用于加载失败时的回滚
     */
    private static void closeAll(List<LoadedPet> pets) {
        for (LoadedPet pet : pets) {
            pet.close();
        }
    }

    /**
     * 内置宠物条目
     *
     * 登记项，包含 id、classpath 根目录与展示名
     */
    private record BuiltinPet(String id, String root, String displayName) {
    }
}
