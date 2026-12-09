package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.PetApi;
import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 从独立 jar 加载宠物。
 *
 * <h2>jar 约定</h2>
 * <pre>
 * demo_wolf.jar
 * ├── pet.properties          # UTF-8，必需
 * ├── icon.png                # 可选，宠物列表图标
 * ├── assets/animations/
 * │   ├── default/            # 待机
 * │   ├── focus/              # 鼠标指向
 * │   ├── drag/               # 拖拽（可回退到 press/move）
 * │   ├── dizzy/              # 眩晕（可回退到 special/sad）
 * │   ├── touch/              # 抚摸
 * │   └── rest/               # 休息
 * └── com/.../MyPet.class     # 可选，自定义代码
 * </pre>
 *
 * <p>{@code pet.properties}：</p>
 * <pre>
 * schema=2
 * id=demo_wolf
 * name=小灰狼
 * version=2.0.0
 * author=pinkcandy
 * main=com.example.MyPet          # 可省略，省略时使用 BasicPet
 * scale=4
 * defaultAnimation=default
 * fps=8
 * animations=assets/animations
 * anim.default.fps=8
 * anim.dizzy.loop=true
 * </pre>
 */
public final class PetJarLoader {
    private static final int MAX_ANIMATIONS = 64;
    private static final int MAX_FRAMES_PER_ANIMATION = 2000;
    private static final long MAX_TOTAL_FRAME_BYTES = 128L * 1024 * 1024;

    /** 加载一个宠物 jar。失败时抛出带用户可读消息的异常。 */
    public LoadedPet load(Path jarPath) throws PetLoadException {
        Path jarFile = jarPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(jarFile)) {
            throw new PetLoadException(jarFile.getFileName() + "：文件不存在");
        }
        String fileName = jarFile.getFileName().toString();
        try (JarFile jar = new JarFile(jarFile.toFile(), false)) {
            Properties properties = readProperties(jar, fileName);
            validateSchema(properties, fileName);

            String id = text(properties, "id", stripExtension(fileName));
            String name = text(properties, "name", id);
            String version = text(properties, "version", "0.0.0");
            String author = text(properties, "author", "");
            String description = text(properties, "description", "");
            int scale = clamp(parseInt(properties.getProperty("scale"), 1), 1, 8);

            String animationsRoot = normalizeRoot(text(properties, "animations", "assets/animations"), fileName);
            Map<String, List<String>> entries = listAnimationEntries(jar, animationsRoot);
            if (entries.isEmpty()) {
                throw new PetLoadException(fileName + "：没有找到动画目录 " + animationsRoot);
            }
            if (entries.size() > MAX_ANIMATIONS) {
                throw new PetLoadException(fileName + "：动画数量过多（" + entries.size() + "）");
            }

            int defaultFps = clamp(parseInt(properties.getProperty("fps"), 8), 1, 120);
            Map<String, AnimationClip> clips = new LinkedHashMap<>();
            Map<String, List<byte[]>> frames = new LinkedHashMap<>();
            long totalBytes = 0;

            for (Map.Entry<String, List<String>> entry : entries.entrySet()) {
                String animation = entry.getKey();
                List<String> names = entry.getValue();
                names.sort(Comparator.comparing(PetJarLoader::fileName, NaturalOrder.INSTANCE));

                List<byte[]> loaded = new ArrayList<>();
                int width = -1;
                int height = -1;
                for (String entryName : names) {
                    if (loaded.size() >= MAX_FRAMES_PER_ANIMATION) {
                        break;
                    }
                    byte[] data = readEntry(jar, entryName);
                    if (data == null) {
                        continue;
                    }
                    totalBytes += data.length;
                    if (totalBytes > MAX_TOTAL_FRAME_BYTES) {
                        throw new PetLoadException(fileName + "：帧图片总大小超过限制");
                    }
                    BufferedImage probe = probeImage(data);
                    if (probe == null) {
                        continue;
                    }
                    if (width < 0) {
                        width = probe.getWidth();
                        height = probe.getHeight();
                    }
                    // 尺寸不一致的帧直接忽略，避免运行时画布尺寸混乱。
                    if (probe.getWidth() != width || probe.getHeight() != height) {
                        continue;
                    }
                    loaded.add(data);
                }
                if (loaded.isEmpty()) {
                    continue;
                }
                int fps = clamp(parseInt(properties.getProperty("anim." + animation + ".fps"), defaultFps), 1, 120);
                boolean loop = parseBoolean(properties.getProperty("anim." + animation + ".loop"), true);
                clips.put(animation, new AnimationClip(animation, animationsRoot + animation, fps, loop));
                frames.put(animation, loaded);
            }

            if (clips.isEmpty()) {
                throw new PetLoadException(fileName + "：没有可用的动画帧");
            }

            String defaultAnimation = text(properties, "defaultAnimation", "");
            if (defaultAnimation.isEmpty() || !clips.containsKey(defaultAnimation)) {
                defaultAnimation = clips.containsKey("default") ? "default" : clips.keySet().iterator().next();
            }

            String mainClass = resolveMainClass(jar, properties, fileName);
            PetClassLoader classLoader = new PetClassLoader(
                new URL[]{jarFile.toUri().toURL()},
                Pet.class.getClassLoader()
            );
            Class<? extends Pet> petClass;
            try {
                petClass = resolvePetClass(mainClass, classLoader);
            } catch (PetLoadException e) {
                closeQuietly(classLoader);
                throw new PetLoadException(fileName + "：" + e.getMessage(), e);
            } catch (LinkageError | ReflectiveOperationException e) {
                closeQuietly(classLoader);
                throw new PetLoadException(fileName + "：入口类 " + mainClass + " 无法加载（" + e + "）", e);
            }

            List<byte[]> defaultFrames = frames.get(defaultAnimation);
            int frameWidth = defaultFrames.isEmpty() ? 0 : probeSize(defaultFrames.get(0))[0];
            int frameHeight = defaultFrames.isEmpty() ? 0 : probeSize(defaultFrames.get(0))[1];
            if (frameWidth <= 0 || frameHeight <= 0) {
                closeQuietly(classLoader);
                throw new PetLoadException(fileName + "：默认动画没有可用的帧");
            }

            byte[] icon = readIcon(jar, properties, defaultFrames.get(0));
            PetDescriptor descriptor;
            try {
                descriptor = new PetDescriptor(
                    PetApi.VERSION,
                    id,
                    name,
                    version,
                    author,
                    description,
                    mainClass,
                    scale,
                    defaultAnimation,
                    clips,
                    jarFile
                );
            } catch (IllegalArgumentException e) {
                closeQuietly(classLoader);
                throw new PetLoadException(fileName + "：" + e.getMessage(), e);
            }

            return new LoadedPet(
                descriptor,
                classLoader,
                petClass,
                frames,
                icon,
                properties,
                frameWidth,
                frameHeight
            );
        } catch (IOException e) {
            throw new PetLoadException(fileName + "：读取失败（" + e.getMessage() + "）", e);
        }
    }

    private static Properties readProperties(JarFile jar, String fileName) throws PetLoadException, IOException {
        JarEntry entry = jar.getJarEntry("pet.properties");
        if (entry == null) {
            throw new PetLoadException(fileName + "：缺少 pet.properties");
        }
        Properties properties = new Properties();
        try (InputStream in = jar.getInputStream(entry);
             InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private static void validateSchema(Properties properties, String fileName) throws PetLoadException {
        int schema = parseInt(properties.getProperty("schema"), 0);
        if (schema == 0) {
            throw new PetLoadException(fileName + "：pet.properties 缺少 schema=2");
        }
        if (schema != PetApi.VERSION) {
            throw new PetLoadException(
                fileName + "：API 版本不匹配（需要 " + PetApi.VERSION + "，实际 " + schema + "）"
            );
        }
    }

    private static Map<String, List<String>> listAnimationEntries(JarFile jar, String root) {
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
            int slash = rest.indexOf('/');
            if (slash <= 0) {
                continue;
            }
            String animation = rest.substring(0, slash);
            if (animation.isBlank() || animation.startsWith(".")) {
                continue;
            }
            if (!isImage(name)) {
                continue;
            }
            result.computeIfAbsent(animation, key -> new ArrayList<>()).add(name);
        }
        return result;
    }

    private static String resolveMainClass(JarFile jar, Properties properties, String fileName)
        throws PetLoadException {
        String configured = text(properties, "main", "");
        if (!configured.isEmpty()) {
            return configured;
        }
        JarEntry service = jar.getJarEntry(PetApi.SERVICE_FILE);
        if (service != null) {
            try (InputStream in = jar.getInputStream(service)) {
                for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                    String candidate = line.strip();
                    if (!candidate.isEmpty() && !candidate.startsWith("#")) {
                        return candidate;
                    }
                }
            } catch (IOException e) {
                throw new PetLoadException(fileName + "：读取 " + PetApi.SERVICE_FILE + " 失败", e);
            }
        }
        return PetApi.DEFAULT_PET_CLASS;
    }

    private static Class<? extends Pet> resolvePetClass(String className, ClassLoader loader)
        throws ClassNotFoundException, ReflectiveOperationException, PetLoadException {
        Class<?> raw = Class.forName(className, true, loader);
        if (!Pet.class.isAssignableFrom(raw)) {
            throw new PetLoadException("入口类 " + className + " 没有实现 Pet 接口");
        }
        if (raw.isInterface() || Modifier.isAbstract(raw.getModifiers())) {
            throw new PetLoadException("入口类 " + className + " 不能是接口或抽象类");
        }
        raw.getDeclaredConstructor();
        @SuppressWarnings("unchecked")
        Class<? extends Pet> typed = (Class<? extends Pet>) raw;
        return typed;
    }

    private static byte[] readEntry(JarFile jar, String name) throws IOException {
        JarEntry entry = jar.getJarEntry(name);
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static byte[] readIcon(JarFile jar, Properties properties, byte[] fallback) {
        String configured = text(properties, "icon", "");
        if (!configured.isEmpty()) {
            try {
                byte[] data = readEntry(jar, configured);
                if (data != null && probeImage(data) != null) {
                    return data;
                }
            } catch (IOException ignored) {
                // 回退到默认图标
            }
        }
        for (String name : new String[]{"icon.png", "icon.jpg", "icon.jpeg"}) {
            try {
                byte[] data = readEntry(jar, name);
                if (data != null && probeImage(data) != null) {
                    return data;
                }
            } catch (IOException ignored) {
                // 继续尝试下一个
            }
        }
        return fallback;
    }

    private static BufferedImage probeImage(byte[] data) {
        try {
            return ImageIO.read(new ByteArrayInputStream(data));
        } catch (IOException e) {
            return null;
        }
    }

    private static int[] probeSize(byte[] data) {
        BufferedImage image = probeImage(data);
        return image == null ? new int[]{0, 0} : new int[]{image.getWidth(), image.getHeight()};
    }

    private static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png")
            || lower.endsWith(".jpg")
            || lower.endsWith(".jpeg")
            || lower.endsWith(".gif");
    }

    private static String normalizeRoot(String value, String fileName) throws PetLoadException {
        String root = value.replace('\\', '/').strip();
        while (root.startsWith("/")) {
            root = root.substring(1);
        }
        if (root.isEmpty()) {
            throw new PetLoadException(fileName + "：动画目录不能为空");
        }
        if (!root.endsWith("/")) {
            root = root + "/";
        }
        return root;
    }

    private static String fileName(String entryName) {
        int slash = entryName.lastIndexOf('/');
        return slash < 0 ? entryName : entryName.substring(slash + 1);
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    private static String text(Properties properties, String key, String fallback) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.strip();
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean parseBoolean(String value, boolean fallback) {
        if (value == null) {
            return fallback;
        }
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on" -> true;
            case "false", "0", "no", "off" -> false;
            default -> fallback;
        };
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void closeQuietly(PetClassLoader loader) {
        try {
            loader.close();
        } catch (IOException ignored) {
            // 忽略
        }
    }
}
