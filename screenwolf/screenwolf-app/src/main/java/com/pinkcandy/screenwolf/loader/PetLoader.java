package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.PetApi;
import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * 宠物资源解析：jar 与内置资源共用同一套 {@code pet.properties} 与动画规则。
 *
 * <p>动画既可以是 {@code <动画名>/0001.png} 这样的帧图片目录，也可以是
 * {@code <动画名>.png} 这样的精灵表；精灵表在加载时会切成帧字节，
 * 运行时统一按帧序列播放。</p>
 */
final class PetLoader {
    private static final int MAX_ANIMATIONS = 64;
    private static final int MAX_FRAMES_PER_ANIMATION = 2000;
    private static final long MAX_TOTAL_FRAME_BYTES = 128L * 1024 * 1024;

    private PetLoader() {
    }

    /** 从一个资源来源加载宠物。失败时抛出带用户可读消息的异常。 */
    static LoadedPet load(PetSource source) throws PetLoadException {
        String fileName = source.name();
        try {
            Properties properties = source.properties();
            if (properties == null) {
                throw new PetLoadException(fileName + "：缺少 pet.properties");
            }
            validateSchema(properties, fileName);

            String id = text(properties, "id", source.defaultId());
            String name = text(properties, "name", id);
            String version = text(properties, "version", "0.0.0");
            String author = text(properties, "author", "");
            String description = text(properties, "description", "");
            int scale = clamp(parseInt(properties.getProperty("scale"), 1), 1, 8);

            String animationsRoot = normalizeRoot(text(properties, "animations", "assets/animations"), fileName);
            Map<String, List<String>> entries = source.animationEntries(animationsRoot);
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
                names.sort(Comparator.comparing(PetLoader::fileName, NaturalOrder.INSTANCE));
                int fps = clamp(parseInt(properties.getProperty("anim." + animation + ".fps"), defaultFps), 1, 120);
                boolean loop = parseBoolean(properties.getProperty("anim." + animation + ".loop"), true);

                // 动画根目录下的单个图片视为精灵表；子目录中的图片视为帧序列。
                if (names.size() == 1 && isSheetEntry(names.get(0), animationsRoot)) {
                    String sheetEntry = names.get(0);
                    byte[] sheetData = source.read(sheetEntry);
                    if (sheetData == null) {
                        continue;
                    }
                    totalBytes += sheetData.length;
                    if (totalBytes > MAX_TOTAL_FRAME_BYTES) {
                        throw new PetLoadException(fileName + "：帧图片总大小超过限制");
                    }
                    BufferedImage sheet = probeImage(sheetData);
                    if (sheet == null) {
                        continue;
                    }
                    List<byte[]> loaded = sliceSheet(sheet, properties, animation, fileName);
                    if (loaded.isEmpty()) {
                        continue;
                    }
                    for (byte[] frame : loaded) {
                        totalBytes += frame.length;
                        if (totalBytes > MAX_TOTAL_FRAME_BYTES) {
                            throw new PetLoadException(fileName + "：帧图片总大小超过限制");
                        }
                    }
                    clips.put(animation, new AnimationClip(animation, sheetEntry, fps, loop));
                    frames.put(animation, loaded);
                    continue;
                }

                List<byte[]> loaded = new ArrayList<>();
                int width = -1;
                int height = -1;
                for (String entryName : names) {
                    if (loaded.size() >= MAX_FRAMES_PER_ANIMATION) {
                        break;
                    }
                    byte[] data = source.read(entryName);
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

            String mainClass = resolveMainClass(source, properties);
            PetClassLoader classLoader = source.newClassLoader();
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

            byte[] icon = readIcon(source, properties, defaultFrames.get(0));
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
                    source.path()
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
                frameHeight,
                source.builtin()
            );
        } catch (IOException e) {
            throw new PetLoadException(fileName + "：读取失败（" + e.getMessage() + "）", e);
        }
    }

    /** 动画根目录下的直接图片视为精灵表；子目录图片视为帧序列。 */
    private static boolean isSheetEntry(String entryName, String animationsRoot) {
        if (entryName == null || animationsRoot == null || !entryName.startsWith(animationsRoot)) {
            return false;
        }
        return !entryName.substring(animationsRoot.length()).contains("/");
    }

    /**
     * 把精灵表切成帧字节，运行时仍然按普通帧序列播放。
     *
     * <p>默认按“水平排列、帧尺寸等于精灵表高度”解释。需要多行或非方形帧时，
     * 可以在 {@code pet.properties} 中设置：</p>
     * <pre>
     * anim.default.frameWidth=64
     * anim.default.frameHeight=64
     * anim.default.columns=9
     * anim.default.rows=1
     * anim.default.frames=9
     * </pre>
     */
    private static List<byte[]> sliceSheet(
        BufferedImage sheet,
        Properties properties,
        String animation,
        String fileName
    ) throws PetLoadException {
        int frameWidth = parseInt(
            properties.getProperty("anim." + animation + ".frameWidth"),
            sheet.getHeight()
        );
        int frameHeight = parseInt(
            properties.getProperty("anim." + animation + ".frameHeight"),
            sheet.getHeight()
        );
        if (frameWidth <= 0 || frameHeight <= 0
            || frameWidth > sheet.getWidth() || frameHeight > sheet.getHeight()) {
            throw new PetLoadException(fileName + "：精灵表 " + animation + " 的帧尺寸无效");
        }
        int columns = parseInt(properties.getProperty("anim." + animation + ".columns"), 0);
        int rows = parseInt(properties.getProperty("anim." + animation + ".rows"), 0);
        if (columns <= 0) {
            columns = sheet.getWidth() / frameWidth;
        }
        if (rows <= 0) {
            rows = sheet.getHeight() / frameHeight;
        }
        if (columns <= 0 || rows <= 0) {
            throw new PetLoadException(fileName + "：精灵表 " + animation + " 的行列数无效");
        }
        int capacity = columns * rows;
        int frameCount = parseInt(properties.getProperty("anim." + animation + ".frames"), 0);
        if (frameCount <= 0 || frameCount > capacity) {
            frameCount = capacity;
        }
        frameCount = Math.min(frameCount, MAX_FRAMES_PER_ANIMATION);

        List<byte[]> frames = new ArrayList<>(frameCount);
        for (int index = 0; index < frameCount; index++) {
            int column = index % columns;
            int row = index / columns;
            int x = column * frameWidth;
            int y = row * frameHeight;
            if (x + frameWidth > sheet.getWidth() || y + frameHeight > sheet.getHeight()) {
                break;
            }
            BufferedImage frame = sheet.getSubimage(x, y, frameWidth, frameHeight);
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                if (!ImageIO.write(frame, "png", output)) {
                    throw new PetLoadException(fileName + "：精灵表 " + animation + " 的帧无法编码");
                }
                frames.add(output.toByteArray());
            } catch (IOException e) {
                throw new PetLoadException(fileName + "：精灵表 " + animation + " 读取失败", e);
            }
        }
        if (frames.isEmpty()) {
            throw new PetLoadException(fileName + "：精灵表 " + animation + " 没有可用帧");
        }
        return frames;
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

    private static String resolveMainClass(PetSource source, Properties properties)
        throws IOException, PetLoadException {
        String configured = text(properties, "main", "");
        if (!configured.isEmpty()) {
            return configured;
        }
        byte[] service = source.read(PetApi.SERVICE_FILE);
        if (service != null) {
            for (String line : new String(service, StandardCharsets.UTF_8).split("\\R")) {
                String candidate = line.strip();
                if (!candidate.isEmpty() && !candidate.startsWith("#")) {
                    return candidate;
                }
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

    private static byte[] readIcon(PetSource source, Properties properties, byte[] fallback) {
        String configured = text(properties, "icon", "");
        if (!configured.isEmpty()) {
            try {
                byte[] data = source.read(configured);
                if (data != null && probeImage(data) != null) {
                    return data;
                }
            } catch (IOException ignored) {
                // 回退到默认图标
            }
        }
        for (String name : new String[]{"icon.png", "icon.jpg", "icon.jpeg"}) {
            try {
                byte[] data = source.read(name);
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
