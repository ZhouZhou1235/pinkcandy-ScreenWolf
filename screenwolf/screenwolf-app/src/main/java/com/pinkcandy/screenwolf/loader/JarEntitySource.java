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
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 实体 jar 来源
 *
 * 资源以 jar 条目形式提供，条目名即资源路径。
 *
 * <p>构造时以 verify=false 打开 jar，跳过签名校验以加快加载；jar 句柄保持打开，
 * 由 close 释放。</p>
 */
final class JarEntitySource implements EntitySource {
    // 清单条目的查找顺序，宠物与物品分别使用对应的清单名
    private static final String[] MANIFEST_ENTRIES = {"pet.properties", "item.properties", "entity.properties"};

    // 规范化后的 jar 绝对路径
    private final Path jarFile;
    // jar 文件名，用于展示与推导默认 id
    private final String fileName;
    // 已打开的 jar 句柄，读取条目时复用
    private final JarFile jar;
    // jar 的 URL，创建实体类加载器时使用
    private final URL jarUrl;

    /**
     * 创建实例
     * 打开 jar 并记录路径、文件名与 URL
     */
    JarEntitySource(Path path) throws IOException {
        this.jarFile = path.toAbsolutePath().normalize();
        this.fileName = jarFile.getFileName().toString();
        this.jar = new JarFile(jarFile.toFile(), false);
        this.jarUrl = jarFile.toUri().toURL();
    }

    /**
     * 获取来源名称
     * 返回 jar 文件名
     */
    @Override
    public String name() {
        return fileName;
    }

    /**
     * 获取默认 id
     * 用去掉扩展名的 jar 文件名，如 pet_skybluehound.jar 得到 pet_skybluehound
     */
    @Override
    public String defaultId() {
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 ? fileName : fileName.substring(0, dot);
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
     * 列出动画帧
     * 遍历 jar 条目，把 root 下的图片按动画名归组：根目录散图用文件名作动画名，子目录用目录名作动画名，
     * 只收录 png/jpg/jpeg/gif 且跳过目录条目与隐藏项
     */
    @Override
    public Map<String, List<String>> animationEntries(String root) {
        Map<String, List<String>> result = new TreeMap<>(NaturalOrder.INSTANCE);
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            if (!name.startsWith(root)) {
                continue;
            }
            String rest = name.substring(root.length());
            if (rest.isBlank() || !isImage(name)) {
                continue;
            }
            int slash = rest.indexOf('/');
            String animation = slash < 0 ? stripExtension(rest) : rest.substring(0, slash);
            if (animation.isBlank() || animation.startsWith(".")) {
                continue;
            }
            result.computeIfAbsent(animation, key -> new ArrayList<>()).add(name);
        }
        return result;
    }

    /**
     * 读取资源
     * 读取单个 jar 条目，条目不存在时返回 null
     */
    @Override
    public byte[] read(String entry) throws IOException {
        JarEntry jarEntry = jar.getJarEntry(entry);
        if (jarEntry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(jarEntry)) {
            return in.readAllBytes();
        }
    }

    /**
     * 创建类加载器
     * 以 jar 的 URL 创建 child-first 类加载器
     */
    @Override
    public EntityClassLoader newClassLoader() {
        return new EntityClassLoader(new URL[]{jarUrl}, Entity.class.getClassLoader());
    }

    /**
     * 获取来源路径
     * 返回 jar 的绝对路径
     */
    @Override
    public Path path() {
        return jarFile;
    }

    /**
     * 判断内置实体
     * jar 来源不是内置实体，固定返回 false
     */
    @Override
    public boolean builtin() {
        return false;
    }

    /**
     * 释放资源
     * 关闭 jar 句柄，释放底层文件
     */
    @Override
    public void close() throws IOException {
        jar.close();
    }

    /**
     * 判断图片类型
     * 判断条目名是否以受支持的图片扩展名结尾，比较前统一转小写
     */
    static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png")
            || lower.endsWith(".jpg")
            || lower.endsWith(".jpeg")
            || lower.endsWith(".gif");
    }

    /**
     * 去除扩展名
     * 去掉最后一个扩展名，没有扩展名或仅有隐藏名前缀时原样返回
     */
    static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }
}
