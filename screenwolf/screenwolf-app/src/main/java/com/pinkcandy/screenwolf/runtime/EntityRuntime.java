package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.AppSettings;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.item.ItemDescriptor;
import com.pinkcandy.screenwolf.api.signal.EntitySignal;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.Signals;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 实体运行时
 *
 * <p>所有桌面实体的运行时集合：负责宠物与物品的启动、每帧推进、信号的统一投递、
 * 设置变更、物品的动态放置与移除，以及窗口层叠顺序的维护。单只实体出错时只记录日志和清理自己，
 * 不影响其他实体。</p>
 *
 * <p>渲染顺序固定为：背景物品 → 宠物 → 覆盖物品。每次有窗口显示、关闭或获得焦点后，
 * 运行时按该顺序依次把窗口置前，保证覆盖物品（如玩具骨头）始终显示在宠物上方，
 * 宠物始终显示在背景物品（如狗窝）上方。</p>
 *
 * <p>调用方是 JavaFX 应用线程（{@code AnimationTimer} 与菜单事件），因此内部
 * 直接用普通集合保存会话；遍历前先做快照，避免会话在自己回调里被增删。</p>
 */
public final class EntityRuntime {
    // 全局输入统计，传给每个实体窗口与会话
    private final GlobalInput globalInput;
    // 存档根目录，每个实体在其下写 <id>.properties
    private final Path saveDirectory;
    // 日志输出回调，允许为 null
    private final Consumer<String> logger;
    // 信号路由器，负责订阅登记与按帧投递
    private final SignalRouter router;
    // 状态变化监听器，物品窗口等界面用来同步显示
    private final List<Runnable> changeListeners = new ArrayList<>();
    // 已成功启动的宠物会话，启动时追加，停止时清空
    private final List<PetSession> petSessions = new ArrayList<>();
    // 本次游戏载入的全部物品，按 id 保存，未放置的物品也在这里，关闭游戏时统一释放
    private final Map<String, LoadedEntity> itemCatalog = new LinkedHashMap<>();
    // 当前已放置到桌面的物品会话，保持放入顺序
    private final Map<String, ItemSession> activeItems = new LinkedHashMap<>();

    // 当前设置，游戏运行时有效
    private AppSettings settings;
    // 实体窗口的属主窗口
    private Window owner;
    // 游戏是否正在运行
    private boolean running;
    // 是否正在整理层叠顺序，避免重入
    private boolean applyingZOrder;
    // 上一次检查层叠顺序的纳秒时间戳
    private long lastZOrderCheckNanos;

    /**
     * 创建实体运行时
     * 保存全局输入、存档目录与日志回调，会话列表初始为空
     */
    public EntityRuntime(GlobalInput globalInput, Path saveDirectory, Consumer<String> logger) {
        this.globalInput = globalInput;
        this.saveDirectory = saveDirectory;
        this.logger = logger;
        this.router = new SignalRouter(logger);
    }

    /**
     * 启动游戏中的实体
     * 先登记全部物品，再按 背景物品 → 宠物 → 覆盖物品 的显示顺序启动已启用的实体。
     * 返回启动过程中的失败说明列表；用户没有显式设置像素缩放时采用实体描述里的默认缩放。
     * 窗口先显示再调用 load，因此实体在 load 里可以安全地改动画或弹气泡。
     *
     * @param pets 已启用的宠物，调用后由运行时持有并在停止时关闭
     * @param items 本次游戏可用的全部物品，是否放置由 settings 的物品启用状态决定
     */
    public List<String> start(List<LoadedEntity> pets, List<LoadedEntity> items, AppSettings settings, Window owner) {
        if (running) {
            stop();
        }
        this.settings = settings;
        this.owner = owner;
        this.running = true;
        this.applyingZOrder = false;
        this.lastZOrderCheckNanos = 0L;
        List<String> errors = new ArrayList<>();

        // 登记物品目录，类型不符或 id 重复的物品直接关闭并记录错误
        for (LoadedEntity item : items) {
            if (item == null) {
                continue;
            }
            if (!item.isItem()) {
                errors.add(item.name() + "：不是物品实体");
                closeEntity(item);
                continue;
            }
            if (itemCatalog.putIfAbsent(item.id(), item) != null) {
                errors.add(item.id() + "：物品 id 重复");
                closeEntity(item);
            }
        }

        // 先启动已启用的背景物品
        for (String id : List.copyOf(itemCatalog.keySet())) {
            LoadedEntity item = itemCatalog.get(id);
            if (item != null && item.itemDescriptor().layer() == EntityLayer.BACKGROUND
                && settings.isItemEnabled(id, item.itemDescriptor().defaultEnabled())) {
                activateItem(id, errors);
            }
        }

        // 再启动宠物
        int petIndex = 0;
        for (LoadedEntity pet : pets) {
            if (pet == null) {
                continue;
            }
            if (startPet(pet, petIndex, errors)) {
                petIndex++;
            }
        }

        // 最后启动已启用的覆盖物品
        for (String id : List.copyOf(itemCatalog.keySet())) {
            LoadedEntity item = itemCatalog.get(id);
            if (item != null && item.itemDescriptor().layer() == EntityLayer.OVERLAY
                && settings.isItemEnabled(id, item.itemDescriptor().defaultEnabled())) {
                activateItem(id, errors);
            }
        }

        router.flush();
        applyZOrder();
        notifyListeners();
        return errors;
    }

    /**
     * 启动一只宠物
     * 创建窗口与会话并显示加载，成功后加入宠物列表并广播 pet.spawned；失败时清理自身并记录错误
     */
    private boolean startPet(LoadedEntity loaded, int index, List<String> errors) {
        EntityWindow window = null;
        PetSession session = null;
        try {
            if (itemCatalog.containsKey(loaded.id())
                || petSessions.stream().anyMatch(existing -> existing.id().equals(loaded.id()))) {
                throw new IllegalArgumentException("实体 id 重复：" + loaded.id());
            }
            // 强制调整开启时使用设置中的缩放，否则使用实体配置的默认缩放
            double scale = settings.forceAdjust()
                ? settings.pixelScale()
                : loaded.descriptor().defaultScale();
            window = new EntityWindow(
                loaded,
                owner,
                scale,
                settings.alwaysOnTop(),
                settings.isDebugEnabled(),
                globalInput
            );
            if (Win32Window.available()) {
                window.setRestackCallback(this::applyZOrder);
            }
            session = new PetSession(loaded, window, globalInput, saveDirectory, logger, router);
            window.setSession(session);

            // 有上次保存的位置与翻转状态时优先恢复，否则采用初始位置
            if (session.hasStoredPosition()) {
                window.placeAt(session.storedX(), session.storedY());
            } else {
                double[] position = initialPosition(index, window);
                window.placeAt(position[0], position[1]);
            }
            window.setFlipX(session.storedFlipX());
            window.show();
            // 窗口已显示，宠物在 onLoad 里就能弹气泡或设置动画
            session.load();

            petSessions.add(session);
            router.send(Signal.broadcast(
                Signals.PET_SPAWNED,
                loaded.id(),
                entitySignal(loaded, "spawned", window)
            ));
            return true;
        } catch (Throwable t) {
            String message = loaded.name() + "：" + rootMessage(t);
            errors.add(message);
            log("宠物启动失败 " + message);
            t.printStackTrace(System.err);
            if (session != null) {
                session.close();
            } else if (window != null) {
                window.close();
            }
            closeEntity(loaded);
            return false;
        }
    }

    /**
     * 放置一个物品
     * 从物品目录取出实体并创建窗口与会话，成功后加入已放置列表并广播 item.placed；
     * 失败时关闭窗口、从目录移除该物品并记录错误
     */
    private boolean activateItem(String id, List<String> errors) {
        if (activeItems.containsKey(id)) {
            return true;
        }
        LoadedEntity loaded = itemCatalog.get(id);
        if (loaded == null) {
            errors.add("未找到物品：" + id);
            return false;
        }
        EntityWindow window = null;
        ItemSession session = null;
        try {
            // 强制调整开启时使用设置中的缩放，否则使用实体配置的默认缩放
            double scale = settings.forceAdjust()
                ? settings.pixelScale()
                : loaded.descriptor().defaultScale();
            window = new EntityWindow(
                loaded,
                owner,
                scale,
                settings.alwaysOnTop(),
                settings.isDebugEnabled(),
                globalInput
            );
            if (Win32Window.available()) {
                window.setRestackCallback(this::applyZOrder);
            }
            session = new ItemSession(loaded, window, globalInput, saveDirectory, logger, router);
            window.setSession(session);

            // 有上次保存的位置与翻转状态时优先恢复，否则采用初始位置
            if (session.hasStoredPosition()) {
                window.placeAt(session.storedX(), session.storedY());
            } else {
                double[] position = initialItemPosition(loaded, layerIndex(loaded), window);
                window.placeAt(position[0], position[1]);
            }
            window.setFlipX(session.storedFlipX());
            window.show();
            session.load();

            activeItems.put(id, session);
            router.send(Signal.broadcast(
                Signals.ITEM_PLACED,
                id,
                entitySignal(loaded, "placed", window)
            ));
            return true;
        } catch (Throwable t) {
            String message = loaded.name() + "：" + rootMessage(t);
            errors.add(message);
            log("物品放置失败 " + message);
            t.printStackTrace(System.err);
            if (session != null) {
                session.close();
            } else if (window != null) {
                window.close();
            }
            // 加载失败的物品无法再复用，从目录移除并释放
            itemCatalog.remove(id);
            closeEntity(loaded);
            return false;
        }
    }

    /**
     * 撤下一个物品
     * 广播 item.removed 后关闭其会话，LoadedEntity 保留在目录中可再次放置
     *
     * @param flush 是否立即投递信号并整理层叠与通知界面
     */
    private boolean deactivateItem(String id, boolean flush) {
        ItemSession session = activeItems.remove(id);
        if (session == null) {
            return false;
        }
        EntityWindow window = session.window();
        router.send(Signal.broadcast(
            Signals.ITEM_REMOVED,
            id,
            new EntitySignal(id, "item", "removed", window.x(), window.y(), window.width(), window.height())
        ));
        try {
            session.close();
        } catch (Throwable t) {
            log("关闭物品失败 " + id + "：" + t);
        }
        if (flush) {
            router.flush();
            applyZOrder();
        }
        return true;
    }

    /**
     * 计算物品在该层的显示序号
     * 统计目录中排在它前面且已经放置、处于同一层的物品数量，用于错开初始位置
     */
    private int layerIndex(LoadedEntity loaded) {
        EntityLayer layer = loaded.itemDescriptor().layer();
        int index = 0;
        for (Map.Entry<String, LoadedEntity> entry : itemCatalog.entrySet()) {
            if (entry.getKey().equals(loaded.id())) {
                break;
            }
            if (activeItems.containsKey(entry.getKey())
                && entry.getValue().itemDescriptor().layer() == layer) {
                index++;
            }
        }
        return index;
    }

    /**
     * 推进所有实体
     * 逐一更新每只宠物与每个已放置物品的逻辑与帧动画，然后统一投递本轮产生的信号；
     * 单个实体抛异常时只记录并继续下一个。
     * 播放速度在强制调整开启时使用传入的设置速度，否则使用实体配置的默认播放速度
     */
    public void tick(long deltaNanos, double speed) {
        if (!running) {
            return;
        }
        boolean forceAdjust = settings != null && settings.forceAdjust();
        for (PetSession session : List.copyOf(petSessions)) {
            try {
                double entitySpeed = forceAdjust ? speed : session.descriptor().defaultSpeed();
                session.tick(deltaNanos, entitySpeed);
            } catch (Throwable t) {
                log("宠物帧更新失败 " + session.id() + "：" + t);
                t.printStackTrace(System.err);
            }
        }
        for (ItemSession session : List.copyOf(activeItems.values())) {
            try {
                double entitySpeed = forceAdjust ? speed : session.descriptor().defaultSpeed();
                session.tick(deltaNanos, entitySpeed);
            } catch (Throwable t) {
                log("物品帧更新失败 " + session.id() + "：" + t);
                t.printStackTrace(System.err);
            }
        }
        router.flush();
        // 定期校验一次层叠顺序；系统偶尔会把被点击的窗口抬到上层，这里在下一拍之前把它放回原位
        long now = System.nanoTime();
        if (now - lastZOrderCheckNanos >= 250_000_000L) {
            lastZOrderCheckNanos = now;
            verifyZOrder();
        }
    }

    /**
     * 应用设置
     * 设置变更后把像素缩放与置顶状态应用到所有宠物与已放置物品的窗口
     */
    public void applySettings(AppSettings settings) {
        this.settings = settings;
        for (PetSession session : List.copyOf(petSessions)) {
            applyWindowSettings(session, settings);
        }
        for (ItemSession session : List.copyOf(activeItems.values())) {
            applyWindowSettings(session, settings);
        }
    }

    /**
     * 应用窗口设置
     * 把缩放与置顶写入单个窗口，失败时只记录日志
     */
    private void applyWindowSettings(EntitySession session, AppSettings settings) {
        try {
            double scale = settings.forceAdjust()
                ? settings.pixelScale()
                : session.descriptor().defaultScale();
            session.window().setScale(scale);
            session.window().setAlwaysOnTop(settings.alwaysOnTop());
            session.window().setDebug(settings.isDebugEnabled());
        } catch (Throwable t) {
            log("应用设置失败 " + session.id() + "：" + t);
        }
    }

    /**
     * 复位运行中的实体
     * 重新创建所有运行宠物的实体实例与物品会话，并把窗口摆回各自的初始位置。
     * 保留窗口与加载数据，适合调试模式快速恢复初始状态
     */
    public void resetEntities() {
        if (!running) {
            return;
        }
        router.dropPending();

        // 复位宠物：卸载旧实体，保持窗口并重建会话，再摆回初始位置
        List<PetSession> resetPets = new ArrayList<>();
        int petIndex = 0;
        for (PetSession old : List.copyOf(petSessions)) {
            LoadedEntity loaded = old.loaded;
            EntityWindow window = old.window();
            old.unloadForReset();
            // 复位时同时清空宿主保存的位置、翻转与计数信息
            old.resetBasicState();
            PetSession replacement = null;
            try {
                replacement = new PetSession(loaded, window, globalInput, saveDirectory, logger, router);
                window.setSession(replacement);
                double[] position = initialPosition(petIndex, window);
                window.placeAt(position[0], position[1]);
                window.setFlipX(false);
                replacement.load();
                resetPets.add(replacement);
                petIndex++;
            } catch (Throwable t) {
                log("复位宠物失败 " + old.id() + "：" + rootMessage(t));
                if (replacement != null) {
                    try {
                        replacement.close();
                    } catch (Throwable ignored) {
                        // 清理失败不向外抛出
                    }
                } else {
                    try {
                        window.close();
                    } catch (Throwable ignored) {
                        // 清理失败不向外抛出
                    }
                }
                closeEntity(loaded);
            }
        }
        petSessions.clear();
        petSessions.addAll(resetPets);

        // 复位物品：保持窗口重建会话，失败时从目录移除
        Map<String, ItemSession> resetItems = new LinkedHashMap<>();
        for (Map.Entry<String, ItemSession> entry : List.copyOf(activeItems.entrySet())) {
            ItemSession old = entry.getValue();
            LoadedEntity loaded = old.loaded;
            EntityWindow window = old.window();
            old.unloadForReset();
            // 复位时同时清空宿主保存的位置、翻转与计数信息
            old.resetBasicState();
            ItemSession replacement = null;
            try {
                replacement = new ItemSession(loaded, window, globalInput, saveDirectory, logger, router);
                window.setSession(replacement);
                resetItems.put(entry.getKey(), replacement);
            } catch (Throwable t) {
                log("复位物品失败 " + old.id() + "：" + rootMessage(t));
                if (replacement != null) {
                    try {
                        replacement.close();
                    } catch (Throwable ignored) {
                        // 清理失败不向外抛出
                    }
                } else {
                    try {
                        window.close();
                    } catch (Throwable ignored) {
                        // 清理失败不向外抛出
                    }
                }
                itemCatalog.remove(entry.getKey());
                closeEntity(loaded);
            }
        }
        activeItems.clear();
        activeItems.putAll(resetItems);

        // 按物品目录顺序重新计算各层初始位置并加载新会话
        int backgroundIndex = 0;
        int overlayIndex = 0;
        List<String> failedItems = new ArrayList<>();
        for (LoadedEntity catalogItem : List.copyOf(itemCatalog.values())) {
            ItemSession session = activeItems.get(catalogItem.id());
            if (session == null) {
                continue;
            }
            boolean background = catalogItem.itemDescriptor().layer() == EntityLayer.BACKGROUND;
            int index = background ? backgroundIndex++ : overlayIndex++;
            double[] position = initialItemPosition(catalogItem, index, session.window());
            session.window().placeAt(position[0], position[1]);
            session.window().setFlipX(false);
            try {
                session.load();
            } catch (Throwable t) {
                log("复位物品加载失败 " + catalogItem.id() + "：" + rootMessage(t));
                failedItems.add(catalogItem.id());
            }
        }
        for (String id : failedItems) {
            ItemSession failed = activeItems.remove(id);
            if (failed != null) {
                try {
                    failed.close();
                } catch (Throwable ignored) {
                    // 清理失败不向外抛出
                }
            }
            closeEntity(itemCatalog.remove(id));
        }

        router.flush();
        applyZOrder();
        notifyListeners();
        log("已复位运行实体：宠物 " + petSessions.size() + " 只、物品 " + activeItems.size() + " 个");
    }

    /**
     * 清除运行实体的存档数据
     * 只清空当前正在运行宠物与已放置物品的存档文件与内存数据，不触碰未运行实体，
     * 返回被清除的实体数量
     */
    public int clearRunningStorage() {
        if (!running) {
            return 0;
        }
        int cleared = 0;
        for (PetSession session : List.copyOf(petSessions)) {
            session.clearStorage();
            cleared++;
        }
        for (ItemSession session : List.copyOf(activeItems.values())) {
            session.clearStorage();
            cleared++;
        }
        log("已清除 " + cleared + " 个运行实体的存档数据");
        return cleared;
    }

    /**
     * 停止游戏
     * 关闭所有已放置物品与宠物会话，释放本次载入的全部物品数据并清空列表，
     * 实体卸载时会落盘存档
     */
    public void stop() {
        if (!running && petSessions.isEmpty() && itemCatalog.isEmpty() && activeItems.isEmpty()) {
            return;
        }
        running = false;
        for (ItemSession session : List.copyOf(activeItems.values())) {
            try {
                session.close();
            } catch (Throwable t) {
                log("关闭物品失败 " + session.id() + "：" + t);
            }
        }
        activeItems.clear();
        for (PetSession session : List.copyOf(petSessions)) {
            try {
                session.close();
            } catch (Throwable t) {
                log("关闭宠物失败 " + session.id() + "：" + t);
            } finally {
                closeEntity(session.loaded);
            }
        }
        petSessions.clear();
        for (LoadedEntity entity : itemCatalog.values()) {
            closeEntity(entity);
        }
        itemCatalog.clear();
        router.reset();
        this.settings = null;
        this.owner = null;
        notifyListeners();
    }

    /**
     * 取宠物数量
     * 当前成功启动的宠物数量
     */
    public int count() {
        return petSessions.size();
    }

    /**
     * 取已放置物品数量
     * 当前显示在桌面上的物品数量
     */
    public int itemCount() {
        return activeItems.size();
    }

    /**
     * 判断游戏是否运行
     * 运行时是否处于启动状态
     */
    public boolean isRunning() {
        return running;
    }

    /**
     * 判断物品是否已载入
     * 本次游戏中该 id 的物品是否在可放置目录里
     */
    public boolean hasItem(String id) {
        return itemCatalog.containsKey(id);
    }

    /**
     * 判断物品是否已放置
     * 该 id 的物品当前是否显示在桌面上
     */
    public boolean isItemActive(String id) {
        return activeItems.containsKey(id);
    }

    /**
     * 取已放置物品 id
     * 当前显示在桌面上的物品 id 列表
     */
    public List<String> activeItemIds() {
        return List.copyOf(activeItems.keySet());
    }

    /**
     * 注册新物品
     * 游戏运行期间导入新物品 jar 后调用，把已加载的实体加入物品目录等待放置。
     * 成功时运行时接管该实体的生命周期，之后由调用方通过 setItemActive 放置；
     * 失败时关闭该实体并返回错误说明
     */
    public String registerItem(LoadedEntity entity) {
        if (entity == null) {
            return "物品为空";
        }
        if (!running) {
            closeEntity(entity);
            return "游戏尚未开始";
        }
        if (!entity.isItem()) {
            closeEntity(entity);
            return entity.name() + "：不是物品实体";
        }
        String id = entity.id();
        if (itemCatalog.containsKey(id) || petSessions.stream().anyMatch(session -> session.id().equals(id))) {
            closeEntity(entity);
            return "实体 id 重复：" + id;
        }
        itemCatalog.put(id, entity);
        notifyListeners();
        return null;
    }

    /**
     * 注销物品
     * 游戏运行期间删除物品 jar 后调用：先撤下已放置的会话，再从物品目录移除并关闭加载数据
     */
    public void unregisterItem(String id) {
        boolean changed = deactivateItem(id, false);
        LoadedEntity entity = itemCatalog.remove(id);
        if (entity != null) {
            closeEntity(entity);
            changed = true;
        }
        if (changed) {
            router.flush();
            applyZOrder();
            notifyListeners();
        }
    }

    /**
     * 设置物品放置状态
     * 游戏运行期间动态放置或撤下指定物品。放置成功返回 null，失败返回可展示的错误说明
     */
    public String setItemActive(String id, boolean active) {
        if (!running) {
            return "游戏尚未开始";
        }
        if (active) {
            if (activeItems.containsKey(id)) {
                return null;
            }
            if (!itemCatalog.containsKey(id)) {
                return "物品尚未载入：" + id;
            }
            List<String> errors = new ArrayList<>();
            boolean ok = activateItem(id, errors);
            router.flush();
            applyZOrder();
            notifyListeners();
            if (ok) {
                return null;
            }
            return errors.isEmpty() ? "物品放置失败：" + id : String.join("；", errors);
        }
        if (deactivateItem(id, true)) {
            notifyListeners();
        }
        return null;
    }

    /**
     * 清除全部物品
     * 撤下所有已放置的物品但保留目录数据，返回被撤下的物品 id 列表
     */
    public List<String> disableAllItems() {
        List<String> removed = new ArrayList<>(activeItems.keySet());
        boolean changed = false;
        for (String id : removed) {
            changed |= deactivateItem(id, false);
        }
        if (changed) {
            router.flush();
            applyZOrder();
            notifyListeners();
        }
        return removed;
    }

    /**
     * 添加状态监听器
     * 实体启停或物品增删时回调，用于物品窗口同步显示
     */
    public void addChangeListener(Runnable listener) {
        if (listener != null && !changeListeners.contains(listener)) {
            changeListeners.add(listener);
        }
    }

    /**
     * 移除状态监听器
     * 移除此前注册的回调
     */
    public void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    /**
     * 通知状态变化
     * 回调异常只记录日志，不影响其他监听器
     */
    private void notifyListeners() {
        for (Runnable listener : List.copyOf(changeListeners)) {
            try {
                listener.run();
            } catch (Throwable t) {
                log("实体状态监听失败：" + t);
            }
        }
    }

    /**
     * 整理层叠顺序
     * 按 背景物品 → 宠物 → 覆盖物品 的顺序依次置前，后置前的窗口显示在上层。
     * Windows 上使用不激活窗口的 SetWindowPos，不会抢焦点，因此即使某个实体被聚焦或点击，
     * 重新整理顺序也不会改变覆盖关系或引起闪烁。
     */
    private void applyZOrder() {
        if (!running || applyingZOrder) {
            return;
        }
        applyingZOrder = true;
        try {
            List<EntityWindow> order = new ArrayList<>();
            for (ItemSession session : activeItems.values()) {
                if (session.layer() == EntityLayer.BACKGROUND) {
                    order.add(session.window());
                }
            }
            for (PetSession session : petSessions) {
                order.add(session.window());
            }
            for (ItemSession session : activeItems.values()) {
                if (session.layer() == EntityLayer.OVERLAY) {
                    order.add(session.window());
                }
            }
            for (EntityWindow window : order) {
                try {
                    window.raise();
                } catch (Throwable t) {
                    log("整理实体层叠失败：" + t);
                }
            }
        } finally {
            applyingZOrder = false;
        }
    }

    /**
     * 校验层叠顺序
     * 期望顺序为从上到下：覆盖物品（后放置的在上）→ 宠物（后启动的在上）→ 背景物品（后放置的在上）。
     * 只有当前顺序与该顺序不一致时才重新整理
     */
    private void verifyZOrder() {
        if (!Win32Window.available()) {
            return;
        }
        List<Long> expectedTopToBottom = new ArrayList<>();
        List<ItemSession> overlays = new ArrayList<>();
        List<ItemSession> backgrounds = new ArrayList<>();
        for (ItemSession session : activeItems.values()) {
            if (session.layer() == EntityLayer.OVERLAY) {
                overlays.add(session);
            } else {
                backgrounds.add(session);
            }
        }
        for (int i = overlays.size() - 1; i >= 0; i--) {
            expectedTopToBottom.add(overlays.get(i).window().nativeHandle());
        }
        for (int i = petSessions.size() - 1; i >= 0; i--) {
            expectedTopToBottom.add(petSessions.get(i).window().nativeHandle());
        }
        for (int i = backgrounds.size() - 1; i >= 0; i--) {
            expectedTopToBottom.add(backgrounds.get(i).window().nativeHandle());
        }
        if (expectedTopToBottom.isEmpty()) {
            return;
        }
        long[] handles = new long[expectedTopToBottom.size()];
        for (int i = 0; i < handles.length; i++) {
            handles[i] = expectedTopToBottom.get(i);
        }
        if (!Win32Window.isOrdered(handles)) {
            applyZOrder();
        }
    }

    /**
     * 计算宠物初始位置
     * 按网格求第 index 只宠物的初始屏幕坐标：从主屏左上角 120px 处起排列，横向排满后换行
     */
    private double[] initialPosition(int index, EntityWindow window) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = window.width();
        double height = window.height();
        // 相邻宠物之间留 24px 空隙
        double step = width + 24;
        double columnCount = Math.max(1, Math.floor((bounds.getWidth() - 240) / step));
        double x = bounds.getMinX() + 120 + (index % columnCount) * step;
        double y = bounds.getMinY() + 120 + Math.floor(index / columnCount) * (height + 24);
        return new double[]{x, y};
    }

    /**
     * 计算物品初始位置
     * 背景物品摆放在主屏右下角附近，覆盖物品摆放在主屏左侧偏上，同层多个物品依次错开
     */
    private double[] initialItemPosition(LoadedEntity loaded, int index, EntityWindow window) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        ItemDescriptor descriptor = loaded.itemDescriptor();
        double x;
        double y;
        if (descriptor.layer() == EntityLayer.BACKGROUND) {
            x = bounds.getMaxX() - window.width() - 160 - index * 56;
            y = bounds.getMaxY() - window.height() - 70 - index * 28;
        } else {
            x = bounds.getMinX() + 300 + index * 64;
            y = bounds.getMinY() + 260 + index * 40;
        }
        return new double[]{x, y};
    }

    /**
     * 构造实体信号载荷
     * 用实体窗口当前的位置与尺寸生成 EntitySignal
     */
    private static EntitySignal entitySignal(LoadedEntity loaded, String action, EntityWindow window) {
        return new EntitySignal(
            loaded.id(),
            loaded.descriptor().kind().id(),
            action,
            window.x(),
            window.y(),
            window.width(),
            window.height()
        );
    }

    /**
     * 释放加载数据
     * 关闭实体的类加载器与 jar 句柄，失败时忽略
     */
    private static void closeEntity(LoadedEntity entity) {
        if (entity == null) {
            return;
        }
        try {
            entity.close();
        } catch (Throwable ignored) {
            // 释放失败不向外抛出
        }
    }

    /**
     * 输出日志
     * 把日志交给外部回调，回调缺失时静默丢弃
     */
    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }

    /**
     * 取根异常消息
     * 沿异常原因链取最内层的可读消息，消息为空时退回异常自身的文本
     */
    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.toString() : message;
    }
}
