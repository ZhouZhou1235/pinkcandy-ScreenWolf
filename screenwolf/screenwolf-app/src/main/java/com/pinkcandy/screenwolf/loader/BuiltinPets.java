package com.pinkcandy.screenwolf.loader;

import java.util.ArrayList;
import java.util.List;

/**
 * 随主程序发布的内置宠物。
 *
 * <p>内置宠物直接读取 classpath 资源，不依赖 {@code data/pets} 下的 jar，
 * 因此不会出现在用户宠物目录里，也不能通过宠物管理窗口删除。</p>
 */
public final class BuiltinPets {
    private static final List<BuiltinPet> BUILTINS = List.of(
        new BuiltinPet("demo_wolf", "builtin/demo_wolf/", "内置宠物「小灰狼」"),
        new BuiltinPet("skybluehound", "builtin/skybluehound/", "内置宠物「蓝狗」")
    );

    private BuiltinPets() {
    }

    /** 该 id 是否已被某个内置宠物占用。 */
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

    /** 加载全部内置宠物；任一内置宠物损坏时抛出带来源信息的异常。 */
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

    private static void closeAll(List<LoadedPet> pets) {
        for (LoadedPet pet : pets) {
            pet.close();
        }
    }

    private record BuiltinPet(String id, String root, String displayName) {
    }
}
