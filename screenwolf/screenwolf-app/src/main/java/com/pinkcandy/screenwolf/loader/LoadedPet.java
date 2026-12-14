package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 一只已经加载好的宠物：元数据、入口类、类加载器和帧数据。
 *
 * <p>来源可以是独立宠物 jar，也可以是随主程序发布的内置资源。帧数据在加载时
 * 就从来源读入内存，因此 jar 文件之后被移动或删除也不影响运行。关闭
 * {@link #close()} 会释放类加载器与 jar 句柄。</p>
 */
public final class LoadedPet implements AutoCloseable {
    private final PetDescriptor descriptor;
    private final PetClassLoader classLoader;
    private final Class<? extends Pet> petClass;
    private final Map<String, List<byte[]>> frames;
    private final byte[] icon;
    private final Properties properties;
    private final int frameWidth;
    private final int frameHeight;
    private final boolean builtin;

    LoadedPet(
        PetDescriptor descriptor,
        PetClassLoader classLoader,
        Class<? extends Pet> petClass,
        Map<String, List<byte[]>> frames,
        byte[] icon,
        Properties properties,
        int frameWidth,
        int frameHeight,
        boolean builtin
    ) {
        this.descriptor = descriptor;
        this.classLoader = classLoader;
        this.petClass = petClass;
        this.frames = Collections.unmodifiableMap(frames);
        this.icon = icon == null ? new byte[0] : icon.clone();
        this.properties = properties;
        this.frameWidth = frameWidth;
        this.frameHeight = frameHeight;
        this.builtin = builtin;
    }

    public PetDescriptor descriptor() {
        return descriptor;
    }

    public String id() {
        return descriptor.id();
    }

    public String name() {
        return descriptor.name();
    }

    public java.nio.file.Path jar() {
        return descriptor.source();
    }

    /** 是否为随主程序发布的内置宠物；内置宠物没有 jar，也不能删除。 */
    public boolean isBuiltin() {
        return builtin;
    }

    public Class<? extends Pet> petClass() {
        return petClass;
    }

    public ClassLoader classLoader() {
        return classLoader;
    }

    public Map<String, List<byte[]>> frames() {
        return frames;
    }

    public List<byte[]> frames(String animation) {
        return frames.getOrDefault(animation, List.of());
    }

    /** 图标字节；没有图标时返回空数组。 */
    public byte[] icon() {
        return icon.clone();
    }

    public Properties properties() {
        return properties;
    }

    public int frameWidth() {
        return frameWidth;
    }

    public int frameHeight() {
        return frameHeight;
    }

    public int frameCount() {
        return frames.values().stream().mapToInt(List::size).sum();
    }

    /** 创建一只新的宠物实例；类加载器由调用方设置为线程上下文。 */
    public Pet newInstance() throws ReflectiveOperationException {
        var constructor = petClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    @Override
    public void close() {
        try {
            classLoader.close();
        } catch (Exception ignored) {
            // 关闭失败不影响退出
        }
    }

    @Override
    public String toString() {
        return name() + " (" + id() + ")";
    }
}
