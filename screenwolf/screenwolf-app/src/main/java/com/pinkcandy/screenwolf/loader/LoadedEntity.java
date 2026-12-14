package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.entity.Entity;
import com.pinkcandy.screenwolf.api.entity.EntityDescriptor;
import com.pinkcandy.screenwolf.api.entity.EntityKind;
import com.pinkcandy.screenwolf.api.item.ItemDescriptor;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 已加载实体
 *
 * 已完成校验的实体运行时数据，宠物与物品共用。持有描述符、入口类、类加载器、帧数据与元数据。
 * 帧按动画名分组，元素为帧图片的原始字节；类加载器可重复实例化实体，close 时释放 jar 句柄。
 */
public final class LoadedEntity implements AutoCloseable {
    // 实体描述符，可能是 PetDescriptor 或 ItemDescriptor
    private final EntityDescriptor descriptor;
    // 加载入口类所用的类加载器，关闭实体时释放
    private final EntityClassLoader classLoader;
    // 已解析并校验的实体入口类
    private final Class<? extends Entity> entityClass;
    // 动画名到帧图片字节的映射，构造后不可修改
    private final Map<String, List<byte[]>> frames;
    // 图标字节，缺省时使用默认动画首帧
    private final byte[] icon;
    // 原始清单属性，供实体读取自定义配置
    private final Properties properties;
    // 默认动画的帧宽度
    private final int frameWidth;
    // 默认动画的帧高度
    private final int frameHeight;
    // 是否为内置实体
    private final boolean builtin;

    /**
     * 创建实例
     * 保存解析结果，并对帧映射与图标做防御性拷贝
     */
    LoadedEntity(
        EntityDescriptor descriptor,
        EntityClassLoader classLoader,
        Class<? extends Entity> entityClass,
        Map<String, List<byte[]>> frames,
        byte[] icon,
        Properties properties,
        int frameWidth,
        int frameHeight,
        boolean builtin
    ) {
        this.descriptor = descriptor;
        this.classLoader = classLoader;
        this.entityClass = entityClass;
        this.frames = Collections.unmodifiableMap(frames);
        this.icon = icon == null ? new byte[0] : icon.clone();
        this.properties = properties;
        this.frameWidth = frameWidth;
        this.frameHeight = frameHeight;
        this.builtin = builtin;
    }

    /**
     * 获取描述符
     * 返回通用实体描述符
     */
    public EntityDescriptor descriptor() {
        return descriptor;
    }

    /**
     * 获取实体类型
     * 宠物返回 PET，物品返回 ITEM
     */
    public EntityKind kind() {
        return descriptor.kind();
    }

    /**
     * 判断是否宠物
     * 描述符类型为 PetDescriptor 时为真
     */
    public boolean isPet() {
        return descriptor instanceof PetDescriptor;
    }

    /**
     * 判断是否物品
     * 描述符类型为 ItemDescriptor 时为真
     */
    public boolean isItem() {
        return descriptor instanceof ItemDescriptor;
    }

    /**
     * 获取宠物描述符
     * 不是宠物时抛出 IllegalArgumentException
     */
    public PetDescriptor petDescriptor() {
        if (descriptor instanceof PetDescriptor pet) {
            return pet;
        }
        throw new IllegalArgumentException("不是宠物实体：" + id());
    }

    /**
     * 获取物品描述符
     * 不是物品时抛出 IllegalArgumentException
     */
    public ItemDescriptor itemDescriptor() {
        if (descriptor instanceof ItemDescriptor item) {
            return item;
        }
        throw new IllegalArgumentException("不是物品实体：" + id());
    }

    /**
     * 获取 id
     * 返回实体 id
     */
    public String id() {
        return descriptor.id();
    }

    /**
     * 获取名称
     * 返回实体名称
     */
    public String name() {
        return descriptor.name();
    }

    /**
     * 获取来源 jar
     * 返回实体来源 jar 路径，内置实体返回 null
     */
    public java.nio.file.Path jar() {
        return descriptor.source();
    }

    /**
     * 判断内置实体
     * 是否为内置实体
     */
    public boolean isBuiltin() {
        return builtin;
    }

    /**
     * 获取入口类
     * 返回实体入口类
     */
    public Class<? extends Entity> entityClass() {
        return entityClass;
    }

    /**
     * 获取类加载器
     * 返回加载入口类的类加载器
     */
    public ClassLoader classLoader() {
        return classLoader;
    }

    /**
     * 获取全部帧
     * 返回只读的动画帧映射
     */
    public Map<String, List<byte[]>> frames() {
        return frames;
    }

    /**
     * 获取动画帧
     * 返回指定动画的帧列表，动画不存在时返回空列表
     */
    public List<byte[]> frames(String animation) {
        return frames.getOrDefault(animation, List.of());
    }

    /**
     * 获取图标
     * 返回图标字节的副本，避免外部修改内部数组
     */
    public byte[] icon() {
        return icon.clone();
    }

    /**
     * 获取配置
     * 返回原始清单属性，供实体读取自定义配置
     */
    public Properties properties() {
        return properties;
    }

    /**
     * 获取帧宽度
     * 返回默认动画的帧宽度，用于计算显示尺寸
     */
    public int frameWidth() {
        return frameWidth;
    }

    /**
     * 获取帧高度
     * 返回默认动画的帧高度
     */
    public int frameHeight() {
        return frameHeight;
    }

    /**
     * 统计帧总数
     * 统计所有动画的帧总数
     */
    public int frameCount() {
        return frames.values().stream().mapToInt(List::size).sum();
    }

    /**
     * 创建实体实例
     * 通过无参构造反射实例化，并放开构造器访问限制
     */
    public Entity newInstance() throws ReflectiveOperationException {
        var constructor = entityClass.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    /**
     * 释放资源
     * 关闭类加载器并释放 jar 句柄，关闭失败不影响调用方
     */
    @Override
    public void close() {
        try {
            classLoader.close();
        } catch (Exception ignored) {
            // 关闭失败不向外抛出，避免掩盖原始错误
        }
    }

    /**
     * 生成调试文本
     * 返回「名称 (id)」形式，便于日志与排查
     */
    @Override
    public String toString() {
        return name() + " (" + id() + ")";
    }
}
