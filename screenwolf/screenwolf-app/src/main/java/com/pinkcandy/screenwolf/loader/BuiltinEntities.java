package com.pinkcandy.screenwolf.loader;

import java.util.ArrayList;
import java.util.List;

/**
 * 内置实体
 *
 * 登记随程序发布的宠物与物品 id、classpath 根目录与展示名。内置实体的 id 固定，
 * 用于阻止外部 jar 覆盖；加载时还会校验清单中的 id 与注册表一致，避免资源目录放错。
 */
public final class BuiltinEntities {
    // 内置实体登记表，顺序即加载顺序
    private static final List<BuiltinEntity> BUILTINS = List.of(
        new BuiltinEntity("pet_demo", "builtin/pet_demo/", "小灰狼"),
        new BuiltinEntity("pet_skybluehound", "builtin/pet_skybluehound/", "蓝狗"),
        new BuiltinEntity("item_toybone", "builtin/item_toybone/", "玩具骨头")
    );

    /**
     * 禁止实例化
     * 工具类，不允许实例化
     */
    private BuiltinEntities() {
    }

    /**
     * 判断内置 id
     * 判断 id 是否属于内置实体，空值一律视为非内置
     */
    public static boolean isBuiltinId(String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        for (BuiltinEntity builtin : BUILTINS) {
            if (builtin.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 加载内置实体
     * 加载全部内置宠物与物品，任一失败则关闭已加载实例并抛出异常
     */
    public static List<LoadedEntity> loadAll() throws EntityLoadException {
        List<LoadedEntity> entities = new ArrayList<>();
        for (BuiltinEntity builtin : BUILTINS) {
            try (ClasspathEntitySource source = new ClasspathEntitySource(builtin.root(), builtin.displayName())) {
                LoadedEntity loaded = EntityLoader.load(source);
                if (!builtin.id().equals(loaded.id())) {
                    loaded.close();
                    throw new EntityLoadException(
                        "内置实体 id 与注册表不一致（期望 " + builtin.id() + "，实际 " + loaded.id() + "）"
                    );
                }
                entities.add(loaded);
            } catch (EntityLoadException | RuntimeException e) {
                closeAll(entities);
                entities.clear();
                String message = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.toString()
                    : e.getMessage();
                throw new EntityLoadException("内置实体加载失败：" + message, e);
            }
        }
        return List.copyOf(entities);
    }

    /**
     * 关闭已加载实体
     * 逐个关闭，用于加载失败时的回滚
     */
    private static void closeAll(List<LoadedEntity> entities) {
        for (LoadedEntity entity : entities) {
            entity.close();
        }
    }

    /**
     * 内置实体条目
     *
     * 登记项，包含 id、classpath 根目录与展示名
     */
    private record BuiltinEntity(String id, String root, String displayName) {
    }
}
