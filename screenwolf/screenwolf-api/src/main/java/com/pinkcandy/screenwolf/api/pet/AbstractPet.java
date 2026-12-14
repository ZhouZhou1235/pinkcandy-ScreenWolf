package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.util.ShakeDetector;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

/**
 * 桌宠基类
 *
 * 统一处理加载、心跳、事件分发与卸载的完整生命周期
 * <p>子类只需覆盖感兴趣的回调，即可获得以下内置能力：
 * <ul>
 * <li>动画状态机：空闲、悬停、拖拽、眩晕、触摸、行走与休息状态的自动切换</li>
 * <li>指针互动：按住主键拖拽窗口、长按与双击识别、快速摇晃触发眩晕</li>
 * <li>自动运动：定时行走、跟随指针与躲避指针，移动范围始终限制在屏幕工作区内</li>
 * <li>计时工具：after、every、cancel 与 cooldown 等轻量定时能力，全部由心跳驱动，无需额外线程</li>
 * <li>环境感知：时间段切换、屏幕区域变化以及用户空闲与回归的通知</li>
 * </ul>
 * <p>生命周期方法 onLoad、onTick、onEvent、onUnload 均为 final，扩展时请覆盖对应的 onXxx 钩子
 */
public abstract class AbstractPet implements Pet {
    /**
     * 一天中的时段
     *
     * 按本地系统时间的小时数划分
     */
    public enum TimePeriod {
        // 上午，六点到十二点
        MORNING,
        // 下午，十二点到十八点
        DAY,
        // 傍晚，十八点到二十二点
        EVENING,
        // 夜晚，二十二点以后
        NIGHT,
        // 深夜，零点到六点
        LATE_NIGHT
    }

    /**
     * 屏幕边缘
     *
     * 工作区的四条边缘，供贴边逻辑使用
     */
    public enum ScreenEdge {
        // 左边缘
        LEFT,
        // 右边缘
        RIGHT,
        // 上边缘
        TOP,
        // 下边缘
        BOTTOM
    }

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

    // 宠物上下文，加载时写入，卸载后清空
    private PetContext context;
    // 拖拽时的抖动检测器，命中后触发眩晕
    private ShakeDetector dragShake;
    // 悬停时的抖动检测器，灵敏度高于拖拽检测器
    private ShakeDetector hoverShake;

    // 指针是否位于宠物窗口内
    private boolean pointerInside;
    // 主键是否处于按下状态
    private boolean pressed;
    // 是否正在拖拽窗口
    private boolean dragging;
    // 按下点相对窗口左上角的水平偏移，拖拽时用来保持抓取位置
    private double grabOffsetX;
    // 按下点相对窗口左上角的垂直偏移
    private double grabOffsetY;

    // 眩晕状态的结束时刻，纳秒时间戳
    private long dizzyUntilNanos;
    // 触摸反应的结束时刻，纳秒时间戳
    private long touchUntilNanos;
    // 一次性动画的结束时刻，纳秒时间戳
    private long oneShotUntilNanos;
    // 正在播放的一次性动画名，为空表示没有一次性动画
    private String oneShotAnimation;

    // 上一次自动转向的纳秒时间戳，用于限制转向频率
    private long lastFacingNanos;
    // 上一帧的全局按键累计数，-1 表示尚未采样
    private long lastKeyCount = -1;
    // 上一帧的全局鼠标按键累计数，-1 表示尚未采样
    private long lastMouseCount = -1;

    // 是否启用自动朝向指针，来自 behavior.facePointer 配置
    private boolean facePointerEnabled;
    // 用户无操作多久后进入休息动画，单位纳秒
    private long restAfterNanos;
    // 眩晕持续时间，单位纳秒
    private long dizzyNanos;
    // 触摸动画持续时间，单位纳秒
    private long touchNanos;
    // 自动转向的最小间隔，单位纳秒
    private long facingIntervalNanos;

    // 随机数源，供随机取数与概率判断使用
    private final Random random = new Random();
    // 当前存活的定时任务
    private final List<TimerTask> timers = new ArrayList<>();
    // 冷却表，键为自定义名称，值为可再次使用的纳秒时间戳
    private final Map<String, Long> cooldowns = new HashMap<>();
    // 一次性动画结束后的回调，可为空
    private Runnable oneShotFinished;

    // 长按判定阈值，单位毫秒
    private long longPressMillis;
    // 本次按下的起始时刻，零表示当前没有按下
    private long pressStartNanos;
    // 按下点的屏幕横坐标，用于判断是否发生移动
    private double pressStartX;
    // 按下点的屏幕纵坐标
    private double pressStartY;
    // 本次按下后指针是否移动超过阈值，移动过则不算长按
    private boolean pressMoved;
    // 是否屏蔽紧接着的一次点击，长按与拖拽后置位
    private boolean suppressNextClick;
    // 最近一次交互的纳秒时间戳，任何事件都会刷新
    private long lastInteractionNanos;
    // 空闲多久后触发 onIdle，单位毫秒，Long.MAX_VALUE 表示永不触发
    private long idleNotifyMillis;
    // 是否已经通知过空闲，避免重复回调
    private boolean idleNotified;
    // 上一次检查环境的纳秒时间戳，用于把检查限制为每秒一次
    private long lastEnvironmentNanos;
    // 上一次记录的时间段
    private TimePeriod lastTimePeriod;
    // 最近一次取得的屏幕工作区，避免频繁查询
    private ScreenArea cachedScreen = ScreenArea.EMPTY;

    // 是否正在执行定时行走
    private boolean moving;
    // 本次行走的起始时刻
    private long moveStartNanos;
    // 本次行走的总时长，单位纳秒
    private long moveDurationNanos;
    // 行走起点的横坐标
    private double moveStartX;
    // 行走起点的纵坐标
    private double moveStartY;
    // 行走终点的横坐标
    private double moveTargetX;
    // 行走终点的纵坐标
    private double moveTargetY;
    // 是否处于跟随指针模式
    private boolean following;
    // 跟随指针时保持的距离
    private double followDistance;
    // 跟随指针的移动速度，单位像素每秒
    private double followSpeed;
    // 是否处于躲避指针模式
    private boolean avoiding;
    // 触发躲避的距离阈值
    private double avoidDistance;

    /**
     * 加载宠物
     * 初始化全部行为参数并建立上下文，重复加载会抛出异常；结束时依次调用 onInit 与 onReady 并刷新动画
     */
    @Override
    public final void onLoad(PetContext context) {
        if (this.context != null) {
            throw new IllegalStateException("宠物已经加载过了: " + context.id());
        }
        this.context = Objects.requireNonNull(context, "context");
        PetConfig config = context.config();
        this.facePointerEnabled = config.getBoolean("behavior.facePointer", true);
        this.restAfterNanos = secondsToNanos(config.getDouble("behavior.restAfterSeconds", 180));
        this.dizzyNanos = secondsToNanos(config.getDouble("behavior.dizzySeconds", 2.0));
        this.touchNanos = secondsToNanos(config.getDouble("behavior.touchSeconds", 0.9));
        this.facingIntervalNanos = Math.max(16_000_000L, (long) (config.getDouble("behavior.facingIntervalSeconds", 0.08) * 1e9));
        this.longPressMillis = Math.max(120L, (long) (config.getDouble("behavior.longPressSeconds", 0.7) * 1000));
        double idleNotifySeconds = config.getDouble("behavior.idleNotifySeconds", 60);
        this.idleNotifyMillis = idleNotifySeconds <= 0 ? Long.MAX_VALUE : (long) (idleNotifySeconds * 1000);
        double amplitude = config.getDouble("behavior.shakeAmplitude", 48);
        int reversals = config.getInt("behavior.shakeReversals", 3);
        long windowMillis = config.getInt("behavior.shakeWindowMillis", 600);
        this.dragShake = new ShakeDetector(amplitude, reversals, windowMillis);
        this.hoverShake = new ShakeDetector(Math.max(16, amplitude * 0.75), reversals, windowMillis);

        long now = context.input().nowNanos();
        this.lastInteractionNanos = now;
        this.lastEnvironmentNanos = now;
        ScreenArea initialScreen = context.view().workArea();
        this.cachedScreen = initialScreen == null ? ScreenArea.EMPTY : initialScreen;
        this.lastTimePeriod = timePeriod();

        onInit();
        onReady();
        updateAnimation(context.input().nowNanos());
    }

    /**
     * 每帧心跳
     * 依次驱动输入轮询、自动转向、移动、定时器、环境检查与动画刷新，最后交给 onTickPet
     */
    @Override
    public final void onTick(long deltaNanos) {
        long now = context.input().nowNanos();
        pollGlobalInput(now);
        updateFacing(now);
        updateMotion(now, deltaNanos);
        updateTimers(now);
        updateEnvironment(now);
        updateAnimation(now);
        onTickPet(deltaNanos);
    }

    /**
     * 事件分发
     * 统一刷新交互时间，再按事件类型调用对应回调，最后调用 onAnyEvent
     */
    @Override
    public final void onEvent(PetEvent event) {
        lastInteractionNanos = context.input().nowNanos();
        switch (event) {
            case PetEvent.PointerEntered e -> onPointerEntered(e);
            case PetEvent.PointerExited e -> onPointerExited(e);
            case PetEvent.PointerMoved e -> onPointerMoved(e);
            case PetEvent.Pressed e -> onPressed(e);
            case PetEvent.Released e -> onReleased(e);
            case PetEvent.Dragged e -> onDragged(e);
            case PetEvent.Wheel e -> onWheel(e);
            case PetEvent.Clicked e -> onClicked(e);
            case PetEvent.Shaken e -> onShaken(e);
            case PetEvent.KeyActivity e -> onKeyActivity(e);
            case PetEvent.MouseActivity e -> onMouseActivity(e);
            case PetEvent.Custom e -> onCustomEvent(e);
        }
        onAnyEvent(event);
    }

    /**
     * 卸载宠物
     * 先调用 onUnloadPet，再清理定时任务与冷却表并解除上下文引用
     */
    @Override
    public final void onUnload() {
        try {
            onUnloadPet();
        } finally {
            timers.clear();
            cooldowns.clear();
            context = null;
        }
    }

    /**
     * 初始化
     * 在上下文与行为参数就绪后、首次 onReady 之前调用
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
     * 每帧回调
     * 在每帧末尾调用，参数为距上一帧的纳秒间隔
     */
    protected void onTickPet(long deltaNanos) {
    }

    /**
     * 处理任意事件
     * 任意事件分发结束后调用，可用于统一统计或响应
     */
    protected void onAnyEvent(PetEvent event) {
    }

    /**
     * 处理自定义事件
     * 事件携带名称与载荷，由外部主动投递
     */
    protected void onCustomEvent(PetEvent.Custom event) {
    }

    /**
     * 处理卸载前
     * 在定时器与上下文清理之前执行，适合保存状态
     */
    protected void onUnloadPet() {
    }

    /**
     * 处理指针进入
     * 标记悬停、朝向指针并切换到悬停动画
     */
    protected void onPointerEntered(PetEvent.PointerEntered event) {
        pointerInside = true;
        faceTo(event.x());
        play(animationFocus());
    }

    /**
     * 处理指针离开
     * 清除悬停标记并立即刷新动画
     */
    protected void onPointerExited(PetEvent.PointerExited event) {
        pointerInside = false;
        updateAnimation(context.input().nowNanos());
    }

    /**
     * 处理指针移动
     * 未处于拖拽时转向，并检测悬停抖动以触发眩晕
     */
    protected void onPointerMoved(PetEvent.PointerMoved event) {
        if (!dragging) {
            faceTo(event.x());
        }
        if (hoverShake.accept(event.x(), context.input().nowNanos())) {
            onShaken(new PetEvent.Shaken(true));
        }
    }

    /**
     * 处理主键按下
     * 进入准备拖拽状态，记录抓取偏移与长按判定所需的起点，并停止自动移动
     */
    protected void onPressed(PetEvent.Pressed event) {
        if (event.button() != PetEvent.Button.PRIMARY) {
            return;
        }
        pressed = true;
        dragging = true;
        stopMoving();
        grabOffsetX = event.x() - view().x();
        grabOffsetY = event.y() - view().y();
        dragShake.reset();
        pressStartNanos = context.input().nowNanos();
        pressStartX = event.x();
        pressStartY = event.y();
        pressMoved = false;
        suppressNextClick = false;
        onDragStarted(event);
        play(animationDrag());
    }

    /**
     * 处理主键抬起
     * 结算长按与拖拽，发生长按或移动过都会屏蔽随后的点击
     */
    protected void onReleased(PetEvent.Released event) {
        if (event.button() != PetEvent.Button.PRIMARY) {
            return;
        }
        long now = context.input().nowNanos();
        long held = pressStartNanos == 0L ? 0L : now - pressStartNanos;
        boolean longPress = pressed && !pressMoved && held >= longPressMillis;
        pressed = false;
        dragging = false;
        pressStartNanos = 0L;
        if (longPress) {
            suppressNextClick = true;
            onLongPress(event, held);
        } else if (pressMoved) {
            suppressNextClick = true;
        }
        onDragEnded(event);
        updateAnimation(now);
    }

    /**
     * 处理拖拽
     * 跟随指针移动窗口，位移超过五像素后记为拖拽，同时检测拖拽抖动
     */
    protected void onDragged(PetEvent.Dragged event) {
        if (!pressed) {
            return;
        }
        if (!pressMoved && Math.hypot(event.x() - pressStartX, event.y() - pressStartY) > 5) {
            pressMoved = true;
        }
        view().moveTo(event.x() - grabOffsetX, event.y() - grabOffsetY);
        if (dragShake.accept(event.x(), context.input().nowNanos())) {
            onShaken(new PetEvent.Shaken(true));
        }
    }

    /**
     * 处理滚轮滚动
     * 播放一次触摸反应
     */
    protected void onWheel(PetEvent.Wheel event) {
        touch();
    }

    /**
     * 处理点击
     * 先消费被屏蔽的点击，再区分双击与命中区域的单击
     */
    protected void onClicked(PetEvent.Clicked event) {
        if (event.button() == PetEvent.Button.PRIMARY && consumeSuppressedClick()) {
            return;
        }
        touch();
        if (event.clickCount() >= 2) {
            onDoubleClick(event);
            return;
        }
        double localX = localX(event.x());
        double localY = localY(event.y());
        onHitArea(hitArea(localX, localY), event, localX, localY);
    }

    /**
     * 处理双击
     * 仅在点击计数达到两次时触发
     */
    protected void onDoubleClick(PetEvent.Clicked event) {
    }

    /**
     * 处理拖拽开始
     * 在主键按下时立即调用
     */
    protected void onDragStarted(PetEvent.Pressed event) {
    }

    /**
     * 处理拖拽结束
     * 在主键抬起时调用，无论是否真正移动过
     */
    protected void onDragEnded(PetEvent.Released event) {
    }

    /**
     * 处理长按
     * 参数为按住的毫秒数，默认只播放触摸反应
     */
    protected void onLongPress(PetEvent.Released event, long heldMillis) {
        touch();
    }

    /**
     * 处理命中区域
     * 区域名由 hitArea 给出，局部坐标以窗口左上角为原点
     */
    protected void onHitArea(String area, PetEvent.Clicked event, double localX, double localY) {
    }

    /**
     * 处理屏幕区域变化
     * 参数 previous 为变化前的工作区
     */
    protected void onScreenChanged(ScreenArea previous, ScreenArea current) {
    }

    /**
     * 处理时段变化
     * 例如从白天进入夜晚
     */
    protected void onTimePeriodChanged(TimePeriod period) {
    }

    /**
     * 处理用户空闲
     * 空闲达到配置阈值时回调一次，参数为已空闲的毫秒数
     */
    protected void onIdle(long idleMillis) {
    }

    /**
     * 处理用户回归
     * 用户从空闲状态恢复操作时调用，与 onIdle 成对出现
     */
    protected void onUserReturned() {
    }

    /**
     * 处理摇晃
     * 检测到快速摇晃时调用，默认让宠物进入眩晕
     */
    protected void onShaken(PetEvent.Shaken event) {
        enterDizzy();
    }

    /**
     * 处理按键活动
     * 参数为全局按键的累计次数与本次增量
     */
    protected void onKeyActivity(PetEvent.KeyActivity event) {
    }

    /**
     * 处理鼠标活动
     * 参数为全局鼠标按键的累计次数与本次增量
     */
    protected void onMouseActivity(PetEvent.MouseActivity event) {
    }

    /**
     * 读取空闲动画名
     * 取自 animation.idle 配置，缺省为 default
     */
    protected String animationIdle() {
        return config().get("animation.idle", "default");
    }

    /**
     * 读取悬停动画名
     * 取自 animation.focus 配置，缺省为 focus
     */
    protected String animationFocus() {
        return config().get("animation.focus", "focus");
    }

    /**
     * 读取拖拽动画名
     * 取自 animation.drag 配置，缺省时依次回退到 press、move、default
     */
    protected String animationDrag() {
        return firstAvailable(config().get("animation.drag", "drag"), "press", "move", "default");
    }

    /**
     * 读取眩晕动画名
     * 取自 animation.dizzy 配置，缺省时依次回退到 special、sad、default
     */
    protected String animationDizzy() {
        return firstAvailable(config().get("animation.dizzy", "dizzy"), "special", "sad", "default");
    }

    /**
     * 读取触摸动画名
     * 取自 animation.touch 配置，缺省时依次回退到 focus、default
     */
    protected String animationTouch() {
        return firstAvailable(config().get("animation.touch", "touch"), "focus", "default");
    }

    /**
     * 读取休息动画名
     * 取自 animation.rest 配置，缺省时回退到 default
     */
    protected String animationRest() {
        return firstAvailable(config().get("animation.rest", "rest"), "default");
    }

    /**
     * 读取行走动画名
     * 取自 animation.walk 配置，缺省时依次回退到 move、press、default
     */
    protected String animationWalk() {
        return firstAvailable(config().get("animation.walk", "walk"), "move", "press", "default");
    }

    /**
     * 推导目标动画
     * 按优先级选择当前应播放的动画：一次性动画、眩晕、拖拽、触摸、行走、悬停、休息，最后回落到空闲
     */
    protected String desiredAnimation(long nowNanos) {
        if (oneShotAnimation != null && nowNanos < oneShotUntilNanos) {
            return oneShotAnimation;
        }
        if (nowNanos < dizzyUntilNanos) {
            return animationDizzy();
        }
        if (dragging) {
            return animationDrag();
        }
        if (nowNanos < touchUntilNanos) {
            return animationTouch();
        }
        if (isMoving()) {
            return animationWalk();
        }
        if (pointerInside) {
            return animationFocus();
        }
        if (idleMillis() >= restAfterNanos / 1_000_000L) {
            return animationRest();
        }
        return animationIdle();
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
        if (!resolved.equals(view().currentAnimation())) {
            view().play(resolved);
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
        oneShotUntilNanos = context.input().nowNanos() + Math.max(1, millis) * 1_000_000L;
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
        updateAnimation(context.input().nowNanos());
    }

    /**
     * 判断动画播放中
     * 视图当前是否正在播放指定动画
     */
    protected boolean isPlaying(String animation) {
        return animation != null && animation.equals(view().currentAnimation());
    }

    /**
     * 进入眩晕
     * 设置眩晕结束时刻并立即切换动画，已在眩晕中则忽略
     */
    protected void enterDizzy() {
        long now = context.input().nowNanos();
        if (now < dizzyUntilNanos) {
            return;
        }
        dizzyUntilNanos = now + dizzyNanos;
        play(animationDizzy());
    }

    /**
     * 触发触摸反应
     * 更新结束时刻并播放触摸动画
     */
    protected void touch() {
        touchUntilNanos = context.input().nowNanos() + touchNanos;
        play(animationTouch());
    }

    /**
     * 面向目标
     * 按目标屏幕横坐标决定朝向，位于窗口左半侧时水平翻转
     */
    protected void faceTo(double screenX) {
        double centerX = view().x() + view().width() / 2.0;
        view().setFlipX(screenX < centerX);
    }

    /**
     * 面向指针
     * 仅在启用自动朝向时生效，让宠物面向当前指针
     */
    protected void facePointer() {
        if (facePointerEnabled) {
            faceTo(input().pointerX());
        }
    }

    /**
     * 移动窗口
     * 直接移动到指定屏幕坐标，不做边界约束
     */
    protected void moveTo(double x, double y) {
        view().moveTo(x, y);
    }

    /**
     * 显示气泡
     * 在头顶显示三秒气泡文字
     */
    protected void showBubble(String text) {
        context.showBubble(text, 3000);
    }

    /**
     * 显示气泡指定时长
     * 在头顶显示指定时长的气泡文字
     */
    protected void showBubble(String text, long millis) {
        context.showBubble(text, millis);
    }

    /**
     * 输出日志
     * 向宠物日志写入一条消息
     */
    protected void log(String message) {
        context.log(message);
    }

    /**
     * 说话
     * 让宠物说一句话，气泡显示三秒
     */
    protected void say(String text) {
        showBubble(text, 3000);
    }

    /**
     * 说话指定时长
     * 让宠物说一句话，并指定气泡显示的毫秒数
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
     * 相对移动
     * 在当前位置基础上偏移，结果会被约束在屏幕工作区内
     */
    protected void moveBy(double deltaX, double deltaY) {
        moveToClamped(view().x() + deltaX, view().y() + deltaY);
    }

    /**
     * 定时行走
     * 在指定时长内线性走向目标点，时长不大于零时直接瞬移，终点被约束在屏幕工作区内
     */
    protected void walkTo(double targetX, double targetY, long durationMillis) {
        ScreenArea area = screen();
        if (!area.isEmpty()) {
            targetX = area.clampX(targetX, view().width());
            targetY = area.clampY(targetY, view().height());
        }
        if (durationMillis <= 0) {
            moveToClamped(targetX, targetY);
            return;
        }
        moving = true;
        following = false;
        avoiding = false;
        moveStartNanos = context.input().nowNanos();
        moveDurationNanos = durationMillis * 1_000_000L;
        moveStartX = view().x();
        moveStartY = view().y();
        moveTargetX = targetX;
        moveTargetY = targetY;
        faceTo(targetX + view().width() / 2.0);
    }

    /**
     * 按速度行走
     * 以像素每秒为单位走向目标点，内部换算成持续时长后交给定时行走
     */
    protected void walkTo(double targetX, double targetY, double pixelsPerSecond) {
        double distance = Math.hypot(targetX - view().x(), targetY - view().y());
        double speed = Math.max(1, pixelsPerSecond);
        walkTo(targetX, targetY, (long) Math.max(1, distance / speed * 1000));
    }

    /**
     * 停止移动
     * 同时停止定时行走、跟随与躲避
     */
    protected void stopMoving() {
        moving = false;
        following = false;
        avoiding = false;
    }

    /**
     * 判断是否移动
     * 跟随与躲避只在尚未到位时才算移动
     */
    protected boolean isMoving() {
        if (moving) {
            return true;
        }
        if (!following && !avoiding) {
            return false;
        }
        double distance = distanceToPointer();
        return (following && distance > followDistance + 4)
            || (avoiding && distance < avoidDistance);
    }

    /**
     * 跟随指针
     * 切换到跟随模式，与指针保持指定距离并按给定速度靠近
     */
    protected void followPointer(double keepDistance, double pixelsPerSecond) {
        moving = false;
        following = true;
        avoiding = false;
        followDistance = Math.max(0, keepDistance);
        followSpeed = Math.max(1, pixelsPerSecond);
    }

    /**
     * 躲避指针
     * 切换到躲避模式，指针进入指定距离内时向外退让
     */
    protected void avoidPointer(double distance) {
        moving = false;
        following = false;
        avoiding = true;
        avoidDistance = Math.max(1, distance);
    }

    /**
     * 无条件面向指针
     * 直接面向当前指针，不受自动朝向开关限制
     */
    protected void faceToPointer() {
        faceTo(input().pointerX());
    }

    /**
     * 计算指针距离
     * 计算宠物中心到指针的距离
     */
    protected double distanceToPointer() {
        double centerX = view().x() + view().width() / 2.0;
        double centerY = view().y() + view().height() / 2.0;
        return Math.hypot(input().pointerX() - centerX, input().pointerY() - centerY);
    }

    /**
     * 判断指针靠近
     * 指针是否在指定距离以内
     */
    protected boolean isNearPointer(double distance) {
        return distanceToPointer() <= distance;
    }

    /**
     * 每帧推进移动
     * 定时行走按时间线性插值，跟随与躲避按速度逐帧逼近，拖拽时暂停
     */
    private void updateMotion(long now, long deltaNanos) {
        if (dragging) {
            moving = false;
            following = false;
            avoiding = false;
            return;
        }
        double deltaSeconds = Math.max(0L, deltaNanos) / 1_000_000_000.0;
        if (moving) {
            double progress = (now - moveStartNanos) / (double) Math.max(1L, moveDurationNanos);
            if (progress >= 1) {
                moveToClamped(moveTargetX, moveTargetY);
                moving = false;
            } else {
                double x = moveStartX + (moveTargetX - moveStartX) * progress;
                double y = moveStartY + (moveTargetY - moveStartY) * progress;
                moveToClamped(x, y);
            }
            return;
        }
        if (!following && !avoiding) {
            return;
        }
        double centerX = view().x() + view().width() / 2.0;
        double centerY = view().y() + view().height() / 2.0;
        double pointerX = input().pointerX();
        double pointerY = input().pointerY();
        double dx = pointerX - centerX;
        double dy = pointerY - centerY;
        double distance = Math.hypot(dx, dy);
        if (following && distance > followDistance + 4 && distance > 0.001) {
            double step = followSpeed * deltaSeconds;
            moveToClamped(centerX + dx / distance * step, centerY + dy / distance * step);
            faceTo(pointerX);
        } else if (avoiding && distance < avoidDistance && distance > 0.001) {
            double step = Math.min(avoidDistance - distance, 8 * deltaSeconds + 1);
            moveToClamped(centerX - dx / distance * step, centerY - dy / distance * step);
            faceTo(pointerX);
        }
    }

    /**
     * 约束移动
     * 把窗口移动到屏幕坐标，超出工作区时自动收回
     */
    private void moveToClamped(double x, double y) {
        ScreenArea area = screen();
        if (!area.isEmpty()) {
            x = area.clampX(x, view().width());
            y = area.clampY(y, view().height());
        }
        view().moveTo(x, y);
    }

    /**
     * 获取屏幕区域
     * 返回当前屏幕工作区，结果会被缓存，变化时由 updateEnvironment 刷新
     */
    protected final ScreenArea screen() {
        if (cachedScreen.isEmpty()) {
            ScreenArea area = view().workArea();
            cachedScreen = area == null ? ScreenArea.EMPTY : area;
        }
        return cachedScreen;
    }

    /**
     * 判断贴边
     * 是否贴着屏幕工作区的某条边，容差为两像素
     */
    protected boolean isOnEdge() {
        ScreenArea area = screen();
        if (area.isEmpty()) {
            return false;
        }
        double x = view().x();
        double y = view().y();
        double right = x + view().width();
        double bottom = y + view().height();
        return x <= area.x() + 2
            || right >= area.maxX() - 2
            || y <= area.y() + 2
            || bottom >= area.maxY() - 2;
    }

    /**
     * 贴到屏幕边缘
     * 把宠物对齐到指定边缘，区域未知或边缘为空时忽略
     */
    protected void snapToEdge(ScreenEdge edge) {
        ScreenArea area = screen();
        if (area.isEmpty() || edge == null) {
            return;
        }
        double x = view().x();
        double y = view().y();
        switch (edge) {
            case LEFT -> x = area.x();
            case RIGHT -> x = area.maxX() - view().width();
            case TOP -> y = area.y();
            case BOTTOM -> y = area.maxY() - view().height();
        }
        view().moveTo(x, y);
    }

    /**
     * 拉回屏幕内
     * 把宠物移回屏幕工作区内部
     */
    protected void clampToScreen() {
        ScreenArea area = screen();
        if (area.isEmpty()) {
            return;
        }
        view().moveTo(
            area.clampX(view().x(), view().width()),
            area.clampY(view().y(), view().height())
        );
    }

    /**
     * 计算局部横坐标
     * 把屏幕横坐标换算成窗口内的坐标
     */
    protected double localX(double screenX) {
        return screenX - view().x();
    }

    /**
     * 计算局部纵坐标
     * 把屏幕纵坐标换算成窗口内的坐标
     */
    protected double localY(double screenY) {
        return screenY - view().y();
    }

    /**
     * 计算指针局部横坐标
     * 指针位置在窗口内的横坐标
     */
    protected double pointerLocalX() {
        return localX(input().pointerX());
    }

    /**
     * 计算指针局部纵坐标
     * 指针位置在窗口内的纵坐标
     */
    protected double pointerLocalY() {
        return localY(input().pointerY());
    }

    /**
     * 判定命中区域
     * 根据局部坐标判定，默认整只宠物都算 body
     */
    protected String hitArea(double localX, double localY) {
        return "body";
    }

    /**
     * 延迟执行
     * 指定毫秒后执行一次任务，返回的句柄可用于提前取消
     */
    protected final TimerHandle after(long millis, Runnable task) {
        long now = context.input().nowNanos();
        TimerTask timer = new TimerTask(task, now + Math.max(1, millis) * 1_000_000L, 0L);
        timers.add(timer);
        return timer.handle;
    }

    /**
     * 重复执行
     * 每隔指定毫秒执行一次任务，返回的句柄可用于取消
     */
    protected final TimerHandle every(long millis, Runnable task) {
        long now = context.input().nowNanos();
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
        long now = context.input().nowNanos();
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
        return next == null || context.input().nowNanos() >= next;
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
     * 检查环境
     * 每秒检查一次屏幕区域、时间段与用户空闲状态，变化时回调
     */
    private void updateEnvironment(long now) {
        if (now - lastEnvironmentNanos < 1_000_000_000L) {
            return;
        }
        lastEnvironmentNanos = now;
        ScreenArea area = view().workArea();
        if (area == null) {
            area = ScreenArea.EMPTY;
        }
        if (!area.equals(cachedScreen)) {
            ScreenArea previous = cachedScreen;
            cachedScreen = area;
            onScreenChanged(previous, area);
        }
        TimePeriod period = timePeriod();
        if (period != lastTimePeriod) {
            lastTimePeriod = period;
            onTimePeriodChanged(period);
        }
        long idle = idleMillis();
        if (!idleNotified && idle >= idleNotifyMillis) {
            idleNotified = true;
            onIdle(idle);
        } else if (idleNotified && idle < 1000) {
            idleNotified = false;
            onUserReturned();
        }
    }

    /**
     * 计算当前时段
     * 按本地时间的小时数计算
     */
    protected final TimePeriod timePeriod() {
        int hour = LocalTime.now().getHour();
        if (hour < 6) {
            return TimePeriod.LATE_NIGHT;
        }
        if (hour < 12) {
            return TimePeriod.MORNING;
        }
        if (hour < 18) {
            return TimePeriod.DAY;
        }
        if (hour < 22) {
            return TimePeriod.EVENING;
        }
        return TimePeriod.NIGHT;
    }

    /**
     * 判断夜晚
     * 当前是否为夜晚或深夜
     */
    protected final boolean isNight() {
        TimePeriod period = lastTimePeriod == null ? timePeriod() : lastTimePeriod;
        return period == TimePeriod.NIGHT || period == TimePeriod.LATE_NIGHT;
    }

    /**
     * 判断深夜
     * 当前是否处于深夜
     */
    protected final boolean isLateNight() {
        TimePeriod period = lastTimePeriod == null ? timePeriod() : lastTimePeriod;
        return period == TimePeriod.LATE_NIGHT;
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
     * 获取上下文
     * 返回宠物上下文，未加载或已卸载时抛出异常
     */
    protected final PetContext context() {
        return requireContext();
    }

    /**
     * 获取视图
     * 用于播放动画与移动窗口
     */
    protected final PetView view() {
        return requireContext().view();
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
     * 获取描述信息
     * 包含动画表与元数据
     */
    protected final PetDescriptor descriptor() {
        return requireContext().descriptor();
    }

    /**
     * 判断指针在内
     * 指针是否位于宠物窗口内
     */
    public final boolean isPointerInside() {
        return pointerInside;
    }

    /**
     * 判断悬停
     * 是否处于悬停状态，与 isPointerInside 同义
     */
    public final boolean isHovered() {
        return pointerInside;
    }

    /**
     * 获取交互间隔毫秒
     * 距离最近一次交互已经过去的毫秒数
     */
    public final long lastInteractionMillis() {
        return Math.max(0L, (context.input().nowNanos() - lastInteractionNanos) / 1_000_000L);
    }

    /**
     * 判断是否可交互
     * 距最近一次交互是否已超过指定的冷却毫秒数
     */
    public final boolean canInteract(long cooldownMillis) {
        return lastInteractionMillis() >= Math.max(0, cooldownMillis);
    }

    /**
     * 判断用户活跃
     * 用户最近一分钟内是否有操作
     */
    protected final boolean isUserActive() {
        return idleMillis() < 60_000;
    }

    /**
     * 判断用户空闲
     * 用户空闲时间是否已达到指定的秒数
     */
    protected final boolean isUserIdle(long seconds) {
        return idleMillis() >= Math.max(0, seconds) * 1000L;
    }

    /**
     * 消费屏蔽点击标记
     * 被屏蔽的点击标记命中时返回真并清除标记
     */
    protected final boolean consumeSuppressedClick() {
        if (suppressNextClick) {
            suppressNextClick = false;
            return true;
        }
        return false;
    }

    /**
     * 判断是否拖拽中
     * 窗口当前是否正在被拖拽
     */
    public final boolean isDragging() {
        return dragging;
    }

    /**
     * 判断是否按下
     * 主键是否仍处于按下状态
     */
    public final boolean isPressed() {
        return pressed;
    }

    /**
     * 判断眩晕中
     * 是否处于眩晕持续时间内，未加载时返回假
     */
    public final boolean isDizzy() {
        return context != null && context.input().nowNanos() < dizzyUntilNanos;
    }

    /**
     * 获取按键累计次数
     * 读取全局输入的按键累计值
     */
    public final long keyPressCount() {
        return input().keyPressCount();
    }

    /**
     * 获取鼠标累计次数
     * 读取全局输入的鼠标按键累计值
     */
    public final long mousePressCount() {
        return input().mousePressCount();
    }

    /**
     * 获取空闲毫秒数
     * 用户已经空闲的时长，单位毫秒
     */
    public final long idleMillis() {
        return input().idleMillis();
    }

    /**
     * 轮询全局输入
     * 比对按键与鼠标的累计计数，变化时分别派发活动事件，首帧只记录基线
     */
    private void pollGlobalInput(long now) {
        InputSnapshot input = context.input();
        long keys = input.keyPressCount();
        long mice = input.mousePressCount();
        if (lastKeyCount < 0) {
            lastKeyCount = keys;
            lastMouseCount = mice;
            return;
        }
        if (keys != lastKeyCount) {
            long delta = keys - lastKeyCount;
            lastKeyCount = keys;
            onKeyActivity(new PetEvent.KeyActivity(keys, delta));
        }
        if (mice != lastMouseCount) {
            long delta = mice - lastMouseCount;
            lastMouseCount = mice;
            onMouseActivity(new PetEvent.MouseActivity(mice, delta));
        }
    }

    /**
     * 自动转向
     * 按配置的间隔朝向指针，拖拽中或关闭该行为时跳过
     */
    private void updateFacing(long now) {
        if (!facePointerEnabled || dragging) {
            return;
        }
        if (now - lastFacingNanos < facingIntervalNanos) {
            return;
        }
        lastFacingNanos = now;
        faceTo(input().pointerX());
    }

    /**
     * 刷新动画
     * 结束到期的一次性动画并执行其回调，再按状态机选择动画
     */
    private void updateAnimation(long now) {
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
     * 解析动画名
     * 把名称规整为实际存在的动画，依次回退到默认动画与任意可用动画
     */
    private String resolveAnimationName(String animation) {
        PetDescriptor descriptor = descriptor();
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
    private String firstAvailable(String preferred, String... fallbacks) {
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
     * 校验上下文
     * 返回宠物上下文，未加载或已卸载时抛出异常
     */
    private PetContext requireContext() {
        if (context == null) {
            throw new IllegalStateException("宠物尚未加载或已经卸载");
        }
        return context;
    }

    /**
     * 秒换算成纳秒
     * 把秒数换算成纳秒，负数按零处理
     */
    private static long secondsToNanos(double seconds) {
        return (long) (Math.max(0.0, seconds) * 1_000_000_000L);
    }
}
