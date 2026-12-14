package com.pinkcandy.screenwolf.api.entity;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.EntityView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * 桌面实体基类
 *
 * 宠物与物品的共同基类，统一处理加载、心跳、事件、信号与卸载的完整生命周期，
 * 并把窗口、配置、存储、输入、气泡与信号总线等公共能力封装成受保护的工具方法。
 * <p>子类只需实现少量抽象钩子：
 * <ul>
 *   <li>onConfigure：读取配置参数，在 onInit 之前调用</li>
 *   <li>onInit、onReady：初始化与就绪回调</li>
 *   <li>onTickEntity：每帧回调</li>
 *   <li>onEventEntity：事件回调</li>
 *   <li>onSignalEntity：信号回调，默认转交 onSignal</li>
 *   <li>updateAnimation、desiredAnimation：动画状态机</li>
 *   <li>onUnloadEntity：卸载前回调</li>
 * </ul>
 * 本类同时提供：定时任务 after、every、cancel 与冷却表 cooldown、isReady；一次性动画 playOnce、
 * 动画序列 playSequence；气泡 say、气泡显示；日志 log；随机数 randomInt、chance、pick；
 * 屏幕工作区缓存 screen。全部由心跳驱动，不需要额外线程。
 * <p>生命周期入口 load、tick、event、signal、unload 均为 final，扩展时请覆盖对应钩子。</p>
 */
public abstract class DesktopEntity implements Entity {

    /**
     * 定时任务句柄
     *
     * 可在定时任务触发前取消它
     */
    public static final class TimerHandle {
        // 是否已被取消
        private boolean cancelled;

        /**
         * 创建实例
         * 句柄只由内部定时任务持有，外部无法直接实例化
         */
        private TimerHandle() {
        }

        /**
         * 取消任务
         * 取消该句柄对应的定时任务，之后不会再触发
         */
        public void cancel() {
            cancelled = true;
        }

        /**
         * 判断是否取消
         * 该句柄对应的任务是否已被取消
         */
        public boolean isCancelled() {
            return cancelled;
        }
    }

    /**
     * 定时任务
     *
     * 内部的任务描述，重复间隔为零表示只执行一次
     */
    private static final class TimerTask {
        // 对应的取消句柄
        private final TimerHandle handle = new TimerHandle();
        // 到期时执行的动作
        private final Runnable action;
        // 重复间隔，零表示一次性任务
        private final long intervalNanos;
        // 下一次触发的纳秒时间戳
        private long nextNanos;
        // 一次性任务是否已经执行过
        private boolean fired;

        /**
         * 创建实例
         * 接收动作、首次触发时间与重复间隔，并生成对应的取消句柄
         */
        private TimerTask(Runnable action, long nextNanos, long intervalNanos) {
            this.action = action;
            this.nextNanos = nextNanos;
            this.intervalNanos = intervalNanos;
        }
    }

    // 实体上下文，加载时写入，卸载后清空
    private EntityContext context;
    // 随机数源，供随机取数与概率判断使用
    private final Random random = new Random();
    // 当前存活的定时任务
    private final List<TimerTask> timers = new ArrayList<>();
    // 冷却表，键为自定义名称，值为可再次使用的纳秒时间戳
    private final Map<String, Long> cooldowns = new HashMap<>();
    // 最近一次交互的纳秒时间戳，任何事件都会刷新
    protected long lastInteractionNanos;
    // 最近一次取得的屏幕工作区，避免频繁查询
    protected ScreenArea cachedScreen = ScreenArea.EMPTY;

    // 正在播放的一次性动画名，为空表示没有一次性动画
    private String oneShotAnimation;
    // 一次性动画的结束时刻，纳秒时间戳
    private long oneShotUntilNanos;
    // 一次性动画结束后的回调，可为空
    private Runnable oneShotFinished;

    /**
     * 获取上下文
     * 返回实体上下文，未加载或已卸载时抛出异常
     */
    public EntityContext context() {
        return requireContext();
    }

    /**
     * 获取通用描述
     * 返回当前实体的描述，子类会收窄返回具体类型
     */
    public EntityDescriptor descriptor() {
        return requireContext().descriptor();
    }

    /**
     * 获取视图
     * 返回实体视图，子类会收窄返回具体类型
     */
    public EntityView view() {
        return requireContext().view();
    }

    /**
     * 加载实体
     * 建立上下文并依次调用 onConfigure、onInit、onReady，最后按状态机刷新动画；
     * 重复加载会抛出异常
     */
    @Override
    public final void load(EntityContext context) {
        if (this.context != null) {
            throw new IllegalStateException("实体已经加载过了: " + context.id());
        }
        this.context = Objects.requireNonNull(context, "context");
        long now = context.input().nowNanos();
        this.lastInteractionNanos = now;
        ScreenArea initialScreen = context.view().workArea();
        this.cachedScreen = initialScreen == null ? ScreenArea.EMPTY : initialScreen;
        onConfigure();
        onInit();
        onReady();
        updateAnimation(now);
    }

    /**
     * 每帧推进
     * 先触发到期的定时任务，再交给 onTickEntity 处理实体自身的逻辑
     */
    @Override
    public final void tick(long deltaNanos) {
        long now = input().nowNanos();
        updateTimers(now);
        onTickEntity(deltaNanos, now);
    }

    /**
     * 输入事件
     * 刷新交互时间后交给 onEventEntity 分发
     */
    @Override
    public final void event(PetEvent event) {
        lastInteractionNanos = input().nowNanos();
        onEventEntity(event);
    }

    /**
     * 实体信号
     * 订阅的信号投递到当前实体时调用
     */
    @Override
    public final void signal(Signal signal) {
        onSignalEntity(signal);
    }

    /**
     * 卸载实体
     * 先调用 onUnloadEntity，再清理定时任务、冷却表、信号订阅与上下文引用
     */
    @Override
    public final void unload() {
        try {
            onUnloadEntity();
        } finally {
            timers.clear();
            cooldowns.clear();
            if (context != null) {
                context.signals().clear();
            }
            context = null;
        }
    }

    /**
     * 读取配置
     * 在上下文就绪后、onInit 之前调用，子类在此读取配置参数并建立内部状态
     */
    protected void onConfigure() {
    }

    /**
     * 初始化
     * 在上下文与配置参数就绪后、首次 onReady 之前调用
     */
    protected void onInit() {
    }

    /**
     * 响应就绪
     * 在 onInit 之后、首次动画刷新之前调用，适合播放开场动画
     */
    protected void onReady() {
    }

    /**
     * 每帧处理
     * 定时任务触发后调用，now 为本帧的纳秒时间戳
     */
    protected abstract void onTickEntity(long deltaNanos, long now);

    /**
     * 处理事件
     * 输入事件到达时调用，子类在此按事件类型分发
     */
    protected abstract void onEventEntity(PetEvent event);

    /**
     * 处理信号
     * 默认转交 onSignal 钩子
     */
    protected void onSignalEntity(Signal signal) {
        onSignal(signal);
    }

    /**
     * 响应信号
     * 子类覆盖以处理订阅到的信号
     */
    protected void onSignal(Signal signal) {
    }

    /**
     * 卸载前处理
     * 在定时任务与上下文清理之前执行，适合保存状态或取消订阅
     */
    protected abstract void onUnloadEntity();

    /**
     * 推导目标动画
     * 默认返回待机动画，子类按自身状态覆盖
     */
    protected String desiredAnimation(long nowNanos) {
        return animationIdle();
    }

    /**
     * 刷新动画
     * 结束到期的一次性动画并执行其回调，再按状态机选择动画
     */
    protected final void updateAnimation(long now) {
        if (context == null) {
            return;
        }
        if (oneShotAnimation != null && now >= oneShotUntilNanos) {
            Runnable finished = oneShotFinished;
            oneShotAnimation = null;
            oneShotFinished = null;
            if (finished != null) {
                try {
                    finished.run();
                } catch (Throwable error) {
                    log("一次性动画回调失败：" + error);
                }
            }
        }
        play(desiredAnimation(now));
    }

    /**
     * 读取空闲动画名
     * 取自 animation.idle 配置，缺省为默认动画
     */
    protected String animationIdle() {
        return config().get("animation.idle", descriptor().defaultAnimation());
    }

    /**
     * 播放动画
     * 名称为空或资源不存在时自动回退，与当前动画相同则跳过
     */
    protected void play(String animation) {
        String resolved = resolveAnimationName(animation);
        if (resolved == null) {
            return;
        }
        EntityView entityView = entityView();
        if (!resolved.equals(entityView.currentAnimation())) {
            entityView.play(resolved);
        }
    }

    /**
     * 播放一次性动画
     * 按时长播放一次，结束后回到状态机推导的动画，不执行回调
     */
    protected void playOnce(String animation, long millis) {
        playOnce(animation, millis, null);
    }

    /**
     * 播放一次性动画并回调
     * 按时长播放一次，结束后执行回调，可用于串联动画序列
     */
    protected void playOnce(String animation, long millis, Runnable onFinished) {
        String resolved = resolveAnimationName(animation);
        if (resolved == null) {
            return;
        }
        oneShotAnimation = resolved;
        oneShotUntilNanos = input().nowNanos() + Math.max(1, millis) * 1_000_000L;
        oneShotFinished = onFinished;
        play(resolved);
    }

    /**
     * 依次播放动画
     * 每段默认持续一秒
     */
    protected final void playSequence(String... animations) {
        playSequence(1000L, animations);
    }

    /**
     * 依次播放动画并计时
     * 每段持续指定毫秒数，前一段结束才播放下一段
     */
    protected final void playSequence(long millisPerAnimation, String... animations) {
        if (animations == null || animations.length == 0) {
            return;
        }
        playSequenceStep(0, Math.max(1, millisPerAnimation), animations);
    }

    /**
     * 推进动画序列
     * 播放第 index 段，并在该段结束后递归处理下一段
     */
    private void playSequenceStep(int index, long millis, String[] animations) {
        if (index >= animations.length) {
            return;
        }
        playOnce(animations[index], millis, () -> playSequenceStep(index + 1, millis, animations));
    }

    /**
     * 停止一次性动画
     * 清除一次性动画及其回调，并按当前状态恢复
     */
    protected void stopAnimation() {
        oneShotAnimation = null;
        oneShotFinished = null;
        updateAnimation(input().nowNanos());
    }

    /**
     * 判断一次性动画进行中
     * 当前是否有未到期的一次性动画
     */
    protected final boolean oneShotActive(long nowNanos) {
        return oneShotAnimation != null && nowNanos < oneShotUntilNanos;
    }

    /**
     * 获取一次性动画名
     * 仅供 desiredAnimation 在 oneShotActive 为真时读取
     */
    protected final String oneShotName() {
        return oneShotAnimation;
    }

    /**
     * 判断是否已加载
     * 上下文存在且尚未卸载
     */
    protected final boolean isLoaded() {
        return context != null;
    }

    /**
     * 判断动画播放中
     * 视图当前是否正在播放指定动画
     */
    protected boolean isPlaying(String animation) {
        return animation != null && animation.equals(entityView().currentAnimation());
    }

    /**
     * 显示气泡
     * 在实体上方显示三秒气泡文字
     */
    protected void showBubble(String text) {
        context().showBubble(text, 3000);
    }

    /**
     * 显示气泡指定时长
     * 在实体上方显示指定时长的气泡文字
     */
    protected void showBubble(String text, long millis) {
        context().showBubble(text, millis);
    }

    /**
     * 输出日志
     * 向宿主日志写入一条消息
     */
    protected void log(String message) {
        context().log(message);
    }

    /**
     * 说话
     * 让实体说一句话，气泡显示三秒
     */
    protected void say(String text) {
        showBubble(text, 3000);
    }

    /**
     * 说话指定时长
     * 让实体说一句话，并指定气泡显示的毫秒数
     */
    protected void say(String text, long millis) {
        showBubble(text, millis);
    }

    /**
     * 随机说一句
     * 从候选台词中随机挑一句显示，候选为空时什么也不做
     */
    protected void sayRandom(String... lines) {
        String line = pick(lines);
        if (line != null) {
            say(line);
        }
    }

    /**
     * 获取屏幕区域
     * 返回当前屏幕工作区，结果会被缓存，变化时由子类的环境检查刷新
     */
    protected final ScreenArea screen() {
        if (cachedScreen.isEmpty()) {
            ScreenArea area = entityView().workArea();
            cachedScreen = area == null ? ScreenArea.EMPTY : area;
        }
        return cachedScreen;
    }

    /**
     * 延迟执行
     * 指定毫秒后执行一次任务，返回的句柄可用于提前取消
     */
    protected final TimerHandle after(long millis, Runnable task) {
        long now = input().nowNanos();
        TimerTask timer = new TimerTask(task, now + Math.max(1, millis) * 1_000_000L, 0L);
        timers.add(timer);
        return timer.handle;
    }

    /**
     * 重复执行
     * 每隔指定毫秒执行一次任务，返回的句柄可用于取消
     */
    protected final TimerHandle every(long millis, Runnable task) {
        long now = input().nowNanos();
        long interval = Math.max(1, millis) * 1_000_000L;
        TimerTask timer = new TimerTask(task, now + interval, interval);
        timers.add(timer);
        return timer.handle;
    }

    /**
     * 取消定时任务
     * 用于 after 或 every 返回的句柄，空句柄会被忽略
     */
    protected final void cancel(TimerHandle handle) {
        if (handle != null) {
            handle.cancel();
        }
    }

    /**
     * 判断冷却并计时
     * 按名称判断，仍在冷却时返回真，冷却结束时重新计时并返回假
     */
    protected final boolean cooldown(String key, long millis) {
        long now = input().nowNanos();
        Long next = cooldowns.get(key);
        if (next != null && now < next) {
            return true;
        }
        cooldowns.put(key, now + Math.max(1, millis) * 1_000_000L);
        return false;
    }

    /**
     * 判断冷却是否结束
     * 指定名称的冷却是否已经结束，不会改变状态
     */
    protected final boolean isReady(String key) {
        Long next = cooldowns.get(key);
        return next == null || input().nowNanos() >= next;
    }

    /**
     * 生成随机整数
     * 返回 min 到 max 之间的整数，两端都包含，区间非法时直接返回 min
     */
    protected final int randomInt(int min, int max) {
        if (max <= min) {
            return min;
        }
        return min + random.nextInt(max - min + 1);
    }

    /**
     * 按概率返回真假
     * 概率不大于零恒为假，不小于一恒为真
     */
    protected final boolean chance(double probability) {
        if (probability <= 0) {
            return false;
        }
        if (probability >= 1) {
            return true;
        }
        return random.nextDouble() < probability;
    }

    /**
     * 随机挑选一个值
     * 空值会被忽略，全部为空时返回空
     */
    @SafeVarargs
    protected final <T> T pick(T... values) {
        if (values == null || values.length == 0) {
            return null;
        }
        List<T> candidates = new ArrayList<>(values.length);
        for (T value : values) {
            if (value != null) {
                candidates.add(value);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(random.nextInt(candidates.size()));
    }

    /**
     * 获取当前毫秒时间
     * 返回系统当前时间，单位毫秒
     */
    protected final long nowMillis() {
        return System.currentTimeMillis();
    }

    /**
     * 获取今天纪元天数
     * 返回今天的纪元天数，可用于按天记录或判断跨天
     */
    protected final long todayEpochDay() {
        return LocalDate.now().toEpochDay();
    }

    /**
     * 推进定时器
     * 触发所有到期任务，重复任务顺延到下一周期，一次性任务执行后移除
     */
    private void updateTimers(long now) {
        List<TimerTask> due = new ArrayList<>();
        for (TimerTask timer : timers) {
            if (!timer.handle.cancelled && now >= timer.nextNanos) {
                due.add(timer);
            }
        }
        for (TimerTask timer : due) {
            if (timer.handle.cancelled) {
                continue;
            }
            if (timer.intervalNanos > 0) {
                timer.nextNanos = now + timer.intervalNanos;
            } else {
                timer.fired = true;
            }
            try {
                timer.action.run();
            } catch (Throwable error) {
                log("定时任务失败：" + error);
            }
        }
        timers.removeIf(timer -> timer.handle.cancelled || timer.fired);
    }

    /**
     * 解析动画名
     * 把名称规整为实际存在的动画，依次回退到默认动画与任意可用动画
     */
    private String resolveAnimationName(String animation) {
        EntityDescriptor descriptor = descriptor();
        String candidate = animation;
        if (candidate == null || candidate.isBlank()) {
            candidate = descriptor.defaultAnimation();
        }
        if (descriptor.hasAnimation(candidate)) {
            return candidate;
        }
        if (descriptor.hasAnimation(descriptor.defaultAnimation())) {
            return descriptor.defaultAnimation();
        }
        return descriptor.animations().keySet().stream().findFirst().orElse(null);
    }

    /**
     * 挑选可用动画
     * 返回第一个存在的动画名，都不存在时返回首选名
     */
    protected final String firstAvailable(String preferred, String... fallbacks) {
        if (preferred != null && descriptor().hasAnimation(preferred)) {
            return preferred;
        }
        for (String fallback : fallbacks) {
            if (descriptor().hasAnimation(fallback)) {
                return fallback;
            }
        }
        return preferred;
    }

    /**
     * 获取实体标识
     * 当前实体的 id
     */
    protected final String id() {
        return requireContext().id();
    }

    /**
     * 获取配置
     * 用于读取行为参数与自定义键值
     */
    protected final PetConfig config() {
        return requireContext().config();
    }

    /**
     * 获取存储
     * 用于保存自定义数据
     */
    protected final PetStorage storage() {
        return requireContext().storage();
    }

    /**
     * 获取输入快照
     * 提供指针位置、空闲时间与时间戳
     */
    protected final InputSnapshot input() {
        return requireContext().input();
    }

    /**
     * 获取信号总线
     * 用于订阅与发送实体信号
     */
    protected final SignalBus signals() {
        return requireContext().signals();
    }

    /**
     * 校验上下文
     * 返回实体上下文，未加载或已卸载时抛出异常
     */
    protected final EntityContext requireContext() {
        if (context == null) {
            throw new IllegalStateException("实体尚未加载或已经卸载");
        }
        return context;
    }

    /**
     * 获取通用视图
     * 返回未收窄的实体视图，供基类内部调用
     */
    protected final EntityView entityView() {
        return requireContext().view();
    }

    /**
     * 获取交互间隔毫秒
     * 距离最近一次输入事件已经过去的毫秒数
     */
    public final long lastInteractionMillis() {
        return Math.max(0L, (input().nowNanos() - lastInteractionNanos) / 1_000_000L);
    }

    /**
     * 判断是否可交互
     * 距最近一次交互是否已超过指定的冷却毫秒数
     */
    public final boolean canInteract(long cooldownMillis) {
        return lastInteractionMillis() >= Math.max(0, cooldownMillis);
    }
}
