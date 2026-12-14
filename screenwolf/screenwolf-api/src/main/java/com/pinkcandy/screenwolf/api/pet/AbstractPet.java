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
 * 桌宠基类：内置了常见互动，宠物作者只需要继承并重写少量方法。
 *
 * <h2>内置互动</h2>
 * <ul>
 *   <li><b>指向待机</b>：鼠标进入播放 {@code focus}，离开回到 {@code default}。</li>
 *   <li><b>水平翻转</b>：精灵始终面向鼠标（可通过配置关闭）。</li>
 *   <li><b>拖拽</b>：按住左键拖动窗口，播放 {@code drag}。</li>
 *   <li><b>快速摇晃</b>：拖动或鼠标在宠物上方快速左右甩动，播放 {@code dizzy}。</li>
 *   <li><b>点击/滚轮</b>：播放 {@code touch}。</li>
 *   <li><b>键鼠计数</b>：本类每帧轮询全局输入，并回调 {@link #onKeyActivity} /
 *       {@link #onMouseActivity}；也可用 {@link #keyPressCount()} 直接读取。</li>
 *   <li><b>长时间无操作</b>：播放 {@code rest}。</li>
 * </ul>
 *
 * <h2>通用能力</h2>
 * <ul>
 *   <li><b>表达</b>：{@link #say}、{@link #sayRandom}、{@link #playOnce(String, long, Runnable)}、
 *       {@link #playSequence(String...)}。</li>
 *   <li><b>运动</b>：{@link #walkTo}、{@link #followPointer}、{@link #avoidPointer}、
 *       {@link #snapToEdge}。</li>
 *   <li><b>感知</b>：{@link #screen}、{@link #localX}、{@link #hitArea}、
 *       {@link #timePeriod}、{@link #onIdle}。</li>
 *   <li><b>计时</b>：{@link #after}、{@link #every}、{@link #cooldown}、
 *       {@link #randomInt}、{@link #chance}、{@link #pick}。</li>
 * </ul>
 *
 * <h2>扩展方式</h2>
 * <ol>
 *   <li>重写 {@link #animationIdle()} 等动画名方法，改用自己的动画。</li>
 *   <li>重写 {@link #onPointerEntered}、{@link #onShaken} 等事件方法，先调用
 *       {@code super.xxx(...)} 保留默认行为，再追加自己的逻辑。</li>
 *   <li>重写 {@link #desiredAnimation(long)} 完全接管状态机。</li>
 *   <li>直接使用 {@code context().view()} 播放任意动画、移动窗口。</li>
 * </ol>
 *
 * <p>生命周期方法 {@link #onLoad}、{@link #onTick}、{@link #onEvent}、
 * {@link #onUnload} 是 final 的，扩展请使用对应的 {@code onXxx} 钩子。</p>
 */
public abstract class AbstractPet implements Pet {
    /** 一天的时段，供时间相关玩法使用。 */
    public enum TimePeriod {
        MORNING,
        DAY,
        EVENING,
        NIGHT,
        LATE_NIGHT
    }

    /** 屏幕边缘，供贴边玩法使用。 */
    public enum ScreenEdge {
        LEFT,
        RIGHT,
        TOP,
        BOTTOM
    }

    /** {@link #after(long, Runnable)} / {@link #every(long, Runnable)} 的取消句柄。 */
    public static final class TimerHandle {
        private boolean cancelled;

        private TimerHandle() {
        }

        public void cancel() {
            cancelled = true;
        }

        public boolean isCancelled() {
            return cancelled;
        }
    }

    private static final class TimerTask {
        private final TimerHandle handle = new TimerHandle();
        private final Runnable action;
        private final long intervalNanos;
        private long nextNanos;
        private boolean fired;

        private TimerTask(Runnable action, long nextNanos, long intervalNanos) {
            this.action = action;
            this.nextNanos = nextNanos;
            this.intervalNanos = intervalNanos;
        }
    }

    private PetContext context;
    private ShakeDetector dragShake;
    private ShakeDetector hoverShake;

    private boolean pointerInside;
    private boolean pressed;
    private boolean dragging;
    private double grabOffsetX;
    private double grabOffsetY;

    private long dizzyUntilNanos;
    private long touchUntilNanos;
    private long oneShotUntilNanos;
    private String oneShotAnimation;

    private long lastFacingNanos;
    private long lastKeyCount = -1;
    private long lastMouseCount = -1;

    private boolean facePointerEnabled;
    private long restAfterNanos;
    private long dizzyNanos;
    private long touchNanos;
    private long facingIntervalNanos;

    private final Random random = new Random();
    private final List<TimerTask> timers = new ArrayList<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private Runnable oneShotFinished;

    private long longPressMillis;
    private long pressStartNanos;
    private double pressStartX;
    private double pressStartY;
    private boolean pressMoved;
    private boolean suppressNextClick;
    private long lastInteractionNanos;
    private long idleNotifyMillis;
    private boolean idleNotified;
    private long lastEnvironmentNanos;
    private TimePeriod lastTimePeriod;
    private ScreenArea cachedScreen = ScreenArea.EMPTY;

    private boolean moving;
    private long moveStartNanos;
    private long moveDurationNanos;
    private double moveStartX;
    private double moveStartY;
    private double moveTargetX;
    private double moveTargetY;
    private boolean following;
    private double followDistance;
    private double followSpeed;
    private boolean avoiding;
    private double avoidDistance;

    // === 生命周期 ============================================================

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

    // === 扩展钩子 ============================================================

    /** 上下文就绪后、默认行为启用前调用。 */
    protected void onInit() {
    }

    /** 所有内置初始化完成后调用，适合播放开场动画。 */
    protected void onReady() {
    }

    /** 每帧在默认逻辑之后调用。 */
    protected void onTickPet(long deltaNanos) {
    }

    /** 每个事件都会在具体处理器之后调用，适合做日志或自定义事件处理。 */
    protected void onAnyEvent(PetEvent event) {
    }

    /** 收到 {@link PetEvent.Custom} 时调用。 */
    protected void onCustomEvent(PetEvent.Custom event) {
    }

    /** 卸载前调用，适合保存数据。 */
    protected void onUnloadPet() {
    }

    // === 事件处理（可重写） ==================================================

    /** 鼠标进入：进入待机（focus）状态并朝向鼠标。 */
    protected void onPointerEntered(PetEvent.PointerEntered event) {
        pointerInside = true;
        faceTo(event.x());
        play(animationFocus());
    }

    /** 鼠标离开：回到 idle/rest。 */
    protected void onPointerExited(PetEvent.PointerExited event) {
        pointerInside = false;
        updateAnimation(context.input().nowNanos());
    }

    /** 鼠标在宠物上移动：朝向鼠标，并检测「快速左右甩动」。 */
    protected void onPointerMoved(PetEvent.PointerMoved event) {
        if (!dragging) {
            faceTo(event.x());
        }
        if (hoverShake.accept(event.x(), context.input().nowNanos())) {
            onShaken(new PetEvent.Shaken(true));
        }
    }

    /** 左键按下：开始拖拽，记录抓取偏移。 */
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

    /** 左键松开：结束拖拽；短按未移动会触发 {@link #onLongPress}。 */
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

    /** 拖拽中：窗口跟随鼠标，并检测摇晃。 */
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

    /** 滚轮：抚摸一下。 */
    protected void onWheel(PetEvent.Wheel event) {
        touch();
    }

    /** 点击：抚摸一下；双击额外触发 {@link #onDoubleClick}，单击可触发区域回调。 */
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

    /** 双击钩子，默认不做任何事。 */
    protected void onDoubleClick(PetEvent.Clicked event) {
    }

    /** 左键按下后、拖拽动画播放前调用。 */
    protected void onDragStarted(PetEvent.Pressed event) {
    }

    /** 左键松开后调用。 */
    protected void onDragEnded(PetEvent.Released event) {
    }

    /**
     * 按住不动超过 {@code behavior.longPressSeconds} 时调用。
     *
     * <p>默认播放一次抚摸动画；触发后本次点击不会再走 {@link #onClicked}。</p>
     */
    protected void onLongPress(PetEvent.Released event, long heldMillis) {
        touch();
    }

    /**
     * 单击命中区域回调。{@link #hitArea(double, double)} 默认返回 {@code "body"}，
     * 需要自定义区域的宠物可以重写两者。
     */
    protected void onHitArea(String area, PetEvent.Clicked event, double localX, double localY) {
    }

    /** 宠物所在屏幕工作区发生变化。 */
    protected void onScreenChanged(ScreenArea previous, ScreenArea current) {
    }

    /** 时段变化（早/午/晚/夜/深夜）。 */
    protected void onTimePeriodChanged(TimePeriod period) {
    }

    /** 用户持续无输入达到配置阈值。 */
    protected void onIdle(long idleMillis) {
    }

    /** 用户从空闲状态回来。 */
    protected void onUserReturned() {
    }

    /** 摇晃：默认进入眩晕。 */
    protected void onShaken(PetEvent.Shaken event) {
        enterDizzy();
    }

    /** 全局键盘按下计数变化。 */
    protected void onKeyActivity(PetEvent.KeyActivity event) {
    }

    /** 全局鼠标按下计数变化。 */
    protected void onMouseActivity(PetEvent.MouseActivity event) {
    }

    // === 内置方法（可调用 / 可重写） =========================================

    /** 待机动画名。 */
    protected String animationIdle() {
        return config().get("animation.idle", "default");
    }

    /** 指向动画名。 */
    protected String animationFocus() {
        return config().get("animation.focus", "focus");
    }

    /** 拖拽动画名；不存在时依次回退到 press、move、default。 */
    protected String animationDrag() {
        return firstAvailable(config().get("animation.drag", "drag"), "press", "move", "default");
    }

    /** 眩晕动画名；不存在时回退。 */
    protected String animationDizzy() {
        return firstAvailable(config().get("animation.dizzy", "dizzy"), "special", "sad", "default");
    }

    /** 抚摸动画名。 */
    protected String animationTouch() {
        return firstAvailable(config().get("animation.touch", "touch"), "focus", "default");
    }

    /** 休息动画名。 */
    protected String animationRest() {
        return firstAvailable(config().get("animation.rest", "rest"), "default");
    }

    /** 行走动画名；不存在时回退到 move、press、default。 */
    protected String animationWalk() {
        return firstAvailable(config().get("animation.walk", "walk"), "move", "press", "default");
    }

    /**
     * 当前应该播放的动画。重写它可以完全接管状态机。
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

    /** 播放动画（循环）。动画不存在时自动回退到默认动画。 */
    protected void play(String animation) {
        String resolved = resolveAnimationName(animation);
        if (resolved == null) {
            return;
        }
        if (!resolved.equals(view().currentAnimation())) {
            view().play(resolved);
        }
    }

    /** 临时播放一个动画，{@code millis} 后回到状态机。 */
    protected void playOnce(String animation, long millis) {
        playOnce(animation, millis, null);
    }

    /** 临时播放一个动画，结束后执行 {@code onFinished}。 */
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

    /** 依次播放一组动画；每段默认 1 秒。 */
    protected final void playSequence(String... animations) {
        playSequence(1000L, animations);
    }

    /** 依次播放一组动画。 */
    protected final void playSequence(long millisPerAnimation, String... animations) {
        if (animations == null || animations.length == 0) {
            return;
        }
        playSequenceStep(0, Math.max(1, millisPerAnimation), animations);
    }

    private void playSequenceStep(int index, long millis, String[] animations) {
        if (index >= animations.length) {
            return;
        }
        playOnce(animations[index], millis, () -> playSequenceStep(index + 1, millis, animations));
    }

    /** 停止一次性动画，回到当前状态机。 */
    protected void stopAnimation() {
        oneShotAnimation = null;
        oneShotFinished = null;
        updateAnimation(context.input().nowNanos());
    }

    /** 当前是否正在播放指定动画。 */
    protected boolean isPlaying(String animation) {
        return animation != null && animation.equals(view().currentAnimation());
    }

    /** 进入眩晕状态。 */
    protected void enterDizzy() {
        long now = context.input().nowNanos();
        if (now < dizzyUntilNanos) {
            return;
        }
        dizzyUntilNanos = now + dizzyNanos;
        play(animationDizzy());
    }

    /** 抚摸反应：播放 touch 动画一小段时间。 */
    protected void touch() {
        touchUntilNanos = context.input().nowNanos() + touchNanos;
        play(animationTouch());
    }

    /** 让精灵面向给定的屏幕 X 坐标。 */
    protected void faceTo(double screenX) {
        double centerX = view().x() + view().width() / 2.0;
        view().setFlipX(screenX < centerX);
    }

    /** 让精灵面向鼠标。 */
    protected void facePointer() {
        if (facePointerEnabled) {
            faceTo(input().pointerX());
        }
    }

    /** 立即让窗口移动到屏幕坐标。 */
    protected void moveTo(double x, double y) {
        view().moveTo(x, y);
    }

    /** 显示消息气泡。 */
    protected void showBubble(String text) {
        context.showBubble(text, 3000);
    }

    /** 显示消息气泡。 */
    protected void showBubble(String text, long millis) {
        context.showBubble(text, millis);
    }

    /** 写日志。 */
    protected void log(String message) {
        context.log(message);
    }

    /** 说一句话（默认 3 秒气泡）。 */
    protected void say(String text) {
        showBubble(text, 3000);
    }

    /** 说一句话，指定显示时长。 */
    protected void say(String text, long millis) {
        showBubble(text, millis);
    }

    /** 从若干台词中随机说一句。 */
    protected void sayRandom(String... lines) {
        String line = pick(lines);
        if (line != null) {
            say(line);
        }
    }

    // === 运动 ================================================================

    /** 相对当前位置移动。 */
    protected void moveBy(double deltaX, double deltaY) {
        moveToClamped(view().x() + deltaX, view().y() + deltaY);
    }

    /** 在指定时间内平滑移动到屏幕坐标。 */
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

    /** 以指定像素/秒的速度走到屏幕坐标。 */
    protected void walkTo(double targetX, double targetY, double pixelsPerSecond) {
        double distance = Math.hypot(targetX - view().x(), targetY - view().y());
        double speed = Math.max(1, pixelsPerSecond);
        walkTo(targetX, targetY, (long) Math.max(1, distance / speed * 1000));
    }

    /** 停止行走/跟随/躲避。 */
    protected void stopMoving() {
        moving = false;
        following = false;
        avoiding = false;
    }

    /** 是否正在行走、跟随或躲避。 */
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

    /** 持续跟随鼠标，保持一定距离。 */
    protected void followPointer(double keepDistance, double pixelsPerSecond) {
        moving = false;
        following = true;
        avoiding = false;
        followDistance = Math.max(0, keepDistance);
        followSpeed = Math.max(1, pixelsPerSecond);
    }

    /** 鼠标靠近时躲开。 */
    protected void avoidPointer(double distance) {
        moving = false;
        following = false;
        avoiding = true;
        avoidDistance = Math.max(1, distance);
    }

    /** 面向鼠标。 */
    protected void faceToPointer() {
        faceTo(input().pointerX());
    }

    /** 宠物中心与鼠标的距离。 */
    protected double distanceToPointer() {
        double centerX = view().x() + view().width() / 2.0;
        double centerY = view().y() + view().height() / 2.0;
        return Math.hypot(input().pointerX() - centerX, input().pointerY() - centerY);
    }

    /** 鼠标是否在指定距离内。 */
    protected boolean isNearPointer(double distance) {
        return distanceToPointer() <= distance;
    }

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

    private void moveToClamped(double x, double y) {
        ScreenArea area = screen();
        if (!area.isEmpty()) {
            x = area.clampX(x, view().width());
            y = area.clampY(y, view().height());
        }
        view().moveTo(x, y);
    }

    // === 屏幕与坐标 ==========================================================

    /** 当前屏幕工作区（由主程序缓存，最多每秒刷新一次）。 */
    protected final ScreenArea screen() {
        if (cachedScreen.isEmpty()) {
            ScreenArea area = view().workArea();
            cachedScreen = area == null ? ScreenArea.EMPTY : area;
        }
        return cachedScreen;
    }

    /** 宠物是否贴在工作区边缘。 */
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

    /** 贴到指定屏幕边缘。 */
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

    /** 把宠物限制在当前屏幕工作区内。 */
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

    /** 屏幕坐标转宠物窗口内坐标。 */
    protected double localX(double screenX) {
        return screenX - view().x();
    }

    protected double localY(double screenY) {
        return screenY - view().y();
    }

    protected double pointerLocalX() {
        return localX(input().pointerX());
    }

    protected double pointerLocalY() {
        return localY(input().pointerY());
    }

    /**
     * 点击区域判定。默认整个窗口都是 {@code "body"}；
     * 重写它可以配合 {@link #onHitArea} 实现头部、尾巴等区域。
     */
    protected String hitArea(double localX, double localY) {
        return "body";
    }

    // === 计时 / 冷却 / 随机 ==================================================

    /** 在指定毫秒后执行一次任务（JavaFX 线程）。 */
    protected final TimerHandle after(long millis, Runnable task) {
        long now = context.input().nowNanos();
        TimerTask timer = new TimerTask(task, now + Math.max(1, millis) * 1_000_000L, 0L);
        timers.add(timer);
        return timer.handle;
    }

    /** 每隔指定毫秒执行一次任务（JavaFX 线程）。 */
    protected final TimerHandle every(long millis, Runnable task) {
        long now = context.input().nowNanos();
        long interval = Math.max(1, millis) * 1_000_000L;
        TimerTask timer = new TimerTask(task, now + interval, interval);
        timers.add(timer);
        return timer.handle;
    }

    /** 取消一个定时任务。 */
    protected final void cancel(TimerHandle handle) {
        if (handle != null) {
            handle.cancel();
        }
    }

    /**
     * 尝试使用一个冷却中的能力。
     *
     * @return {@code true} 表示仍在冷却；{@code false} 表示可以使用，并立即开始冷却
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

    /** 冷却是否已经结束。 */
    protected final boolean isReady(String key) {
        Long next = cooldowns.get(key);
        return next == null || context.input().nowNanos() >= next;
    }

    protected final int randomInt(int min, int max) {
        if (max <= min) {
            return min;
        }
        return min + random.nextInt(max - min + 1);
    }

    protected final boolean chance(double probability) {
        if (probability <= 0) {
            return false;
        }
        if (probability >= 1) {
            return true;
        }
        return random.nextDouble() < probability;
    }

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

    // === 环境 / 时间 =========================================================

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

    /** 当前时段。 */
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

    /** 是否处于夜间（22:00–06:00）。 */
    protected final boolean isNight() {
        TimePeriod period = lastTimePeriod == null ? timePeriod() : lastTimePeriod;
        return period == TimePeriod.NIGHT || period == TimePeriod.LATE_NIGHT;
    }

    /** 是否处于深夜（00:00–06:00）。 */
    protected final boolean isLateNight() {
        TimePeriod period = lastTimePeriod == null ? timePeriod() : lastTimePeriod;
        return period == TimePeriod.LATE_NIGHT;
    }

    protected final long nowMillis() {
        return System.currentTimeMillis();
    }

    protected final long todayEpochDay() {
        return LocalDate.now().toEpochDay();
    }

    // === 只读状态 ============================================================

    protected final PetContext context() {
        return requireContext();
    }

    protected final PetView view() {
        return requireContext().view();
    }

    protected final PetConfig config() {
        return requireContext().config();
    }

    protected final PetStorage storage() {
        return requireContext().storage();
    }

    protected final InputSnapshot input() {
        return requireContext().input();
    }

    protected final PetDescriptor descriptor() {
        return requireContext().descriptor();
    }

    public final boolean isPointerInside() {
        return pointerInside;
    }

    /** 鼠标是否正悬停在宠物上。 */
    public final boolean isHovered() {
        return pointerInside;
    }

    /** 距最近一次交互事件过去了多少毫秒。 */
    public final long lastInteractionMillis() {
        return Math.max(0L, (context.input().nowNanos() - lastInteractionNanos) / 1_000_000L);
    }

    /** 距最近一次交互是否已经超过指定冷却。 */
    public final boolean canInteract(long cooldownMillis) {
        return lastInteractionMillis() >= Math.max(0, cooldownMillis);
    }

    /** 用户最近一分钟内是否有输入。 */
    protected final boolean isUserActive() {
        return idleMillis() < 60_000;
    }

    /** 用户是否已经无输入超过指定秒数。 */
    protected final boolean isUserIdle(long seconds) {
        return idleMillis() >= Math.max(0, seconds) * 1000L;
    }

    /** 消费一次“长按/拖拽后抑制点击”的标记。 */
    protected final boolean consumeSuppressedClick() {
        if (suppressNextClick) {
            suppressNextClick = false;
            return true;
        }
        return false;
    }

    public final boolean isDragging() {
        return dragging;
    }

    public final boolean isPressed() {
        return pressed;
    }

    public final boolean isDizzy() {
        return context != null && context.input().nowNanos() < dizzyUntilNanos;
    }

    /** 程序启动以来的全局键盘按下次数。 */
    public final long keyPressCount() {
        return input().keyPressCount();
    }

    /** 程序启动以来的全局鼠标按下次数。 */
    public final long mousePressCount() {
        return input().mousePressCount();
    }

    /** 距上一次任意输入过去的毫秒数。 */
    public final long idleMillis() {
        return input().idleMillis();
    }

    // === 内部实现 ============================================================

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

    private PetContext requireContext() {
        if (context == null) {
            throw new IllegalStateException("宠物尚未加载或已经卸载");
        }
        return context;
    }

    private static long secondsToNanos(double seconds) {
        return (long) (Math.max(0.0, seconds) * 1_000_000_000L);
    }
}
