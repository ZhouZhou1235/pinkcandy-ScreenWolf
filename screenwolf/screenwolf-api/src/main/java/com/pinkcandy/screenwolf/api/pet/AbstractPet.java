package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.util.ShakeDetector;
import com.pinkcandy.screenwolf.api.view.PetView;

import java.util.Objects;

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
        double amplitude = config.getDouble("behavior.shakeAmplitude", 48);
        int reversals = config.getInt("behavior.shakeReversals", 3);
        long windowMillis = config.getInt("behavior.shakeWindowMillis", 600);
        this.dragShake = new ShakeDetector(amplitude, reversals, windowMillis);
        this.hoverShake = new ShakeDetector(Math.max(16, amplitude * 0.75), reversals, windowMillis);

        onInit();
        onReady();
        updateAnimation(context.input().nowNanos());
    }

    @Override
    public final void onTick(long deltaNanos) {
        long now = context.input().nowNanos();
        pollGlobalInput(now);
        updateFacing(now);
        updateAnimation(now);
        onTickPet(deltaNanos);
    }

    @Override
    public final void onEvent(PetEvent event) {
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
        grabOffsetX = event.x() - view().x();
        grabOffsetY = event.y() - view().y();
        dragShake.reset();
        play(animationDrag());
    }

    /** 左键松开：结束拖拽。 */
    protected void onReleased(PetEvent.Released event) {
        if (event.button() == PetEvent.Button.PRIMARY) {
            pressed = false;
            dragging = false;
            updateAnimation(context.input().nowNanos());
        }
    }

    /** 拖拽中：窗口跟随鼠标，并检测摇晃。 */
    protected void onDragged(PetEvent.Dragged event) {
        if (!pressed) {
            return;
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

    /** 点击：抚摸一下；双击额外触发 {@link #onDoubleClick}。 */
    protected void onClicked(PetEvent.Clicked event) {
        touch();
        if (event.clickCount() >= 2) {
            onDoubleClick(event);
        }
    }

    /** 双击钩子，默认不做任何事。 */
    protected void onDoubleClick(PetEvent.Clicked event) {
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
        String resolved = resolveAnimationName(animation);
        if (resolved == null) {
            return;
        }
        oneShotAnimation = resolved;
        oneShotUntilNanos = context.input().nowNanos() + Math.max(1, millis) * 1_000_000L;
        play(resolved);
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
