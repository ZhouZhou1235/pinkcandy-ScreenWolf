package com.pinkcandy.screenwolf.loader;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * 实体类加载器
 *
 * 为单个实体加载类，默认 child-first，避免不同实体 jar 中的同名类互相覆盖。
 *
 * <p>只有 JDK、JavaFX 与 ScreenWolf API 包强制走父加载器，其余类优先从实体 jar 中查找，
 * 找不到时再回退给父加载器。</p>
 */
final class EntityClassLoader extends URLClassLoader {
    // 必须交给父加载器的包前缀，保证 Entity 接口等跨实体共享的类型唯一
    private static final String[] PARENT_FIRST_PREFIXES = {
        "java.",
        "javax.",
        "jdk.",
        "sun.",
        "com.sun.",
        "javafx.",
        "com.pinkcandy.screenwolf.api."
    };

    // 注册为可并行加载，允许同时从多个实体 jar 中加载类
    static {
        registerAsParallelCapable();
    }

    /**
     * 创建实例
     * 以固定名称 screenwolf-entity 创建加载器，urls 为空时等价于复用父加载器
     */
    EntityClassLoader(URL[] urls, ClassLoader parent) {
        super("screenwolf-entity", urls, parent);
    }

    /**
     * 加载类
     * 父优先前缀交给父加载器，其余类按 child-first 顺序从实体 jar 查找并解析
     */
    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (isParentFirst(name)) {
            return super.loadClass(name, resolve);
        }
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                try {
                    loaded = findClass(name);
                } catch (ClassNotFoundException ignored) {
                    loaded = super.loadClass(name, false);
                }
            }
            if (resolve) {
                resolveClass(loaded);
            }
            return loaded;
        }
    }

    /**
     * 判断父加载优先
     * 判断类名是否命中必须交给父加载器的前缀
     */
    private static boolean isParentFirst(String name) {
        for (String prefix : PARENT_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
