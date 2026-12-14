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
 * 加载冒烟测试
 *
 * 可执行入口，无需测试框架即可验证内置宠物、纯数据宠物与删除保护
 */
public final class LoaderSmoke {
    // 已通过的断言数量
    private static int checks;

    /**
     * 运行测试
     * 加载宠物目录并依次验证宠物信息、鼠标交互、眩晕恢复与滚轮触摸等行为
     */
    public static void main(String[] args) throws Exception {
        // 宠物目录默认取 data/pets，也可由第一个命令行参数指定
        Path petsDirectory = Path.of(args.length > 0 ? args[0] : "data/pets");
        // 扫描目录并加载全部宠物，得到加载报告
        PetDirectory directory = new PetDirectory(petsDirectory);
        PetDirectory.LoadReport report = directory.loadAll();

        check(report.errors().isEmpty(), "加载错误应不存在: " + report.errors());
        check(report.pets().size() == 2, "应加载 2 只内置宠物，实际 " + report.pets().size());

        // 从加载结果中按 id 取出两只内置宠物
        LoadedPet loaded = report.pets().stream()
            .filter(pet -> "demo_wolf".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 demo_wolf"));
        LoadedPet blue = report.pets().stream()
            .filter(pet -> "skybluehound".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 skybluehound"));
        // 示例宠物的描述信息，供后续断言使用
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

        // 反射创建宠物实例，并组装无界面运行所需的测试替身
        Pet pet = loaded.newInstance();
        // 视图记录动画与位置，输入、存储与配置均使用内存实现
        FakeView view = new FakeView(descriptor);
        FakeInput input = new FakeInput();
        FakeStorage storage = new FakeStorage();
        FakeConfig config = new FakeConfig(loaded.properties());
        FakeContext context = new FakeContext(descriptor, view, input, storage, config);

        pet.onLoad(context);
        check("default".equals(view.currentAnimation()), "纯数据宠物加载后应播放 default，实际 " + view.currentAnimation());

        // 把时钟推进到开场动画结束之后，应回到默认待机动画
        input.now = 2_000_000_000L;
        pet.onTick(16_000_000L);
        check("default".equals(view.currentAnimation()), "开场动画结束后应回到 default，实际 " + view.currentAnimation());
        // 指针进入窗口左侧时应注视指针并水平翻转
        pet.onEvent(new PetEvent.PointerEntered(100, 100));
        check("focus".equals(view.currentAnimation()), "指向后应播放 focus，实际 " + view.currentAnimation());
        check(view.isFlipX(), "鼠标在左侧时应水平翻转");
        // 指针移到窗口右侧后应恢复原始朝向
        pet.onEvent(new PetEvent.PointerMoved(300, 100));
        check(!view.isFlipX(), "鼠标在右侧时应恢复朝向");

        // 按下后拖拽应播放 drag 动画，窗口跟随指针位移
        pet.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, 200, 200, 1));
        check("press".equals(view.currentAnimation()), "拖拽应播放 drag（映射到 press），实际 " + view.currentAnimation());
        pet.onEvent(new PetEvent.Dragged(260, 240, 60, 40));
        check(Math.abs(view.x() - 60) < 0.001 && Math.abs(view.y() - 40) < 0.001, "窗口应跟随拖拽");

        // 左右快速拖拽以触发摇晃检测，宠物应进入眩晕
        double[] xs = {320, 120, 320, 120, 320, 120, 320};
        for (double x : xs) {
            // 每帧推进一次时钟，模拟逐帧拖拽
            input.now += 16_000_000L;
            pet.onEvent(new PetEvent.Dragged(x, 240, x - 260, 0));
        }
        check(pet instanceof com.pinkcandy.screenwolf.api.pet.AbstractPet abstractPet && abstractPet.isDizzy(), "快速摇晃后应眩晕");
        check("dizzy".equals(view.currentAnimation()), "眩晕应播放 dizzy，实际 " + view.currentAnimation());

        // 松开按键并等待眩晕计时结束，应退出眩晕状态
        pet.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 320, 240));
        input.now += 3_000_000_000L;
        pet.onTick(16_000_000L);
        check(!"dizzy".equals(view.currentAnimation()), "眩晕结束后应恢复");

        // 滚轮滚动应播放一次触摸动画
        input.now += 2_000_000_000L;
        pet.onEvent(new PetEvent.Wheel(1));
        check("touch".equals(view.currentAnimation()), "滚轮应播放 touch，实际 " + view.currentAnimation());

        // 单击只触发点击事件，不改变当前动画
        pet.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 2, 180, 80));

        // 依次验证纯数据宠物与内置宠物的删除保护
        verifyAssetOnlyPet(loaded);
        verifyBuiltinNotDeletable(directory, loaded);
        pet.onUnload();
        loaded.close();

        // 输出通过的断言总数，供调用方判断结果
        System.out.println("PET LOADER SMOKE OK checks=" + checks);
    }

    /**
     * 校验删除保护
     * 确认内置宠物不允许被删除，并检查错误信息说明了具体原因
     */
    private static void verifyBuiltinNotDeletable(PetDirectory directory, LoadedPet builtin) {
        try {
            directory.delete(builtin);
            throw new AssertionError("内置宠物不应允许删除");
        } catch (IOException expected) {
            check(expected.getMessage().contains("内置宠物"), "删除内置宠物的错误信息应说明原因");
        }
    }

    /**
     * 校验纯数据宠物
     * 用临时 jar 构造只含配置与图片的宠物，验证其回退到内置实现并复用内置互动
     */
    private static void verifyAssetOnlyPet(LoadedPet source) throws Exception {
        // 借用示例宠物的首帧作为临时宠物的图片
        byte[] frame = source.frames("default").get(0);
        Path temp = Files.createTempDirectory("screenwolf-smoke");
        Path jar = temp.resolve("asset_only.jar");
        try {
            // 只声明最小配置，不提供自定义宠物入口类
            String properties = """
                schema=2
                id=asset_only
                name=AssetOnly
                version=1.0.0
                scale=2
                defaultAnimation=default
                fps=8
                """;
            // 把配置与单帧图片写入临时 jar
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
                put(zip, "pet.properties", properties.getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/animations/default/frame_0001.png", frame);
            }

            // 缺少自定义入口类时应使用内置的 BasicPet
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
            // 无论断言结果如何都清理临时文件
            Files.deleteIfExists(jar);
            Files.deleteIfExists(temp);
        }
    }

    /**
     * 写入压缩条目
     * 把名称与数据作为单个条目写入压缩包
     */
    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    /**
     * 校验条件
     * 断言条件成立并累计次数，条件不成立时抛出带说明的错误
     */
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /**
     * 模拟视图
     *
     * 记录动画与窗口状态，替代真实的 JavaFX 宠物窗口
     */
    private static final class FakeView implements PetView {
        // 该宠物可用的动画名称集合
        private final Set<String> animations;
        // 当前播放的动画名称
        private String current;
        // 是否水平翻转朝向
        private boolean flip;
        // 窗口左上角横坐标
        private double x;
        // 窗口左上角纵坐标
        private double y;
        // 窗口宽度，单位为像素
        private final double width = 256;
        // 窗口高度，单位为像素
        private final double height = 256;
        // 显示缩放比例
        private double scale = 4;

        /**
         * 创建模拟视图
         * 依据宠物描述初始化可用动画与默认动画
         */
        private FakeView(PetDescriptor descriptor) {
            this.animations = descriptor.animations().keySet();
            this.current = descriptor.defaultAnimation();
        }

        /**
         * 切换动画
         * 切换到指定动画
         */
        @Override
        public void play(String animation) {
            current = animation;
        }

        /**
         * 读取当前动画
         * 返回当前播放的动画名称
         */
        @Override
        public String currentAnimation() {
            return current;
        }

        /**
         * 检查动画存在
         * 判断宠物是否包含指定动画
         */
        @Override
        public boolean hasAnimation(String animation) {
            return animations.contains(animation);
        }

        /**
         * 设置翻转状态
         * 设置是否水平翻转朝向
         */
        @Override
        public void setFlipX(boolean flip) {
            this.flip = flip;
        }

        /**
         * 读取翻转状态
         * 返回当前是否水平翻转
         */
        @Override
        public boolean isFlipX() {
            return flip;
        }

        /**
         * 设置缩放比例
         * 更新显示缩放比例
         */
        @Override
        public void setScale(double scale) {
            this.scale = scale;
        }

        /**
         * 读取缩放比例
         * 返回当前显示缩放比例
         */
        @Override
        public double scale() {
            return scale;
        }

        /**
         * 移动窗口
         * 把窗口移动到指定屏幕坐标
         */
        @Override
        public void moveTo(double screenX, double screenY) {
            x = screenX;
            y = screenY;
        }

        /**
         * 设置置顶开关
         * 空实现，测试视图不处理窗口置顶
         */
        @Override
        public void setAlwaysOnTop(boolean value) {
        }

        /**
         * 设置透明度
         * 空实现，测试视图不处理窗口透明度
         */
        @Override
        public void setOpacity(double opacity) {
        }

        /**
         * 读取横坐标
         * 返回窗口左上角横坐标
         */
        @Override
        public double x() {
            return x;
        }

        /**
         * 读取纵坐标
         * 返回窗口左上角纵坐标
         */
        @Override
        public double y() {
            return y;
        }

        /**
         * 读取窗口宽度
         * 返回窗口的像素宽度
         */
        @Override
        public double width() {
            return width;
        }

        /**
         * 读取窗口高度
         * 返回窗口的像素高度
         */
        @Override
        public double height() {
            return height;
        }

        /**
         * 读取工作区
         * 返回固定的 1920×1080 工作区
         */
        @Override
        public ScreenArea workArea() {
            return new ScreenArea(0, 0, 1920, 1080);
        }
    }

    /**
     * 模拟输入
     *
     * 可手动推进时钟，用于构造空闲时长与指针状态
     */
    private static final class FakeInput implements InputSnapshot {
        // 当前模拟时刻，单位为纳秒
        private long now = 1_000_000_000L;
        // 键盘按下次数
        private long keys;
        // 鼠标按下次数
        private long mice;
        // 最近一次活动时刻，单位为纳秒
        private long lastActivity = now;
        // 指针是否位于宠物窗口内
        private boolean pointerInside;

        /**
         * 读取按键次数
         * 返回键盘按下次数
         */
        @Override
        public long keyPressCount() {
            return keys;
        }

        /**
         * 读取鼠标次数
         * 返回鼠标按下次数
         */
        @Override
        public long mousePressCount() {
            return mice;
        }

        /**
         * 读取指针横坐标
         * 返回指针横坐标，固定为 100
         */
        @Override
        public double pointerX() {
            return 100;
        }

        /**
         * 读取指针纵坐标
         * 返回指针纵坐标，固定为 100
         */
        @Override
        public double pointerY() {
            return 100;
        }

        /**
         * 读取指针状态
         * 返回指针是否位于宠物窗口内
         */
        @Override
        public boolean pointerInside() {
            return pointerInside;
        }

        /**
         * 换算空闲时长
         * 把距上次活动的时间换算为毫秒
         */
        @Override
        public long idleMillis() {
            return Math.max(0, (now - lastActivity) / 1_000_000L);
        }

        /**
         * 读取当前时刻
         * 返回当前模拟时刻
         */
        @Override
        public long nowNanos() {
            return now;
        }
    }

    /**
     * 模拟存储
     *
     * 基于哈希表的内存实现，替代落盘的持久化存储
     */
    private static final class FakeStorage implements PetStorage {
        // 以键值对形式保存的存储内容
        private final Map<String, String> values = new HashMap<>();

        /**
         * 获取文本
         * 读取字符串值，缺失时返回默认值
         */
        @Override
        public String get(String key, String fallback) {
            return values.getOrDefault(key, fallback);
        }

        /**
         * 保存文本
         * 写入字符串值
         */
        @Override
        public void put(String key, String value) {
            values.put(key, value);
        }

        /**
         * 获取整数
         * 读取整数值，缺失时返回默认值
         */
        @Override
        public int getInt(String key, int fallback) {
            String value = values.get(key);
            return value == null ? fallback : Integer.parseInt(value);
        }

        /**
         * 保存整数
         * 以字符串形式写入整数值
         */
        @Override
        public void putInt(String key, int value) {
            put(key, Integer.toString(value));
        }

        /**
         * 获取长整数
         * 读取长整数值，缺失时返回默认值
         */
        @Override
        public long getLong(String key, long fallback) {
            String value = values.get(key);
            return value == null ? fallback : Long.parseLong(value);
        }

        /**
         * 保存长整数
         * 以字符串形式写入长整数值
         */
        @Override
        public void putLong(String key, long value) {
            put(key, Long.toString(value));
        }

        /**
         * 获取浮点值
         * 读取浮点值，缺失时返回默认值
         */
        @Override
        public double getDouble(String key, double fallback) {
            String value = values.get(key);
            return value == null ? fallback : Double.parseDouble(value);
        }

        /**
         * 保存浮点值
         * 以字符串形式写入浮点值
         */
        @Override
        public void putDouble(String key, double value) {
            put(key, Double.toString(value));
        }

        /**
         * 获取布尔值
         * 读取布尔值，缺失时返回默认值
         */
        @Override
        public boolean getBoolean(String key, boolean fallback) {
            String value = values.get(key);
            return value == null ? fallback : Boolean.parseBoolean(value);
        }

        /**
         * 保存布尔值
         * 以字符串形式写入布尔值
         */
        @Override
        public void putBoolean(String key, boolean value) {
            put(key, Boolean.toString(value));
        }

        /**
         * 删除键值
         * 同时丢弃该键对应的取值
         */
        @Override
        public void remove(String key) {
            values.remove(key);
        }

        /**
         * 跳过落盘
         * 空实现，内存数据无需写出
         */
        @Override
        public void flush() {
        }
    }

    /**
     * 模拟配置
     *
     * 基于属性表的只读实现，供测试读取 pet.properties 中的取值
     */
    private static final class FakeConfig implements PetConfig {
        // 宠物属性表提供的原始配置
        private final Properties properties;

        /**
         * 创建模拟配置
         * 保存待读取的属性表
         */
        private FakeConfig(Properties properties) {
            this.properties = properties;
        }

        /**
         * 读取字符串配置
         * 缺失时返回默认值
         */
        @Override
        public String get(String key, String fallback) {
            return properties.getProperty(key, fallback);
        }

        /**
         * 读取整数配置
         * 缺失或解析失败时返回默认值
         */
        @Override
        public int getInt(String key, int fallback) {
            try {
                return Integer.parseInt(get(key, "").strip());
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        /**
         * 读取浮点配置
         * 缺失或解析失败时返回默认值
         */
        @Override
        public double getDouble(String key, double fallback) {
            try {
                return Double.parseDouble(get(key, "").strip());
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        /**
         * 读取布尔配置
         * 兼容 true/1/yes/on 等写法
         */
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

        /**
         * 读取配置键
         * 返回全部配置键
         */
        @Override
        public Set<String> keys() {
            return properties.stringPropertyNames();
        }
    }

    /**
     * 模拟上下文
     *
     * 聚合各类测试替身，为宠物提供视图、输入、存储与配置
     */
    private static final class FakeContext implements PetContext {
        // 宠物描述信息
        private final PetDescriptor descriptor;
        // 测试用宠物视图
        private final FakeView view;
        // 测试用输入快照
        private final FakeInput input;
        // 测试用宠物存储
        private final FakeStorage storage;
        // 测试用宠物配置
        private final FakeConfig config;

        /**
         * 创建模拟上下文
         * 保存上下文所需的各个组件
         */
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

        /**
         * 读取标识
         * 返回宠物标识
         */
        @Override
        public String id() {
            return descriptor.id();
        }

        /**
         * 读取描述
         * 返回宠物描述信息
         */
        @Override
        public PetDescriptor descriptor() {
            return descriptor;
        }

        /**
         * 读取视图
         * 返回宠物视图
         */
        @Override
        public PetView view() {
            return view;
        }

        /**
         * 读取输入快照
         * 返回输入快照
         */
        @Override
        public InputSnapshot input() {
            return input;
        }

        /**
         * 读取存储
         * 返回宠物存储
         */
        @Override
        public PetStorage storage() {
            return storage;
        }

        /**
         * 读取配置
         * 返回宠物配置
         */
        @Override
        public PetConfig config() {
            return config;
        }

        /**
         * 输出日志
         * 把日志写入标准输出
         */
        @Override
        public void log(String message) {
            System.out.println("[smoke] " + message);
        }

        /**
         * 输出气泡
         * 把气泡文字写入标准输出
         */
        @Override
        public void showBubble(String text, long millis) {
            System.out.println("[smoke] bubble: " + text);
        }
    }
}
