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
 * 宠物加载器
 *
 * 负责校验 pet.properties、收集动画帧、解析入口类并构造 LoadedPet。
 *
 * <p>动画支持两种组织方式：动画目录下的逐帧图片，以及动画根目录下的单张精灵表（按 frameWidth、
 * frameHeight、columns、rows、frames 配置切分）。动画数量、单动画帧数与帧图片总字节数都有上限，
 * 帧尺寸不一致的图片会被跳过，避免损坏或恶意的宠物包拖垮进程。</p>
 */
final class PetLoader {
    // 单个宠物允许的动画数量上限
    private static final int MAX_ANIMATIONS = 64;
    // 单个动画允许收集的帧数上限
    private static final int MAX_FRAMES_PER_ANIMATION = 2000;
    // 全部帧图片的累计字节上限，防止超大宠物包耗尽内存
    private static final long MAX_TOTAL_FRAME_BYTES = 128L * 1024 * 1024;

    /**
     * 禁止实例化
     * 工具类，不允许实例化
     */
    private PetLoader() {
    }

    /**
     * 加载宠物
     * 解析来源并返回可实例化的宠物：先校验 pet.properties，再收集动画帧并解析入口类，
     * 中途失败会关闭已创建的类加载器并抛出带来源名称的加载异常
     */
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
            // 累计帧图片字节数，用于总量限制
            long totalBytes = 0;

            for (Map.Entry<String, List<String>> entry : entries.entrySet()) {
                String animation = entry.getKey();
                List<String> names = entry.getValue();
                names.sort(Comparator.comparing(PetLoader::fileName, NaturalOrder.INSTANCE));
                int fps = clamp(parseInt(properties.getProperty("anim." + animation + ".fps"), defaultFps), 1, 120);
                boolean loop = parseBoolean(properties.getProperty("anim." + animation + ".loop"), true);

                // 动画根目录下只有一张图片时按精灵表处理，帧数由配置或图片尺寸决定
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

                    // 同一动画内帧尺寸必须一致，尺寸不同的图片直接跳过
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

    /**
     * 判断精灵表条目
     * 判断条目是否为动画根目录下的单张图片，这种条目按精灵表切分
     */
    private static boolean isSheetEntry(String entryName, String animationsRoot) {
        if (entryName == null || animationsRoot == null || !entryName.startsWith(animationsRoot)) {
            return false;
        }
        return !entryName.substring(animationsRoot.length()).contains("/");
    }

    /**
     * 切分精灵表
     * 把一张精灵表按配置的帧尺寸切分为多张 PNG 帧：帧宽高缺省取图片高度，行列数缺省由图片尺寸除以
     * 帧尺寸得到，帧数超出容量或 MAX_FRAMES_PER_ANIMATION 时截断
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

    /**
     * 校验配置版本
     * 校验 pet.properties 的 schema，缺失或与当前 API 版本不一致时拒绝加载
     */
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

    /**
     * 确定入口类
     * 确定入口类名，依次尝试 main 配置、服务文件与 API 默认类
     */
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

    /**
     * 校验入口类
     * 加载入口类并校验其实现 Pet 接口、非接口非抽象且存在无参构造
     */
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

    /**
     * 读取图标
     * 读取图标，配置无效或无法解码时依次回退到内置图标名和默认动画首帧
     */
    private static byte[] readIcon(PetSource source, Properties properties, byte[] fallback) {
        String configured = text(properties, "icon", "");
        if (!configured.isEmpty()) {
            try {
                byte[] data = source.read(configured);
                if (data != null && probeImage(data) != null) {
                    return data;
                }
            } catch (IOException ignored) {
                // 配置的图标读取失败时继续尝试默认图标名
            }
        }
        for (String name : new String[]{"icon.png", "icon.jpg", "icon.jpeg"}) {
            try {
                byte[] data = source.read(name);
                if (data != null && probeImage(data) != null) {
                    return data;
                }
            } catch (IOException ignored) {
                // 默认图标名也读不到时使用默认动画首帧
            }
        }
        return fallback;
    }

    /**
     * 探测图片
     * 解码图片字节，解码失败或格式不支持时返回 null
     */
    private static BufferedImage probeImage(byte[] data) {
        try {
            return ImageIO.read(new ByteArrayInputStream(data));
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 探测图片尺寸
     * 返回图片的宽高，解码失败时返回 {0, 0}
     */
    private static int[] probeSize(byte[] data) {
        BufferedImage image = probeImage(data);
        return image == null ? new int[]{0, 0} : new int[]{image.getWidth(), image.getHeight()};
    }

    /**
     * 规范化目录
     * 规范化动画目录，去掉前导斜杠并补齐结尾斜杠，空目录视为配置错误
     */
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

    /**
     * 取文件名
     * 取路径最后一段作为文件名，用于按文件名做自然排序
     */
    private static String fileName(String entryName) {
        int slash = entryName.lastIndexOf('/');
        return slash < 0 ? entryName : entryName.substring(slash + 1);
    }

    /**
     * 读取文本属性
     * 读取去掉首尾空白的属性值，缺失或空白时返回默认值
     */
    private static String text(Properties properties, String key, String fallback) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.strip();
    }

    /**
     * 解析整数
     * 解析整数，非法或缺省时返回默认值
     */
    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.strip());
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 解析布尔值
     * 解析布尔属性，识别 true/1/yes/on 与 false/0/no/off，无法识别时返回默认值
     */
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

    /**
     * 限制取值范围
     * 把数值限制在闭区间内
     */
    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 静默关闭
     * 关闭类加载器并忽略关闭异常，用于加载失败时的回滚
     */
    private static void closeQuietly(PetClassLoader loader) {
        try {
            loader.close();
        } catch (IOException ignored) {
            // 回滚时忽略关闭异常
        }
    }
}
