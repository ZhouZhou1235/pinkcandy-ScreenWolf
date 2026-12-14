package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.entity.Entity;
import com.pinkcandy.screenwolf.api.entity.EntityContext;
import com.pinkcandy.screenwolf.api.entity.EntityDescriptor;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.item.ItemDescriptor;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.signal.SignalListener;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.EntityView;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * 实体会话基类
 *
 * <p>一个桌面实体的运行时：把 API 上下文（配置、存档、输入、视图、信号总线）、精灵窗口、气泡和
 * 事件派发粘合在一起，并保证实体代码始终在它自己的类加载器下执行。宠物会话与物品会话
 * 继承本类并收窄描述符与视图类型。</p>
 *
 * <p>实体抛出的异常只记录不外抛，避免拖垮主程序；{@link #close()} 之后 tick 与 dispatch
 * 直接返回，不再打扰已卸载的实体。会话不负责关闭 {@link LoadedEntity}，它由运行时或目录统一持有，
 * 这样物品从桌面移除后仍可凭同一份加载数据再次放置。</p>
 */
abstract class EntitySession implements EntityContext, SignalBus, AutoCloseable {
    // 已加载的实体，持有描述、类加载器与帧数据
    protected final LoadedEntity loaded;
    // 实体代码实例，由加载器反射创建
    protected final Entity entity;
    // 实体窗口，同时作为视图暴露给实体
    protected final EntityWindow window;
    // 实体 jar 内清单文件的只读视图
    private final PropertiesPetConfig config;
    // 这个实体的存档，落在 save 目录下
    private final PropertiesPetStorage storage;
    // 全局输入的只读快照，指针是否在窗口内由窗口判断
    private final InputSnapshot input;
    // 实体上方的气泡窗口
    private final PetBubble bubble;
    // 外部日志回调，允许为 null
    private final Consumer<String> logger;
    // 宿主信号路由器，所有实体共用
    private final SignalRouter router;
    // 是否已关闭，关闭后不再向实体派发回调
    private boolean closed;
    // 实体是否已成功执行 load，决定关闭时是否需要调用 unload
    private boolean started;
    // 上次存档落盘的时间戳（纳秒），用于限频写入
    private long lastFlushNanos;

    /**
     * 创建实体会话
     * 组装配置、存档、输入快照与气泡，并在实体的类加载器下创建实体实例。
     * 不切换上下文类加载器的话，实体代码加载自身资源会失败。
     */
    EntitySession(
        LoadedEntity loaded,
        EntityWindow window,
        GlobalInput globalInput,
        Path saveDirectory,
        Consumer<String> logger,
        SignalRouter router
    ) throws ReflectiveOperationException {
        this.loaded = loaded;
        this.window = window;
        this.config = new PropertiesPetConfig(loaded.properties());
        this.storage = new PropertiesPetStorage(saveDirectory, loaded.id());
        this.input = globalInput.snapshot(window::isPointerInside);
        this.bubble = new PetBubble(window.window());
        this.logger = logger;
        this.router = Objects.requireNonNull(router, "router");

        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loaded.classLoader());
        try {
            this.entity = loaded.newInstance();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    /**
     * 加载实体
     * 先在信号路由器登记会话，再在实体类加载器下调用 load，让实体完成初始化并订阅信号。
     * 这里不吞异常，失败的那只由运行时负责回收。
     */
    void load() {
        try {
            router.register(this);
            withContext(() -> entity.load(this));
            started = true;
        } catch (RuntimeException | Error error) {
            router.unregister(this);
            throw error;
        }
    }

    /**
     * 推进一帧
     * 更新一帧：先执行实体的 tick，再推进窗口帧动画，最后按 5 秒间隔限频落盘存档。
     * 已关闭时直接返回，避免回调到已卸载的实体。
     */
    void tick(long deltaNanos, double speed) {
        if (closed || !started) {
            return;
        }
        withContext(() -> entity.tick(deltaNanos));
        window.advance(deltaNanos, speed);
        long now = System.nanoTime();
        if (now - lastFlushNanos > 5_000_000_000L) {
            lastFlushNanos = now;
            storage.flush();
        }
    }

    /**
     * 派发输入事件
     * 把窗口输入事件交给实体处理，随后投递本轮产生的信号。
     * 实体抛出的异常只记录日志，避免一次事件异常影响整个应用。
     */
    void dispatch(PetEvent event) {
        if (closed || !started) {
            return;
        }
        try {
            withContext(() -> entity.event(event));
        } catch (Throwable t) {
            logError("事件处理失败 " + event.getClass().getSimpleName(), t);
        }
        router.flush();
    }

    /**
     * 投递信号
     * 路由器把匹配订阅的信号交给会话，由会话转交实体并同样切换类加载器
     */
    void deliverSignal(Signal signal) {
        if (closed || !started) {
            return;
        }
        try {
            withContext(() -> entity.signal(signal));
        } catch (Throwable t) {
            logError("信号处理失败 " + signal.name(), t);
        }
    }

    /**
     * 取实体窗口
     * 返回实体窗口，供运行时调整缩放、置顶与层叠
     */
    EntityWindow window() {
        return window;
    }

    /**
     * 取渲染层
     * 物品按描述返回背景层或覆盖层，宠物固定为宠物层
     */
    EntityLayer layer() {
        if (loaded.descriptor() instanceof ItemDescriptor item) {
            return item.layer();
        }
        return EntityLayer.PET;
    }

    /**
     * 取实体标识
     * 实体 id，同时用作存档文件名与日志前缀
     */
    @Override
    public String id() {
        return loaded.id();
    }

    /**
     * 取实体描述
     * 通用描述，子类会收窄返回具体类型
     */
    @Override
    public EntityDescriptor descriptor() {
        return loaded.descriptor();
    }

    /**
     * 取实体视图
     * 把实体窗口作为通用视图暴露给实体
     */
    @Override
    public EntityView view() {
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
     * 取实体存档
     * 返回这个实体的存档实例
     */
    @Override
    public PetStorage storage() {
        return storage;
    }

    /**
     * 取实体配置
     * 返回实体 jar 内的只读配置
     */
    @Override
    public PetConfig config() {
        return config;
    }

    /**
     * 输出实体日志
     * 给日志加上实体 id 前缀后交给回调，回调缺失时丢弃
     */
    @Override
    public void log(String message) {
        if (logger != null) {
            logger.accept("[" + id() + "] " + message);
        }
    }

    /**
     * 显示气泡
     * 在实体窗口上方弹出气泡，位置取窗口当前坐标与宽度
     */
    @Override
    public void showBubble(String text, long millis) {
        bubble.show(text, window.x(), window.y(), window.width(), millis);
    }

    /**
     * 获取信号总线
     * 会话本身实现 SignalBus，来源 id 自动写成当前实体 id
     */
    @Override
    public SignalBus signals() {
        return this;
    }

    /**
     * 发送信号
     * 关闭后忽略；否则把来源改写为当前实体 id 后投入路由器队列
     */
    @Override
    public void send(Signal signal) {
        Objects.requireNonNull(signal, "signal");
        if (closed) {
            return;
        }
        router.send(new Signal(signal.name(), id(), signal.targetId(), signal.payload()));
    }

    /**
     * 订阅信号
     * 订阅只对当前实体生效，实体卸载时会自动清理
     */
    @Override
    public void subscribe(String name, SignalListener listener) {
        router.subscribe(id(), name, listener);
    }

    /**
     * 取消订阅
     * 移除指定信号名下的监听器
     */
    @Override
    public void unsubscribe(String name, SignalListener listener) {
        router.unsubscribe(id(), name, listener);
    }

    /**
     * 清空订阅
     * 移除当前实体的全部订阅
     */
    @Override
    public void clear() {
        router.removeSubscriptions(id());
    }

    /**
     * 关闭实体会话
     * 卸载实体并释放资源：已加载时调用 unload、落盘存档，再依次关闭气泡、窗口并注销会话。
     * 不关闭 LoadedEntity，它由运行时或目录决定何时释放。重复调用直接返回，保证只卸载一次。
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (started) {
            try {
                withContext(() -> entity.unload());
            } catch (Throwable t) {
                logError("卸载失败", t);
            }
            started = false;
        }
        storage.flush();
        bubble.close();
        window.close();
        router.unregister(this);
    }

    /**
     * 切换类加载器
     * 临时把线程上下文类加载器切到实体的加载器，执行完必定恢复原值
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
     * 把实体回调的异常写进日志并打印堆栈，作为最后的兜底
     */
    private void logError(String message, Throwable error) {
        String text = "[" + id() + "] " + message + "：" + error;
        if (logger != null) {
            logger.accept(text);
        }
        error.printStackTrace(System.err);
    }
}
