package com.pinkcandy.screenwolf.loader;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * 每只宠物一个类加载器。
 *
 * <p>API、JDK、JavaFX 走父加载器（保证类型一致）；其余类优先从宠物 jar 加载，
 * 这样不同宠物即使打包了同名工具类也不会互相污染。</p>
 */
final class PetClassLoader extends URLClassLoader {
    private static final String[] PARENT_FIRST_PREFIXES = {
        "java.",
        "javax.",
        "jdk.",
        "sun.",
        "com.sun.",
        "javafx.",
        "com.pinkcandy.screenwolf.api."
    };

    static {
        registerAsParallelCapable();
    }

    PetClassLoader(URL[] urls, ClassLoader parent) {
        super("screenwolf-pet", urls, parent);
    }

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

    private static boolean isParentFirst(String name) {
        for (String prefix : PARENT_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
