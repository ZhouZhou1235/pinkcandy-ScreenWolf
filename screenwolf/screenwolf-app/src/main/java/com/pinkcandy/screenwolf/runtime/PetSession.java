package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetContext;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.loader.LoadedPet;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * 宠物会话
 *
 * <p>一只宠物的运行时：把 API 上下文（配置、存档、输入、视图）、精灵窗口、气泡和
 * 事件派发粘合在一起，并保证宠物代码始终在它自己的类加载器下执行。</p>
 *
 * <p>宠物抛出的异常只记录不外抛，避免拖垮主程序；{@link #close()} 之后 tick 与
 * dispatch 直接返回，不再打扰已卸载的宠物。</p>
 */
public final class PetSession implements PetContext, AutoCloseable {
    // 已加载的宠物，持有描述、类加载器与帧数据
    private final LoadedPet loaded;
    // 宠物代码实例，由加载器反射创建
    private final Pet pet;
    // 宠物窗口，同时作为 PetView 暴露给宠物
    private final PetWindow window;
    // 宠物 jar 内 pet.properties 的只读视图
    private final PropertiesPetConfig config;
    // 这只宠物的存档，落在 save 目录下
    private final PropertiesPetStorage storage;
    // 全局输入的只读快照，指针是否在窗口内由窗口判断
    private final InputSnapshot input;
    // 宠物头顶的气泡窗口
    private final PetBubble bubble;
    // 外部日志回调，允许为 null
    private final Consumer<String> logger;
    // 是否已关闭，关闭后不再向宠物派发回调
    private boolean closed;
    // 上次存档落盘的时间戳（纳秒），用于限频写入
    private long lastFlushNanos;

    /**
     * 创建宠物会话
     * 组装配置、存档、输入快照与气泡，并在宠物的类加载器下创建宠物实例。
     * 不切换上下文类加载器的话，宠物代码加载自身资源会失败。
     */
    PetSession(
        LoadedPet loaded,
        PetWindow window,
        GlobalInput globalInput,
        Path saveDirectory,
        Consumer<String> logger
    ) throws ReflectiveOperationException {
        this.loaded = loaded;
        this.window = window;
        this.config = new PropertiesPetConfig(loaded.properties());
        this.storage = new PropertiesPetStorage(saveDirectory, loaded.id());
        this.input = globalInput.snapshot(window::isPointerInside);
        this.bubble = new PetBubble(window.window());
        this.logger = logger;

        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loaded.classLoader());
        try {
            this.pet = loaded.newInstance();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    /**
     * 加载宠物
     * 在宠物类加载器下调用 onLoad，让宠物完成初始化。
     * 这里不吞异常，失败的那只由运行时负责回收。
     */
    void load() {
        withContext(() -> pet.onLoad(this));
    }

    /**
     * 推进一帧
     * 更新一帧：先执行宠物的 onTick，再推进窗口帧动画，最后按 5 秒间隔限频落盘存档。
     * 已关闭时直接返回，避免回调到已卸载的宠物。
     */
    void tick(long deltaNanos, double speed) {
        if (closed) {
            return;
        }
        withContext(() -> pet.onTick(deltaNanos));
        window.advance(deltaNanos, speed);
        long now = System.nanoTime();
        if (now - lastFlushNanos > 5_000_000_000L) {
            lastFlushNanos = now;
            storage.flush();
        }
    }

    /**
     * 派发输入事件
     * 把窗口输入事件交给宠物处理。
     * 宠物抛出的异常只记录日志，避免一次事件异常影响整个应用。
     */
    void dispatch(PetEvent event) {
        if (closed) {
            return;
        }
        try {
            withContext(() -> pet.onEvent(event));
        } catch (Throwable t) {
            logError("事件处理失败 " + event.getClass().getSimpleName(), t);
        }
    }

    /**
     * 取宠物窗口
     * 返回宠物窗口，供运行时调整缩放与置顶
     */
    PetWindow window() {
        return window;
    }

    /**
     * 取宠物标识
     * 宠物 id，同时用作存档文件名与日志前缀
     */
    @Override
    public String id() {
        return loaded.id();
    }

    /**
     * 取宠物描述
     * 宠物描述，来自加载时读取的 pet.properties
     */
    @Override
    public PetDescriptor descriptor() {
        return loaded.descriptor();
    }

    /**
     * 取宠物视图
     * 把宠物窗口作为视图暴露给宠物
     */
    @Override
    public PetView view() {
        return window;
    }

    /**
     * 取输入快照
     * 返回全局输入的只读快照
     */
    @Override
    public InputSnapshot input() {
        return input;
    }

    /**
     * 取宠物存档
     * 返回这只宠物的存档实例
     */
    @Override
    public PetStorage storage() {
        return storage;
    }

    /**
     * 取宠物配置
     * 返回宠物 jar 内的只读配置
     */
    @Override
    public PetConfig config() {
        return config;
    }

    /**
     * 输出宠物日志
     * 给日志加上宠物 id 前缀后交给回调，回调缺失时丢弃
     */
    @Override
    public void log(String message) {
        if (logger != null) {
            logger.accept("[" + id() + "] " + message);
        }
    }

    /**
     * 显示气泡
     * 在宠物头顶弹出气泡，位置取窗口当前坐标与宽度
     */
    @Override
    public void showBubble(String text, long millis) {
        bubble.show(text, window.x(), window.y(), window.width(), millis);
    }

    /**
     * 关闭宠物会话
     * 卸载宠物并释放资源：调用 onUnload、落盘存档，再依次关闭气泡、窗口与类加载器。
     * 重复调用直接返回，保证只卸载一次。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            withContext(pet::onUnload);
        } catch (Throwable t) {
            logError("卸载失败", t);
        }
        storage.flush();
        bubble.close();
        window.close();
        loaded.close();
    }

    /**
     * 切换类加载器
     * 临时把线程上下文类加载器切到宠物的加载器，执行完必定恢复原值
     */
    private void withContext(Runnable action) {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loaded.classLoader());
        try {
            action.run();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    /**
     * 记录错误日志
     * 把宠物回调的异常写进日志并打印堆栈，作为最后的兜底
     */
    private void logError(String message, Throwable error) {
        String text = "[" + id() + "] " + message + "：" + error;
        if (logger != null) {
            logger.accept(text);
        }
        error.printStackTrace(System.err);
    }
}
