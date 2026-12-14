package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 实体资源来源
 *
 * 资源可能来自独立实体 jar，也可能来自随程序发布的内置 classpath 资源。
 *
 * <p>来源只负责提供元数据、动画清单、资源读取与实体类加载器，配置文件校验与帧解析
 * 统一由 EntityLoader 完成。宠物清单文件名为 pet.properties，物品为 item.properties，
 * 也可以使用 entity.properties 并通过 type 字段声明类型。</p>
 */
interface EntitySource extends AutoCloseable {
    /**
     * 清单文件
     *
     * 记录实际找到的清单条目名与其属性，条目名用来帮助判断默认实体类型
     */
    record Manifest(String entry, Properties properties) {
    }

    /**
     * 获取来源名称
     * 返回用于错误信息的名称，jar 来源为 jar 文件名
     */
    String name();

    /**
     * 获取默认 id
     * 清单未声明 id 时使用的兜底值，取来源文件名或目录名
     */
    String defaultId();

    /**
     * 读取清单
     * 依次尝试 pet.properties、item.properties 与 entity.properties，
     * 都不存在时返回 null
     */
    Manifest manifest() throws IOException;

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
     * 创建加载实体入口类的类加载器，由调用方负责关闭
     */
    EntityClassLoader newClassLoader();

    /**
     * 获取来源路径
     * 返回来源文件路径，内置实体没有独立文件时返回 null
     */
    Path path();

    /**
     * 判断内置实体
     * 是否为随程序发布的内置实体
     */
    boolean builtin();

    /**
     * 释放资源
     * 释放来源持有的文件句柄，内置实体无资源需要释放
     */
    @Override
    void close() throws IOException;
}
