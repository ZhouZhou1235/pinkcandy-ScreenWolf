package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetContext;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;
import com.pinkcandy.screenwolf.api.PetApi;
import com.pinkcandy.screenwolf.loader.LoadedPet;
import com.pinkcandy.screenwolf.loader.PetDirectory;
import com.pinkcandy.screenwolf.loader.PetJarLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 宠物 jar 加载 + 内置互动的无界面冒烟测试。
 *
 * <p>运行：</p>
 * <pre>
 * mvn -o -q test-compile
 * java -cp "screenwolf-app/target/test-classes;screenwolf-app/target/classes;screenwolf-api/target/classes" \
 *      com.pinkcandy.screenwolf.LoaderSmoke data/pets
 * </pre>
 */
public final class LoaderSmoke {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Path petsDirectory = Path.of(args.length > 0 ? args[0] : "data/pets");
        PetDirectory directory = new PetDirectory(petsDirectory);
        PetDirectory.LoadReport report = directory.loadAll();

        check(report.errors().isEmpty(), "加载错误应不存在: " + report.errors());
        check(report.pets().size() == 2, "应加载 2 只内置宠物，实际 " + report.pets().size());

        LoadedPet loaded = report.pets().stream()
            .filter(pet -> "demo_wolf".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 demo_wolf"));
        LoadedPet blue = report.pets().stream()
            .filter(pet -> "skybluehound".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 skybluehound"));
        PetDescriptor descriptor = loaded.descriptor();
        check(loaded.isBuiltin(), "示例宠物应为内置宠物");
        check(blue.isBuiltin(), "蓝狗应为内置宠物");
        check("蓝狗".equals(blue.name()), "蓝狗名称不正确");
        check(blue.frames("default").size() == 9, "蓝狗 default 应有 9 帧");
        check(blue.frameWidth() == 64 && blue.frameHeight() == 64, "蓝狗帧尺寸应为 64x64");
        check(blue.icon().length > 0, "蓝狗应包含图标");
        check(descriptor.id().equals("demo_wolf"), "id 应为 demo_wolf");
        check(descriptor.apiVersion() == 2, "API 版本应为 2");
        for (String animation : new String[]{"default", "focus", "dizzy", "press", "touch", "rest", "move"}) {
            check(descriptor.animations().containsKey(animation), "应包含 " + animation + " 动画");
        }
        check(descriptor.mainClass().equals(PetApi.DEFAULT_PET_CLASS), "小灰狼应为纯数据宠物");
        check(blue.descriptor().mainClass().equals(PetApi.DEFAULT_PET_CLASS), "蓝狗应为纯数据宠物");
        check(loaded.frameWidth() == 64 && loaded.frameHeight() == 64, "帧尺寸应为 64x64");
        check(loaded.frames("default").size() == 9, "小灰狼 default 应有 9 帧");
        check(loaded.icon().length > 0, "应包含图标");

        Pet pet = loaded.newInstance();
        FakeView view = new FakeView(descriptor);
        FakeInput input = new FakeInput();
        FakeStorage storage = new FakeStorage();
        FakeConfig config = new FakeConfig(loaded.properties());
        FakeContext context = new FakeContext(descriptor, view, input, storage, config);

        pet.onLoad(context);
        check("default".equals(view.currentAnimation()), "纯数据宠物加载后应播放 default，实际 " + view.currentAnimation());
        // 1. 指向待机 + 水平翻转
        input.now = 2_000_000_000L;
        pet.onTick(16_000_000L);
        check("default".equals(view.currentAnimation()), "开场动画结束后应回到 default，实际 " + view.currentAnimation());
        pet.onEvent(new PetEvent.PointerEntered(100, 100));
        check("focus".equals(view.currentAnimation()), "指向后应播放 focus，实际 " + view.currentAnimation());
        check(view.isFlipX(), "鼠标在左侧时应水平翻转");
        pet.onEvent(new PetEvent.PointerMoved(300, 100));
        check(!view.isFlipX(), "鼠标在右侧时应恢复朝向");

        // 2. 拖拽跟随
        pet.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, 200, 200, 1));
        check("press".equals(view.currentAnimation()), "拖拽应播放 drag（映射到 press），实际 " + view.currentAnimation());
        pet.onEvent(new PetEvent.Dragged(260, 240, 60, 40));
        check(Math.abs(view.x() - 60) < 0.001 && Math.abs(view.y() - 40) < 0.001, "窗口应跟随拖拽");

        // 3. 快速摇晃 -> 眩晕
        double[] xs = {320, 120, 320, 120, 320, 120, 320};
        for (double x : xs) {
            input.now += 16_000_000L;
            pet.onEvent(new PetEvent.Dragged(x, 240, x - 260, 0));
        }
        check(pet instanceof com.pinkcandy.screenwolf.api.pet.AbstractPet abstractPet && abstractPet.isDizzy(), "快速摇晃后应眩晕");
        check("dizzy".equals(view.currentAnimation()), "眩晕应播放 dizzy，实际 " + view.currentAnimation());

        pet.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 320, 240));
        input.now += 3_000_000_000L;
        pet.onTick(16_000_000L);
        check(!"dizzy".equals(view.currentAnimation()), "眩晕结束后应恢复");

        // 4. 滚轮抚摸
        input.now += 2_000_000_000L;
        pet.onEvent(new PetEvent.Wheel(1));
        check("touch".equals(view.currentAnimation()), "滚轮应播放 touch，实际 " + view.currentAnimation());

        // 6. 双击仍然可用
        pet.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 2, 180, 80));

        verifyAssetOnlyPet(loaded);
        verifyBuiltinNotDeletable(directory, loaded);
        pet.onUnload();
        loaded.close();

        System.out.println("PET LOADER SMOKE OK checks=" + checks);
    }

    /** 内置宠物只能启用/停用，不能从宠物目录删除。 */
    private static void verifyBuiltinNotDeletable(PetDirectory directory, LoadedPet builtin) {
        try {
            directory.delete(builtin);
            throw new AssertionError("内置宠物不应允许删除");
        } catch (IOException expected) {
            check(expected.getMessage().contains("内置宠物"), "删除内置宠物的错误信息应说明原因");
        }
    }

    /** 验证没有入口类的纯数据宠物：自动使用 BasicPet。 */
    private static void verifyAssetOnlyPet(LoadedPet source) throws Exception {
        byte[] frame = source.frames("default").get(0);
        Path temp = Files.createTempDirectory("screenwolf-smoke");
        Path jar = temp.resolve("asset_only.jar");
        try {
            String properties = """
                schema=2
                id=asset_only
                name=AssetOnly
                version=1.0.0
                scale=2
                defaultAnimation=default
                fps=8
                """;
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
                put(zip, "pet.properties", properties.getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/animations/default/frame_0001.png", frame);
            }

            try (LoadedPet assetOnly = new PetJarLoader().load(jar)) {
                check(assetOnly.descriptor().mainClass().equals(PetApi.DEFAULT_PET_CLASS), "纯数据宠物应使用 BasicPet");
                Pet basic = assetOnly.newInstance();
                FakeView view = new FakeView(assetOnly.descriptor());
                FakeInput input = new FakeInput();
                FakeStorage storage = new FakeStorage();
                FakeConfig config = new FakeConfig(assetOnly.properties());
                FakeContext context = new FakeContext(assetOnly.descriptor(), view, input, storage, config);
                basic.onLoad(context);
                check("default".equals(view.currentAnimation()), "纯数据宠物应播放 default");
                basic.onEvent(new PetEvent.PointerEntered(10, 10));
                check("focus".equals(view.currentAnimation()) || "default".equals(view.currentAnimation()), "纯数据宠物应复用内置互动");
                basic.onUnload();
            }
        } finally {
            Files.deleteIfExists(jar);
            Files.deleteIfExists(temp);
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static final class FakeView implements PetView {
        private final Set<String> animations;
        private String current;
        private boolean flip;
        private double x;
        private double y;
        private final double width = 256;
        private final double height = 256;
        private double scale = 4;

        private FakeView(PetDescriptor descriptor) {
            this.animations = descriptor.animations().keySet();
            this.current = descriptor.defaultAnimation();
        }

        @Override
        public void play(String animation) {
            current = animation;
        }

        @Override
        public String currentAnimation() {
            return current;
        }

        @Override
        public boolean hasAnimation(String animation) {
            return animations.contains(animation);
        }

        @Override
        public void setFlipX(boolean flip) {
            this.flip = flip;
        }

        @Override
        public boolean isFlipX() {
            return flip;
        }

        @Override
        public void setScale(double scale) {
            this.scale = scale;
        }

        @Override
        public double scale() {
            return scale;
        }

        @Override
        public void moveTo(double screenX, double screenY) {
            x = screenX;
            y = screenY;
        }

        @Override
        public void setAlwaysOnTop(boolean value) {
        }

        @Override
        public void setOpacity(double opacity) {
        }

        @Override
        public double x() {
            return x;
        }

        @Override
        public double y() {
            return y;
        }

        @Override
        public double width() {
            return width;
        }

        @Override
        public double height() {
            return height;
        }

        @Override
        public ScreenArea workArea() {
            return new ScreenArea(0, 0, 1920, 1080);
        }
    }

    private static final class FakeInput implements InputSnapshot {
        private long now = 1_000_000_000L;
        private long keys;
        private long mice;
        private long lastActivity = now;
        private boolean pointerInside;

        @Override
        public long keyPressCount() {
            return keys;
        }

        @Override
        public long mousePressCount() {
            return mice;
        }

        @Override
        public double pointerX() {
            return 100;
        }

        @Override
        public double pointerY() {
            return 100;
        }

        @Override
        public boolean pointerInside() {
            return pointerInside;
        }

        @Override
        public long idleMillis() {
            return Math.max(0, (now - lastActivity) / 1_000_000L);
        }

        @Override
        public long nowNanos() {
            return now;
        }
    }

    private static final class FakeStorage implements PetStorage {
        private final Map<String, String> values = new HashMap<>();

        @Override
        public String get(String key, String fallback) {
            return values.getOrDefault(key, fallback);
        }

        @Override
        public void put(String key, String value) {
            values.put(key, value);
        }

        @Override
        public int getInt(String key, int fallback) {
            String value = values.get(key);
            return value == null ? fallback : Integer.parseInt(value);
        }

        @Override
        public void putInt(String key, int value) {
            put(key, Integer.toString(value));
        }

        @Override
        public long getLong(String key, long fallback) {
            String value = values.get(key);
            return value == null ? fallback : Long.parseLong(value);
        }

        @Override
        public void putLong(String key, long value) {
            put(key, Long.toString(value));
        }

        @Override
        public double getDouble(String key, double fallback) {
            String value = values.get(key);
            return value == null ? fallback : Double.parseDouble(value);
        }

        @Override
        public void putDouble(String key, double value) {
            put(key, Double.toString(value));
        }

        @Override
        public boolean getBoolean(String key, boolean fallback) {
            String value = values.get(key);
            return value == null ? fallback : Boolean.parseBoolean(value);
        }

        @Override
        public void putBoolean(String key, boolean value) {
            put(key, Boolean.toString(value));
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }

        @Override
        public void flush() {
        }
    }

    private static final class FakeConfig implements PetConfig {
        private final Properties properties;

        private FakeConfig(Properties properties) {
            this.properties = properties;
        }

        @Override
        public String get(String key, String fallback) {
            return properties.getProperty(key, fallback);
        }

        @Override
        public int getInt(String key, int fallback) {
            try {
                return Integer.parseInt(get(key, "").strip());
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        @Override
        public double getDouble(String key, double fallback) {
            try {
                return Double.parseDouble(get(key, "").strip());
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        @Override
        public boolean getBoolean(String key, boolean fallback) {
            String value = get(key, null);
            if (value == null) {
                return fallback;
            }
            return switch (value.strip().toLowerCase(java.util.Locale.ROOT)) {
                case "true", "1", "yes", "on" -> true;
                case "false", "0", "no", "off" -> false;
                default -> fallback;
            };
        }

        @Override
        public Set<String> keys() {
            return properties.stringPropertyNames();
        }
    }

    private static final class FakeContext implements PetContext {
        private final PetDescriptor descriptor;
        private final FakeView view;
        private final FakeInput input;
        private final FakeStorage storage;
        private final FakeConfig config;

        private FakeContext(
            PetDescriptor descriptor,
            FakeView view,
            FakeInput input,
            FakeStorage storage,
            FakeConfig config
        ) {
            this.descriptor = descriptor;
            this.view = view;
            this.input = input;
            this.storage = storage;
            this.config = config;
        }

        @Override
        public String id() {
            return descriptor.id();
        }

        @Override
        public PetDescriptor descriptor() {
            return descriptor;
        }

        @Override
        public PetView view() {
            return view;
        }

        @Override
        public InputSnapshot input() {
            return input;
        }

        @Override
        public PetStorage storage() {
            return storage;
        }

        @Override
        public PetConfig config() {
            return config;
        }

        @Override
        public void log(String message) {
            System.out.println("[smoke] " + message);
        }

        @Override
        public void showBubble(String text, long millis) {
            System.out.println("[smoke] bubble: " + text);
        }
    }
}
