package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.entity.Entity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * 内置实体来源
 *
 * 实体资源存放在 classpath 中，base 相对于类路径根。
 *
 * <p>base 会被规范化为不带前导斜杠、统一用斜杠分隔且以斜杠结尾的形式，读取时再拼回
 * 绝对资源路径。</p>
 */
final class ClasspathEntitySource implements EntitySource {
    // 清单条目的查找顺序，宠物与物品分别使用对应的清单名
    private static final String[] MANIFEST_ENTRIES = {"pet.properties", "item.properties", "entity.properties"};

    // 规范化后的 classpath 目录，形如 builtin/pet_skybluehound/
    private final String base;
    // 展示名，用于界面与错误信息
    private final String displayName;

    /**
     * 创建实例
     * 统一分隔符并去掉前导斜杠，保证 base 总以斜杠结尾
     */
    ClasspathEntitySource(String base, String displayName) {
        String normalized = base.replace('\\', '/').strip();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (!normalized.endsWith("/")) {
            normalized = normalized + "/";
        }
        this.base = normalized;
        this.displayName = displayName;
    }

    /**
     * 获取来源名称
     * 返回构造时给定的展示名
     */
    @Override
    public String name() {
        return displayName;
    }

    /**
     * 获取默认 id
     * 用 base 的最后一级目录名，如 builtin/pet_skybluehound/ 得到 pet_skybluehound
     */
    @Override
    public String defaultId() {
        String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        int slash = trimmed.lastIndexOf('/');
        return slash < 0 ? trimmed : trimmed.substring(slash + 1);
    }

    /**
     * 读取清单
     * 按 pet.properties、item.properties、entity.properties 的顺序读取第一个存在的清单
     */
    @Override
    public Manifest manifest() throws IOException {
        for (String entry : MANIFEST_ENTRIES) {
            byte[] data = read(entry);
            if (data != null) {
                Properties properties = new Properties();
                try (InputStreamReader reader = new InputStreamReader(
                    new ByteArrayInputStream(data),
                    StandardCharsets.UTF_8
                )) {
                    properties.load(reader);
                }
                return new Manifest(entry, properties);
            }
        }
        return null;
    }

    /**
     * 读取动画清单
     * 解析根目录下的 index.txt 动画清单并按动画名归组；清单缺失或包含绝对路径、.. 越界项时抛出
     * IOException，文件开头的 BOM 与 # 注释行、空行都会被跳过，非图片行被忽略
     */
    @Override
    public Map<String, List<String>> animationEntries(String root) throws IOException {
        byte[] data = read(root + "index.txt");
        if (data == null) {
            throw new IOException("缺少动画清单 " + base + root + "index.txt");
        }
        Map<String, List<String>> result = new TreeMap<>(NaturalOrder.INSTANCE);
        String content = new String(data, StandardCharsets.UTF_8);
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        for (String rawLine : content.split("\\R")) {
            String line = rawLine.strip().replace('\\', '/');
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("/") || line.contains("..")) {
                throw new IOException("动画清单包含非法路径 " + line);
            }
            if (!JarEntitySource.isImage(line)) {
                continue;
            }
            int slash = line.indexOf('/');
            if (slash == line.length() - 1) {
                continue;
            }
            String animation = slash < 0
                ? JarEntitySource.stripExtension(line)
                : line.substring(0, slash);
            if (animation.isBlank() || animation.startsWith(".")) {
                continue;
            }
            result.computeIfAbsent(animation, key -> new ArrayList<>()).add(root + line);
        }
        return result;
    }

    /**
     * 读取资源
     * 按 /base+entry 拼接类路径读取资源，找不到时返回 null
     */
    @Override
    public byte[] read(String entry) throws IOException {
        String path = "/" + base + entry;
        try (InputStream in = ClasspathEntitySource.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            return in.readAllBytes();
        }
    }

    /**
     * 创建类加载器
     * 内置实体类已在应用 classpath 中，创建空 URL 的类加载器复用应用类加载器
     */
    @Override
    public EntityClassLoader newClassLoader() {
        return new EntityClassLoader(new URL[0], Entity.class.getClassLoader());
    }

    /**
     * 获取来源路径
     * 内置实体没有独立文件，固定返回 null
     */
    @Override
    public Path path() {
        return null;
    }

    /**
     * 判断内置实体
     * 内置来源固定返回 true
     */
    @Override
    public boolean builtin() {
        return true;
    }

    /**
     * 释放资源
     * 没有文件句柄需要释放，关闭为空操作
     */
    @Override
    public void close() {
    }
}
