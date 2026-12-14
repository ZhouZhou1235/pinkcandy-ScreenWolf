package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.pet.Pet;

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
 * 随程序 classpath 发布的内置宠物资源来源。
 *
 * <p>为了在开发目录和打包后的 jar 中表现一致，内置宠物不扫描资源目录，
 * 而是读取动画根目录下的 {@code index.txt}：每行一个相对路径。</p>
 *
 * <ul>
 *   <li>帧图片：{@code default/default_0001.png}</li>
 *   <li>精灵表：{@code default.png}（水平排列，帧尺寸默认取精灵表高度）</li>
 * </ul>
 */
final class ClasspathPetSource implements PetSource {
    private final String base;
    private final String displayName;

    /**
     * @param base 资源根目录，例如 {@code builtin/demo_wolf/}
     * @param displayName 错误信息中显示的名称
     */
    ClasspathPetSource(String base, String displayName) {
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

    @Override
    public String name() {
        return displayName;
    }

    @Override
    public String defaultId() {
        String trimmed = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        int slash = trimmed.lastIndexOf('/');
        return slash < 0 ? trimmed : trimmed.substring(slash + 1);
    }

    @Override
    public Properties properties() throws IOException {
        byte[] data = read("pet.properties");
        if (data == null) {
            return null;
        }
        Properties properties = new Properties();
        try (InputStreamReader reader = new InputStreamReader(
            new ByteArrayInputStream(data),
            StandardCharsets.UTF_8
        )) {
            properties.load(reader);
        }
        return properties;
    }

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
            if (!JarPetSource.isImage(line)) {
                continue;
            }
            int slash = line.indexOf('/');
            if (slash == line.length() - 1) {
                continue;
            }
            String animation = slash < 0
                ? JarPetSource.stripExtension(line)
                : line.substring(0, slash);
            if (animation.isBlank() || animation.startsWith(".")) {
                continue;
            }
            result.computeIfAbsent(animation, key -> new ArrayList<>()).add(root + line);
        }
        return result;
    }

    @Override
    public byte[] read(String entry) throws IOException {
        String path = "/" + base + entry;
        try (InputStream in = ClasspathPetSource.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            return in.readAllBytes();
        }
    }

    @Override
    public PetClassLoader newClassLoader() {
        // 内置宠物的入口类就在主程序里，空 URL 的宠物类加载器会回退到父加载器。
        return new PetClassLoader(new URL[0], Pet.class.getClassLoader());
    }

    @Override
    public Path path() {
        return null;
    }

    @Override
    public boolean builtin() {
        return true;
    }

    @Override
    public void close() {
        // classpath 资源无需释放
    }
}
