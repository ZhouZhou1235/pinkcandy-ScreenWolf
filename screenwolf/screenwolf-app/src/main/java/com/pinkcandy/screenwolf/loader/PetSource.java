package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 宠物资源来源
 *
 * 资源可能来自独立宠物 jar，也可能来自随程序发布的内置 classpath 资源。
 *
 * <p>来源只负责提供元数据、动画清单、资源读取与宠物类加载器，pet.properties 的校验与帧解析
 * 统一由 PetLoader 完成。</p>
 */
interface PetSource extends AutoCloseable {
    /**
     * 获取来源名称
     * 返回用于错误信息的名称，jar 来源为 jar 文件名
     */
    String name();

    /**
     * 获取默认 id
     * pet.properties 未声明 id 时使用的兜底值，取来源文件名或目录名
     */
    String defaultId();

    /**
     * 读取配置
     * 读取根目录下的 pet.properties，资源不存在时返回 null
     */
    Properties properties() throws IOException;

    /**
     * 列出动画帧
     * 列出动画根目录下的帧文件并返回动画名到帧路径的映射，路径可直接传给 read；根目录散图以文件名作
     * 动画名，子目录图片以子目录名归组
     */
    Map<String, List<String>> animationEntries(String root) throws IOException;

    /**
     * 读取资源
     * 读取指定条目，条目不存在时返回 null
     */
    byte[] read(String entry) throws IOException;

    /**
     * 创建类加载器
     * 创建加载宠物入口类的类加载器，由调用方负责关闭
     */
    PetClassLoader newClassLoader();

    /**
     * 获取来源路径
     * 返回来源文件路径，内置宠物没有独立文件时返回 null
     */
    Path path();

    /**
     * 判断内置宠物
     * 是否为随程序发布的内置宠物
     */
    boolean builtin();

    /**
     * 释放资源
     * 释放来源持有的文件句柄，内置宠物无资源需要释放
     */
    @Override
    void close() throws IOException;
}
