package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 宠物资源来源：独立宠物 jar，或随程序发布的内置宠物资源。
 *
 * <p>解析逻辑由 {@link PetLoader} 共用，来源只负责提供元数据、动画清单、
 * 读取文件以及创建宠物类加载器。</p>
 */
interface PetSource extends AutoCloseable {
    /** 出现在错误信息中的名称。 */
    String name();

    /** {@code pet.properties} 没有声明 id 时使用的默认 id。 */
    String defaultId();

    /** 读取 {@code pet.properties}；不存在时返回 {@code null}。 */
    Properties properties() throws IOException;

    /**
     * 列出动画目录下的帧文件。
     *
     * @param root 动画根目录，例如 {@code assets/animations/}
     * @return 动画名 -> 按路径排列的帧文件（路径可直接传给 {@link #read(String)}）
     */
    Map<String, List<String>> animationEntries(String root) throws IOException;

    /** 读取一个资源；不存在时返回 {@code null}。 */
    byte[] read(String entry) throws IOException;

    /** 创建加载宠物入口类的类加载器。 */
    PetClassLoader newClassLoader();

    /** 宠物来源文件；内置宠物返回 {@code null}。 */
    Path path();

    /** 是否为程序内置宠物。 */
    boolean builtin();

    @Override
    void close() throws IOException;
}
