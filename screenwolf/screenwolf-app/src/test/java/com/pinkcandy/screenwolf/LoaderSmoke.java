package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.api.PetApi;
import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.data.DataDirectory;
import com.pinkcandy.screenwolf.api.entity.EntityDescriptor;
import com.pinkcandy.screenwolf.api.entity.EntityKind;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.item.Item;
import com.pinkcandy.screenwolf.api.item.ItemContext;
import com.pinkcandy.screenwolf.api.item.ItemDescriptor;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetContext;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.signal.EntitySignal;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.signal.SignalListener;
import com.pinkcandy.screenwolf.api.signal.Signals;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.ItemView;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;
import com.pinkcandy.screenwolf.loader.EntityDirectory;
import com.pinkcandy.screenwolf.loader.EntityJarLoader;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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
        // 实体目录默认取 data/entities，也可由第一个命令行参数指定
        Path entitiesDirectory = Path.of(args.length > 0 ? args[0] : "data/entities");
        // 扫描目录并加载全部实体，得到加载报告
        EntityDirectory directory = new EntityDirectory(entitiesDirectory);
        EntityDirectory.LoadReport report = directory.loadAll();

        check(report.errors().isEmpty(), "加载错误应不存在: " + report.errors());
        check(report.pets().size() == 2, "应加载 2 只内置宠物，实际 " + report.pets().size());
        check(report.items().size() == 1, "应加载 1 个内置物品，实际 " + report.items().size());
        check(report.entities().size() == 3, "应加载 3 个内置实体，实际 " + report.entities().size());

        // 从加载结果中按 id 取出两只内置宠物
        LoadedEntity loaded = report.pets().stream()
            .filter(pet -> "pet_demo".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 pet_demo"));
        LoadedEntity blue = report.pets().stream()
            .filter(pet -> "pet_skybluehound".equals(pet.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置宠物 pet_skybluehound"));
        // 示例宠物的描述信息，供后续断言使用
        PetDescriptor descriptor = loaded.petDescriptor();
        check(loaded.isBuiltin(), "示例宠物应为内置宠物");
        check(blue.isBuiltin(), "蓝狗应为内置宠物");
        check("蓝狗".equals(blue.name()), "蓝狗名称不正确");
        check(blue.frames("default").size() == 9, "蓝狗 default 应有 9 帧");
        check(blue.frameWidth() == 64 && blue.frameHeight() == 64, "蓝狗帧尺寸应为 64x64");
        check(blue.icon().length > 0, "蓝狗应包含图标");
        check(descriptor.id().equals("pet_demo"), "id 应为 pet_demo");
        check(descriptor.apiVersion() == PetApi.VERSION, "API 版本应为 " + PetApi.VERSION);
        check(descriptor.kind() == EntityKind.PET, "宠物描述类型应为 PET");
        for (String animation : new String[]{"default", "focus", "dizzy", "press", "touch", "rest", "move"}) {
            check(descriptor.animations().containsKey(animation), "应包含 " + animation + " 动画");
        }
        check(descriptor.mainClass().equals(PetApi.DEFAULT_PET_CLASS), "小灰狼应为纯数据宠物");
        check(blue.petDescriptor().mainClass().equals(PetApi.DEFAULT_PET_CLASS), "蓝狗应为纯数据宠物");
        check(loaded.frameWidth() == 64 && loaded.frameHeight() == 64, "帧尺寸应为 64x64");
        check(loaded.frames("default").size() == 9, "小灰狼 default 应有 9 帧");
        check(loaded.icon().length > 0, "应包含图标");

        // 反射创建宠物实例，并组装无界面运行所需的测试替身
        Pet pet = (Pet) loaded.newInstance();
        // 视图记录动画与位置，输入、存储与配置均使用内存实现
        FakeView view = new FakeView(descriptor);
        FakeInput input = new FakeInput();
        FakeStorage storage = new FakeStorage();
        FakeConfig config = new FakeConfig(loaded.properties());
        FakeSignalBus petBus = new FakeSignalBus("pet_demo");
        FakeContext context = new FakeContext(descriptor, view, input, storage, config, petBus);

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

        // 取出内置物品并校验描述信息
        LoadedEntity bone = report.items().stream()
            .filter(item -> "item_toybone".equals(item.id()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("缺少内置物品 item_toybone"));
        ItemDescriptor boneDescriptor = bone.itemDescriptor();
        check(bone.isItem() && bone.isBuiltin(), "玩具骨头应为内置物品");
        check(boneDescriptor.kind() == EntityKind.ITEM, "物品描述类型应为 ITEM");
        check(boneDescriptor.layer() == EntityLayer.OVERLAY, "玩具骨头应位于覆盖层");
        check(boneDescriptor.interactive(), "玩具骨头应可交互");
        check(boneDescriptor.mainClass().equals(PetApi.DEFAULT_ITEM_CLASS), "玩具骨头应为纯数据物品");
        check(boneDescriptor.animations().containsKey("default") && boneDescriptor.animations().containsKey("use"),
            "玩具骨头应包含 default 与 use 动画");
        check(bone.frames("default").size() == 4, "玩具骨头 default 应有 4 帧");
        check(bone.frames("use").size() == 6, "玩具骨头 use 应有 6 帧");
        check(bone.frameWidth() == 32 && bone.frameHeight() == 32, "玩具骨头帧尺寸应为 32x32");

        // 物品实例：点击激活、使用动画与恢复待机
        Item item = (Item) bone.newInstance();
        FakeView itemView = new FakeView(boneDescriptor);
        FakeInput itemInput = new FakeInput();
        FakeStorage itemStorage = new FakeStorage();
        FakeConfig itemConfig = new FakeConfig(bone.properties());
        FakeSignalBus itemBus = new FakeSignalBus("item_toybone");
        FakeItemContext itemContext = new FakeItemContext(
            boneDescriptor, itemView, itemInput, itemStorage, itemConfig, itemBus
        );
        item.onLoad(itemContext);
        check("default".equals(itemView.currentAnimation()), "物品加载后应播放 default，实际 " + itemView.currentAnimation());
        item.onEvent(new PetEvent.PointerEntered(10, 10));
        item.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 1, 10, 10));
        Signal activation = itemBus.sent.stream()
            .filter(signal -> Signals.ITEM_ACTIVATED.equals(signal.name()))
            .findFirst()
            .orElse(null);
        check(activation != null, "点击可交互物品应广播 item.activated");
        check(activation != null && "item_toybone".equals(activation.sourceId()) && activation.isBroadcast(),
            "物品激活信号应以物品为来源广播");
        check(activation != null && activation.payload() instanceof EntitySignal itemSignal
            && "item_toybone".equals(itemSignal.entityId())
            && "item".equals(itemSignal.kind())
            && "activated".equals(itemSignal.action()),
            "物品激活信号应携带物品自己的载荷");
        // 物品支持拖拽：按住主键拖动后窗口跟随指针，且拖拽后的点击不会误触发激活
        item.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, 10, 10, 1));
        item.onEvent(new PetEvent.Dragged(70, 50, 60, 40));
        check(Math.abs(itemView.x() - 60) < 0.001 && Math.abs(itemView.y() - 40) < 0.001,
            "物品窗口应跟随拖拽，实际位置 " + itemView.x() + "," + itemView.y());
        item.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 70, 50));
        item.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 1, 70, 50));
        long activationAfterDrag = itemBus.sent.stream()
            .filter(signal -> Signals.ITEM_ACTIVATED.equals(signal.name()))
            .count();
        check(activationAfterDrag == 1, "拖拽结束后的点击不应再次激活物品，实际次数 " + activationAfterDrag);
        // 拖拽之后再次正常点击仍可激活
        item.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, 80, 60, 1));
        item.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 80, 60));
        item.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 1, 80, 60));
        long activationAfterClick = itemBus.sent.stream()
            .filter(signal -> Signals.ITEM_ACTIVATED.equals(signal.name()))
            .count();
        check(activationAfterClick == 2, "拖拽后再次点击应能激活物品，实际次数 " + activationAfterClick);
        // 投掷：快速向右拖动后松手，玩具骨头会继续滑动一段距离再停稳
        double pressX = itemView.x() + 10;
        double pressY = itemView.y() + 10;
        item.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, pressX, pressY, 1));
        for (int i = 1; i <= 4; i++) {
            itemInput.now += 10_000_000L;
            item.onEvent(new PetEvent.Dragged(pressX + i * 40, pressY, 40, 0));
        }
        item.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, pressX + 160, pressY));
        double releaseX = itemView.x();
        check(Math.abs(releaseX - (pressX - 10 + 160)) < 0.001, "松开前窗口应跟随拖动，实际 " + releaseX);
        for (int i = 0; i < 300; i++) {
            itemInput.now += 16_000_000L;
            item.onTick(16_000_000L);
        }
        check(itemView.x() > releaseX + 10.0, "松手后玩具骨头应滑出一段距离，实际 " + itemView.x());
        check(itemView.x() + itemView.width() <= 1920.0 + 0.001, "投掷后物品不应飞出屏幕");
        double stoppedX = itemView.x();
        itemInput.now += 16_000_000L;
        item.onTick(16_000_000L);
        check(Math.abs(itemView.x() - stoppedX) < 0.001, "玩具骨头滑动结束后应停稳");
        check(itemBus.sent.stream().anyMatch(signal -> Signals.ITEM_LANDED.equals(signal.name())
            && signal.payload() instanceof EntitySignal landSignal
            && "item_toybone".equals(landSignal.entityId())), "投掷停稳后应广播 item.landed");
        // 靠右边缘向右投掷时应被屏幕边界拦住
        item.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, itemView.x() + 10, itemView.y() + 10, 1));
        itemInput.now += 10_000_000L;
        item.onEvent(new PetEvent.Dragged(1659, itemView.y() + 10, 1659 - (itemView.x() + 10), 0));
        item.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 1659, itemView.y() + 10));
        for (int i = 0; i < 120; i++) {
            itemInput.now += 16_000_000L;
            item.onTick(16_000_000L);
        }
        check(itemView.x() + itemView.width() <= 1920.0 + 0.001, "向右投掷不能越过屏幕右边界，实际 " + itemView.x());
        // 收到 item.used 后播放使用动画，结束后回到待机
        item.signal(Signal.direct(
            Signals.ITEM_USED,
            "pet_demo",
            "item_toybone",
            new EntitySignal("pet_demo", "pet", "used", 0, 0, 256, 256)
        ));
        check("use".equals(itemView.currentAnimation()), "收到 item.used 后物品应播放 use，实际 " + itemView.currentAnimation());
        itemInput.now += 2_000_000_000L;
        item.onTick(16_000_000L);
        check(!"use".equals(itemView.currentAnimation()), "使用动画结束后物品应回到待机动画");

        // 宠物与物品的完整信号互动：激活信号 → 宠物走到物品旁 → 回发 item.used
        input.now += 10_000_000_000L;
        pet.onTick(16_000_000L);
        petBus.dispatch(new Signal(
            Signals.ITEM_ACTIVATED,
            "item_toybone",
            "",
            new EntitySignal("item_toybone", "item", "activated", 300, 300, 96, 96)
        ));
        boolean usedSignalArrived = false;
        for (int i = 0; i < 300 && !usedSignalArrived; i++) {
            input.now += 16_000_000L;
            pet.onTick(16_000_000L);
            usedSignalArrived = petBus.sent.stream().anyMatch(signal -> Signals.ITEM_USED.equals(signal.name()));
        }
        Signal used = petBus.sent.stream()
            .filter(signal -> Signals.ITEM_USED.equals(signal.name()))
            .findFirst()
            .orElse(null);
        check(used != null, "宠物到达物品旁后应定向发送 item.used");
        check(used != null && "item_toybone".equals(used.targetId()) && "pet_demo".equals(used.sourceId()),
            "item.used 应发给物品且来源为宠物");
        check(used != null && used.payload() instanceof EntitySignal petSignal
            && "pet_demo".equals(petSignal.entityId())
            && "pet".equals(petSignal.kind())
            && "used".equals(petSignal.action()),
            "item.used 应携带宠物自己的载荷");
        check("touch".equals(view.currentAnimation()), "宠物使用物品时应播放 touch，实际 " + view.currentAnimation());
        check(Math.abs(view.x() - (300 + 48 - 128)) < 1.0 && Math.abs(view.y() - (396 - 256)) < 1.0,
            "宠物应走到物品旁，实际位置 " + view.x() + "," + view.y());
        // 玩具骨头被抛出并停稳后广播 item.landed，附近的宠物应再次靠近新落点互动
        long usedBefore = petBus.sent.stream().filter(signal -> Signals.ITEM_USED.equals(signal.name())).count();
        input.now += 5_000_000_000L;
        pet.onTick(16_000_000L);
        petBus.dispatch(new Signal(
            Signals.ITEM_LANDED,
            "item_toybone",
            "",
            new EntitySignal("item_toybone", "item", "landed", 500, 300, 96, 96)
        ));
        long usedAfter = usedBefore;
        for (int i = 0; i < 300 && usedAfter == usedBefore; i++) {
            input.now += 16_000_000L;
            pet.onTick(16_000_000L);
            usedAfter = petBus.sent.stream().filter(signal -> Signals.ITEM_USED.equals(signal.name())).count();
        }
        check(usedAfter > usedBefore, "宠物收到 item.landed 后应靠近落点并再次发送 item.used");
        check(Math.abs(view.x() - (500 + 48 - 128)) < 1.0 && Math.abs(view.y() - (396 - 256)) < 1.0,
            "宠物应走到抛出后的落点旁，实际位置 " + view.x() + "," + view.y());

        // 依次验证纯数据宠物、物品 jar 与内置实体的删除保护
        verifyAssetOnlyPet(loaded);
        verifyItemJar(bone);
        verifyBuiltinNotDeletable(directory, loaded);
        verifySettingsAndDataDirectory();
        item.onUnload();
        pet.onUnload();
        loaded.close();
        bone.close();
        blue.close();

        // 输出通过的断言总数，供调用方判断结果
        System.out.println("ENTITY LOADER SMOKE OK checks=" + checks);
    }

    /**
     * 校验删除保护
     * 确认内置实体不允许被删除，并检查错误信息说明了具体原因
     */
    private static void verifyBuiltinNotDeletable(EntityDirectory directory, LoadedEntity builtin) {
        try {
            directory.delete(builtin);
            throw new AssertionError("内置实体不应允许删除");
        } catch (IOException expected) {
            check(expected.getMessage().contains("内置实体"), "删除内置实体的错误信息应说明原因");
        }
    }

    /**
     * 校验纯数据宠物
     * 用临时 jar 构造只含配置与图片的宠物，验证其回退到内置实现并复用内置互动
     */
    private static void verifyAssetOnlyPet(LoadedEntity source) throws Exception {
        // 借用示例宠物的首帧作为临时宠物的图片
        byte[] frame = source.frames("default").get(0);
        Path temp = Files.createTempDirectory("screenwolf-smoke");
        Path jar = temp.resolve("asset_only.jar");
        try {
            // 只声明最小配置，不提供自定义宠物入口类
            String properties = """
                schema=%d
                id=asset_only
                name=AssetOnly
                version=1.0.0
                scale=2
                defaultAnimation=default
                fps=8
                """.formatted(PetApi.VERSION);
            // 把配置与单帧图片写入临时 jar
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
                put(zip, "pet.properties", properties.getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/animations/default/frame_0001.png", frame);
            }

            // 缺少自定义入口类时应使用内置的 BasicPet
            try (LoadedEntity assetOnly = new EntityJarLoader().load(jar)) {
                check(assetOnly.descriptor().mainClass().equals(PetApi.DEFAULT_PET_CLASS), "纯数据宠物应使用 BasicPet");
                check(assetOnly.kind() == EntityKind.PET, "pet.properties 应被识别为宠物");
                Pet basic = (Pet) assetOnly.newInstance();
                FakeView view = new FakeView(assetOnly.petDescriptor());
                FakeInput input = new FakeInput();
                FakeStorage storage = new FakeStorage();
                FakeConfig config = new FakeConfig(assetOnly.properties());
                FakeContext context = new FakeContext(
                    assetOnly.petDescriptor(), view, input, storage, config, new FakeSignalBus("asset_only")
                );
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
     * 校验纯数据物品
     * 用临时 jar 构造只含 item.properties 与图片的物品，验证清单文件名推断类型、层级与入口类回退，
     * 同时确认把它当作宠物导入会被拒绝
     */
    private static void verifyItemJar(LoadedEntity bone) throws Exception {
        byte[] frame = bone.frames("default").get(0);
        Path temp = Files.createTempDirectory("screenwolf-item-smoke");
        Path jar = temp.resolve("asset_item.jar");
        try {
            String properties = """
                schema=%d
                id=asset_item
                name=AssetItem
                version=1.0.0
                scale=2
                layer=background
                interactive=false
                defaultAnimation=default
                fps=8
                """.formatted(PetApi.VERSION);
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
                put(zip, "item.properties", properties.getBytes(StandardCharsets.UTF_8));
                put(zip, "assets/animations/default/frame_0001.png", frame);
            }

            try (LoadedEntity assetItem = new EntityJarLoader().load(jar)) {
                check(assetItem.kind() == EntityKind.ITEM, "item.properties 应被识别为物品");
                check(assetItem.itemDescriptor().layer() == EntityLayer.BACKGROUND, "物品应解析背景层");
                check(!assetItem.itemDescriptor().interactive(), "物品应解析装饰开关");
                check(assetItem.descriptor().mainClass().equals(PetApi.DEFAULT_ITEM_CLASS), "纯数据物品应使用 BasicItem");
                Item item = (Item) assetItem.newInstance();
                FakeView view = new FakeView(assetItem.itemDescriptor());
                FakeInput input = new FakeInput();
                FakeStorage storage = new FakeStorage();
                FakeConfig config = new FakeConfig(assetItem.properties());
                FakeSignalBus bus = new FakeSignalBus("asset_item");
                FakeItemContext context = new FakeItemContext(
                    assetItem.itemDescriptor(), view, input, storage, config, bus
                );
                item.onLoad(context);
                check("default".equals(view.currentAnimation()), "纯数据物品应播放 default");
                // 装饰物品不响应悬停与点击激活，但仍然可以拖拽摆放
                item.onEvent(new PetEvent.PointerEntered(10, 10));
                item.onEvent(new PetEvent.Clicked(PetEvent.Button.PRIMARY, 1, 10, 10));
                check(bus.sent.stream().noneMatch(signal -> Signals.ITEM_ACTIVATED.equals(signal.name())),
                    "装饰物品不应广播激活信号");
                item.onEvent(new PetEvent.Pressed(PetEvent.Button.PRIMARY, 12, 12, 1));
                item.onEvent(new PetEvent.Dragged(92, 52, 80, 40));
                item.onEvent(new PetEvent.Released(PetEvent.Button.PRIMARY, 92, 52));
                check(Math.abs(view.x() - 80) < 0.001 && Math.abs(view.y() - 40) < 0.001,
                    "装饰物品也应支持拖拽，实际位置 " + view.x() + "," + view.y());
                item.onUnload();
            }

            // 同一物品 jar 作为宠物导入时应被拒绝，且不会复制到实体目录
            Path tempDir = Files.createTempDirectory("screenwolf-item-dir");
            try {
                EntityDirectory tempDirectory = new EntityDirectory(tempDir);
                boolean rejected = false;
                try {
                    tempDirectory.importJar(jar, EntityKind.PET);
                } catch (IOException expected) {
                    rejected = true;
                }
                check(rejected, "物品 jar 不应能通过宠物导入");
                check(tempDirectory.listJars().isEmpty(), "被拒绝的 jar 不应复制到实体目录");
            } finally {
                Files.deleteIfExists(tempDir);
            }
        } finally {
            Files.deleteIfExists(jar);
            Files.deleteIfExists(temp);
        }
    }

    /**
     * 校验设置与数据目录
     * 验证物品放置状态可以随设置保存并读取，数据目录准备时会建立 entities 等标准子目录
     */
    private static void verifySettingsAndDataDirectory() throws Exception {
        Path temp = Files.createTempDirectory("screenwolf-config-smoke");
        try {
            Path settingsFile = temp.resolve("settings.properties");
            AppSettings settings = new AppSettings();
            check(!settings.isItemEnabled("item_toybone", false), "未手动设置时应使用实体配置的默认不放置状态");
            settings.setItemEnabled("item_toybone", true, false);
            settings.save(settingsFile);
            AppSettings loaded = AppSettings.load(settingsFile);
            check(loaded.isItemEnabled("item_toybone", false), "物品放置状态应随设置保存");

            // 数据目录准备应创建 entities 目录且不创建其他实体目录
            Path freshRoot = temp.resolve("fresh-data");
            DataDirectory.prepare(freshRoot);
            check(Files.isDirectory(freshRoot.resolve(DataDirectory.ENTITIES_DIR)), "数据目录应包含 entities");
            check(!Files.exists(freshRoot.resolve("pets")), "数据目录不应创建 pets 目录");
        } finally {
            try (var walk = Files.walk(temp)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 清理临时文件失败不影响测试结果
                    }
                });
            }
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
    private static final class FakeView implements PetView, ItemView {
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
        private FakeView(EntityDescriptor descriptor) {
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
        // 测试用信号总线
        private final FakeSignalBus signals;

        /**
         * 创建模拟上下文
         * 保存上下文所需的各个组件
         */
        private FakeContext(
            PetDescriptor descriptor,
            FakeView view,
            FakeInput input,
            FakeStorage storage,
            FakeConfig config,
            FakeSignalBus signals
        ) {
            this.descriptor = descriptor;
            this.view = view;
            this.input = input;
            this.storage = storage;
            this.config = config;
            this.signals = signals;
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

        /**
         * 读取信号总线
         * 返回测试用信号总线
         */
        @Override
        public SignalBus signals() {
            return signals;
        }
    }

    /**
     * 模拟物品上下文
     *
     * 聚合物品测试替身，为物品提供物品描述、物品视图、输入、存储、配置与信号总线
     */
    private static final class FakeItemContext implements ItemContext {
        // 物品描述信息
        private final ItemDescriptor descriptor;
        // 测试用物品视图
        private final FakeView view;
        // 测试用输入快照
        private final FakeInput input;
        // 测试用物品存储
        private final FakeStorage storage;
        // 测试用物品配置
        private final FakeConfig config;
        // 测试用信号总线
        private final FakeSignalBus signals;

        /**
         * 创建模拟上下文
         * 保存上下文所需的各个组件
         */
        private FakeItemContext(
            ItemDescriptor descriptor,
            FakeView view,
            FakeInput input,
            FakeStorage storage,
            FakeConfig config,
            FakeSignalBus signals
        ) {
            this.descriptor = descriptor;
            this.view = view;
            this.input = input;
            this.storage = storage;
            this.config = config;
            this.signals = signals;
        }

        /**
         * 读取标识
         * 返回物品标识
         */
        @Override
        public String id() {
            return descriptor.id();
        }

        /**
         * 读取描述
         * 返回物品描述信息
         */
        @Override
        public ItemDescriptor descriptor() {
            return descriptor;
        }

        /**
         * 读取视图
         * 返回物品视图
         */
        @Override
        public ItemView view() {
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
         * 返回物品存储
         */
        @Override
        public PetStorage storage() {
            return storage;
        }

        /**
         * 读取配置
         * 返回物品配置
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
            System.out.println("[smoke-item] " + message);
        }

        /**
         * 输出气泡
         * 把气泡文字写入标准输出
         */
        @Override
        public void showBubble(String text, long millis) {
            System.out.println("[smoke-item] bubble: " + text);
        }

        /**
         * 读取信号总线
         * 返回测试用信号总线
         */
        @Override
        public SignalBus signals() {
            return signals;
        }
    }

    /**
     * 模拟信号总线
     *
     * 内存实现：记录当前实体发出的信号，支持订阅、取消订阅与手动派发信号，
     * 用于在不依赖 JavaFX 的情况下验证宠物与物品的信号交互
     */
    private static final class FakeSignalBus implements SignalBus {
        // 总线所属实体 id，发送信号时自动写成来源
        private final String ownerId;
        // 已发出的信号记录，保持发送顺序
        private final List<Signal> sent = new ArrayList<>();
        // 信号名到监听器的订阅表
        private final Map<String, List<SignalListener>> listeners = new LinkedHashMap<>();

        /**
         * 创建模拟总线
         * 记录所属实体 id
         */
        private FakeSignalBus(String ownerId) {
            this.ownerId = ownerId;
        }

        /**
         * 发送信号
         * 写入来源 id 后记录，并同步投递给本地订阅者
         */
        @Override
        public void send(Signal signal) {
            Signal enriched = new Signal(signal.name(), ownerId, signal.targetId(), signal.payload());
            sent.add(enriched);
            deliver(enriched);
        }

        /**
         * 派发外部信号
         * 模拟路由器把来自其他实体的信号投递给当前实体
         */
        private void dispatch(Signal signal) {
            deliver(signal);
        }

        /**
         * 投递信号
         * 通知精确订阅者与通配符订阅者，定向信号只投递给当前实体时才生效
         */
        private void deliver(Signal signal) {
            if (!signal.isFor(ownerId) && !signal.isBroadcast()) {
                return;
            }
            notifyAll(signal, listeners.get(signal.name()));
            notifyAll(signal, listeners.get(Signals.WILDCARD));
        }

        /**
         * 逐个通知监听器
         * 复制列表后遍历，避免回调中修改订阅导致并发修改
         */
        private void notifyAll(Signal signal, List<SignalListener> list) {
            if (list == null) {
                return;
            }
            for (SignalListener listener : List.copyOf(list)) {
                listener.onSignal(signal);
            }
        }

        /**
         * 订阅信号
         * 同一监听器重复订阅只保留一次
         */
        @Override
        public void subscribe(String name, SignalListener listener) {
            List<SignalListener> list = listeners.computeIfAbsent(name, key -> new ArrayList<>());
            if (!list.contains(listener)) {
                list.add(listener);
            }
        }

        /**
         * 取消订阅
         * 移除指定信号名下的监听器
         */
        @Override
        public void unsubscribe(String name, SignalListener listener) {
            List<SignalListener> list = listeners.get(name);
            if (list != null) {
                list.remove(listener);
            }
        }

        /**
         * 清空订阅
         * 移除全部监听器
         */
        @Override
        public void clear() {
            listeners.clear();
        }
    }
}
