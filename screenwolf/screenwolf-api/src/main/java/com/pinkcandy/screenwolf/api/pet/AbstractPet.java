package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.entity.DesktopEntity;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.signal.EntitySignal;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.signal.Signals;
import com.pinkcandy.screenwolf.api.util.ShakeDetector;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;

import java.time.LocalTime;

/**
 * 桌宠基类
 *
 * 继承桌面实体基类 DesktopEntity，在通用生命周期之上提供宠物专属能力
 * <p>子类只需覆盖感兴趣的回调，即可获得以下内置能力：
 * <ul>
 * <li>动画状态机：空闲、悬停、拖拽、眩晕、触摸、行走与休息状态的自动切换</li>
 * <li>指针互动：按住主键拖拽窗口、长按与双击识别、快速摇晃触发眩晕</li>
 * <li>自动运动：定时行走、跟随指针与躲避指针，移动范围始终限制在屏幕工作区内</li>
 * <li>物品互动：收到物品激活信号后自动走到物品旁，播放触摸动画并回发使用信号</li>
 * <li>环境感知：时间段切换、屏幕区域变化以及用户空闲与回归的通知</li>
 * </ul>
 * 生命周期方法 onLoad、onTick、onEvent、onUnload 均为 final，扩展时请覆盖对应的 onXxx 钩子；
 * 定时器、冷却、一次性动画、气泡与随机数等工具由 DesktopEntity 提供
 */
public abstract class AbstractPet extends DesktopEntity implements Pet {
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

    // 宠物上下文，由基类保存，这里只保留类型化访问
    // 指针与行为状态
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
    // 拖拽速度估算，用于松手后按速度投掷
    private double dragVelocityX;
    private double dragVelocityY;
    // 上一次拖拽事件的时间与屏幕坐标
    private long lastDragNanos;
    private double lastDragX;
    private double lastDragY;
    // 是否允许快速拖拽后投掷滑动
    private boolean throwable;
    // 投掷滑动摩擦减速度，数值越高滑行距离越短
    private double throwFriction;
    // 拖拽速度折算为投掷初速度的系数
    private double throwFactor;
    // 触发投掷所需的最低初速度
    private double throwMinSpeed;
    // 投掷初速度上限
    private double throwMaxSpeed;
    // 低于该速度时停止滑动
    private double throwStopSpeed;
    // 是否正在投掷滑动
    private boolean sliding;
    // 投掷滑动速度，像素每秒
    private double slideVelocityX;
    private double slideVelocityY;

    // 眩晕状态的结束时刻，纳秒时间戳
    private long dizzyUntilNanos;
    // 触摸反应的结束时刻，纳秒时间戳
    private long touchUntilNanos;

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

    // 是否启用物品互动，来自 behavior.interactItems 配置
    private boolean interactItemsEnabled;
    // 走向物品的速度，单位像素每秒
    private double itemInteractSpeed;
    // 允许走向物品的最远距离，超出后忽略激活信号
    private double itemInteractRange;
    // 同一个物品的使用冷却，单位毫秒
    private long itemCooldownMillis;
    // 到达物品旁后至少保持朝向物品的时长，单位纳秒
    private long itemFacingLingerNanos;
    // 移动中的物品中心与宠物中心距离小于等于该值时立即触发互动，单位像素
    private double itemCatchDistance;
    // 正在前往使用的物品 id，为空表示没有待完成的物品互动
    private String pendingItemId;
    // 等待互动的物品中心横坐标，用于朝向
    private double pendingItemX;
    // 物品互动期间锁定朝向的截止时刻，纳秒时间戳；Long.MAX_VALUE 表示正在前往物品途中
    private long itemFacingUntilNanos;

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
    // 空闲多久后触发 onIdle，单位毫秒，Long.MAX_VALUE 表示永不触发
    private long idleNotifyMillis;
    // 是否已经通知过空闲，避免重复回调
    private boolean idleNotified;
    // 上一次检查环境的纳秒时间戳，用于把检查限制为每秒一次
    private long lastEnvironmentNanos;
    // 上一次记录的时间段
    private TimePeriod lastTimePeriod;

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
     * 获取宠物上下文
     * 把基类上下文收窄为 PetContext
     */
    @Override
    public PetContext context() {
        return (PetContext) requireContext();
    }

    /**
     * 获取宠物视图
     * 返回宠物窗口视图
     */
    @Override
    public PetView view() {
        return context().view();
    }

    /**
     * 获取宠物描述
     * 返回加载时解析的宠物描述
     */
    @Override
    public PetDescriptor descriptor() {
        return context().descriptor();
    }

    /**
     * 获取渲染层
     * 宠物固定位于宠物层
     */
    @Override
    public EntityLayer layer() {
        return EntityLayer.PET;
    }

    /**
     * 读取配置
     * 在基类上下文就绪后调用，初始化行为参数、环境快照并订阅物品信号
     */
    @Override
    protected void onConfigure() {
        PetConfig config = config();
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

        this.interactItemsEnabled = config.getBoolean("behavior.interactItems", true);
        this.itemInteractSpeed = Math.max(12.0, config.getDouble("behavior.itemInteractSpeed", 600.0));
        this.itemInteractRange = Math.max(0.0, config.getDouble("behavior.itemInteractRange", 600.0));
        this.itemCooldownMillis = Math.max(0L, (long) (config.getDouble("behavior.itemCooldownSeconds", 1.5) * 1000));
        this.itemFacingLingerNanos = secondsToNanos(config.getDouble("behavior.itemFacingSeconds", 2.0));
        this.itemCatchDistance = Math.max(0.0, config.getDouble("behavior.itemCatchDistance", 72.0));

        // 投掷行为：默认允许，使用比物品更高的摩擦减速度让宠物滑行更短
        this.throwable = config.getBoolean("behavior.throwable", true);
        this.throwFriction = Math.max(1.0, config.getDouble("behavior.throwFriction", 4200.0));
        this.throwFactor = Math.max(0.0, config.getDouble("behavior.throwFactor", 0.9));
        this.throwMinSpeed = Math.max(0.0, config.getDouble("behavior.throwMinSpeed", 220.0));
        this.throwMaxSpeed = Math.max(0.0, config.getDouble("behavior.throwMaxSpeed", 1700.0));
        this.throwStopSpeed = Math.max(0.0, config.getDouble("behavior.throwStopSpeed", 60.0));

        long now = input().nowNanos();
        this.lastEnvironmentNanos = now;
        ScreenArea initialScreen = view().workArea();
        this.cachedScreen = initialScreen == null ? ScreenArea.EMPTY : initialScreen;
        this.lastTimePeriod = timePeriod();

        // 订阅物品信号，订阅会在卸载时由基类统一清理
        if (interactItemsEnabled) {
            SignalBus bus = signals();
            bus.subscribe(Signals.ITEM_ACTIVATED, this::onItemActivatedSignal);
            bus.subscribe(Signals.ITEM_LANDED, this::onItemActivatedSignal);
            bus.subscribe(Signals.ITEM_MOVING, this::onItemMovingSignal);
            bus.subscribe(Signals.ITEM_GRABBED, this::onItemGrabbedSignal);
            bus.subscribe(Signals.ITEM_REMOVED, this::onItemRemovedSignal);
        }
    }

    /**
     * 宠物加载入口
     * 由具体实体接口声明，转交桌面实体基类的 load 统一处理
     */
    @Override
    public final void onLoad(PetContext context) {
        load(context);
    }

    /**
     * 每帧心跳入口
     * 由具体实体接口声明，转交桌面实体基类的 tick 统一处理
     */
    @Override
    public final void onTick(long deltaNanos) {
        tick(deltaNanos);
    }

    /**
     * 每帧处理
     * 依次驱动输入轮询、自动转向、移动、环境检查与动画刷新，最后交给 onTickPet
     */
    @Override
    protected void onTickEntity(long deltaNanos, long now) {
        pollGlobalInput(now);
        updateFacing(now);
        updateMotion(now, deltaNanos);
        updateEnvironment(now);
        updateAnimation(now);
        onTickPet(deltaNanos);
    }

    /**
     * 事件分发入口
     * 由具体实体接口声明，转交桌面实体基类的 event 统一处理
     */
    @Override
    public final void onEvent(PetEvent event) {
        event(event);
    }

    /**
     * 处理事件
     * 按事件类型调用对应回调，最后调用 onAnyEvent
     */
    @Override
    protected void onEventEntity(PetEvent event) {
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
     * 宠物卸载入口
     * 由具体实体接口声明，转交桌面实体基类的 unload 统一处理
     */
    @Override
    public final void onUnload() {
        unload();
    }

    /**
     * 卸载前处理
     * 清除未完成的物品互动，再调用 onUnloadPet
     */
    @Override
    protected void onUnloadEntity() {
        pendingItemId = null;
        itemFacingUntilNanos = 0L;
        stopSliding();
        onUnloadPet();
    }

    /**
     * 处理信号
     * 先处理内置物品互动信号，再交给 onSignal 钩子
     */
    @Override
    protected void onSignalEntity(Signal signal) {
        handleInteractionSignal(signal);
        onSignal(signal);
    }

    /**
     * 响应信号
     * 子类覆盖以处理订阅到的信号
     */
    @Override
    protected void onSignal(Signal signal) {
    }

    /**
     * 初始化
     * 在上下文与行为参数就绪后、首次 onReady 之前调用
     */
    @Override
    protected void onInit() {
    }

    /**
     * 响应就绪
     * 在 onInit 之后、首次动画刷新之前调用，适合播放开场动画
     */
    @Override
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
        if (!isFacingLocked(input().nowNanos())) {
            faceTo(event.x());
        }
        play(animationFocus());
    }

    /**
     * 处理指针离开
     * 清除悬停标记并立即刷新动画
     */
    protected void onPointerExited(PetEvent.PointerExited event) {
        pointerInside = false;
        updateAnimation(input().nowNanos());
    }

    /**
     * 处理指针移动
     * 未处于拖拽时转向，并检测悬停抖动以触发眩晕
     */
    protected void onPointerMoved(PetEvent.PointerMoved event) {
        // 自行移动或正在与物品互动时保持当前朝向，不跟随鼠标翻转
        if (!dragging && !isFacingLocked(input().nowNanos())) {
            faceTo(event.x());
        }
        if (hoverShake.accept(event.x(), input().nowNanos())) {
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
        long now = input().nowNanos();
        pressed = true;
        dragging = true;
        pendingItemId = null;
        itemFacingUntilNanos = 0L;
        stopMoving();
        grabOffsetX = event.x() - view().x();
        grabOffsetY = event.y() - view().y();
        dragShake.reset();
        pressStartNanos = now;
        pressStartX = event.x();
        pressStartY = event.y();
        // 重置拖拽速度，准备在松手时估算投掷速度
        dragVelocityX = 0.0;
        dragVelocityY = 0.0;
        lastDragNanos = now;
        lastDragX = event.x();
        lastDragY = event.y();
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
        long now = input().nowNanos();
        long held = pressStartNanos == 0L ? 0L : now - pressStartNanos;
        boolean longPress = pressed && !pressMoved && held >= longPressMillis;
        double releaseVelocityX = dragVelocityX;
        double releaseVelocityY = dragVelocityY;
        // 按住不动一段时间后松开不携带投掷速度
        if (now - lastDragNanos > 180_000_000L) {
            releaseVelocityX = 0.0;
            releaseVelocityY = 0.0;
        }
        pressed = false;
        dragging = false;
        pressStartNanos = 0L;
        dragVelocityX = 0.0;
        dragVelocityY = 0.0;
        if (longPress) {
            suppressNextClick = true;
            onLongPress(event, held);
        } else if (pressMoved) {
            suppressNextClick = true;
        }
        onDragEnded(event);
        // 快速拖拽后松手，按估算速度进入投掷滑动
        if (pressMoved) {
            startThrow(releaseVelocityX, releaseVelocityY);
        }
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
        // 用指数平滑估算拖拽速度，松手时作为投掷初速度
        long now = input().nowNanos();
        double dt = (now - lastDragNanos) / 1_000_000_000.0;
        if (dt > 0.0005 && dt < 0.5) {
            double instantX = (event.x() - lastDragX) / dt;
            double instantY = (event.y() - lastDragY) / dt;
            dragVelocityX = dragVelocityX * 0.35 + instantX * 0.65;
            dragVelocityY = dragVelocityY * 0.35 + instantY * 0.65;
        } else if (dt >= 0.5) {
            dragVelocityX = 0.0;
            dragVelocityY = 0.0;
        }
        lastDragNanos = now;
        lastDragX = event.x();
        lastDragY = event.y();
        if (!pressMoved && Math.hypot(event.x() - pressStartX, event.y() - pressStartY) > 5) {
            pressMoved = true;
        }
        view().moveTo(event.x() - grabOffsetX, event.y() - grabOffsetY);
        if (dragShake.accept(event.x(), input().nowNanos())) {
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
    @Override
    protected String desiredAnimation(long nowNanos) {
        if (oneShotActive(nowNanos)) {
            return oneShotName();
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
     * 进入眩晕
     * 设置眩晕结束时刻并立即切换动画，已在眩晕中则忽略
     */
    protected void enterDizzy() {
        long now = input().nowNanos();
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
        touchUntilNanos = input().nowNanos() + touchNanos;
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
        if (facePointerEnabled && !isFacingLocked(input().nowNanos())) {
            faceTo(input().pointerX());
        }
    }

    /**
     * 判断朝向是否被锁定
     * 宠物自行移动、正在前往物品或正在使用物品时，朝向由移动与互动逻辑决定，不跟随鼠标翻转
     */
    protected final boolean isFacingLocked(long nowNanos) {
        return isMoving() || pendingItemId != null || nowNanos < itemFacingUntilNanos;
    }

    /**
     * 移动窗口
     * 直接移动到指定屏幕坐标，不做边界约束
     */
    protected void moveTo(double x, double y) {
        view().moveTo(x, y);
    }

    /**
     * 相对移动
     * 在当前位置基础上偏移，结果会被约束在屏幕工作区内
     */
    protected void moveBy(double deltaX, double deltaY) {
        moveToClamped(view().x() + deltaX, view().y() + deltaY);
    }

    /**
     * 开始投掷滑动
     * 按松手时的拖拽速度与配置的折算系数计算初速度，速度不足时不滑动
     */
    private boolean startThrow(double velocityX, double velocityY) {
        if (!throwable) {
            return false;
        }
        double rawSpeed = Math.hypot(velocityX, velocityY);
        if (rawSpeed <= 0.0) {
            return false;
        }
        double speed = rawSpeed * throwFactor;
        if (speed < throwMinSpeed) {
            return false;
        }
        speed = Math.min(speed, throwMaxSpeed);
        slideVelocityX = velocityX / rawSpeed * speed;
        slideVelocityY = velocityY / rawSpeed * speed;
        sliding = true;
        return true;
    }

    /**
     * 停止投掷滑动
     * 清除滑动标记与速度
     */
    private void stopSliding() {
        sliding = false;
        slideVelocityX = 0.0;
        slideVelocityY = 0.0;
    }

    /**
     * 定时行走
     * 在指定时长内线性走向目标点，时长不大于零时直接瞬移，终点被约束在屏幕工作区内
     */
    protected void walkTo(double targetX, double targetY, long durationMillis) {
        stopSliding();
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
        moveStartNanos = input().nowNanos();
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
        stopSliding();
    }

    /**
     * 判断是否移动
     * 跟随与躲避只在尚未到位时才算移动
     */
    protected boolean isMoving() {
        if (sliding || moving) {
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
        stopSliding();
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
        stopSliding();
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
        if (sliding) {
            updateSlide(deltaNanos);
            return;
        }
        double deltaSeconds = Math.max(0L, deltaNanos) / 1_000_000_000.0;
        if (moving) {
            double progress = (now - moveStartNanos) / (double) Math.max(1L, moveDurationNanos);
            if (progress >= 1) {
                moveToClamped(moveTargetX, moveTargetY);
                moving = false;
                finishItemInteraction(now);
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
     * 推进投掷滑动
     * 以高摩擦减速度逐帧移动窗口，位置受屏幕范围约束，速度耗尽后停止
     */
    private void updateSlide(long deltaNanos) {
        double speed = Math.hypot(slideVelocityX, slideVelocityY);
        if (speed <= throwStopSpeed) {
            stopSliding();
            return;
        }
        if (deltaNanos <= 0L) {
            return;
        }
        double dt = Math.min(0.05, deltaNanos / 1_000_000_000.0);
        double remainingDistance = speed * speed / (2.0 * throwFriction);
        double distance = Math.min(speed * dt, remainingDistance);
        double nextX = view().x() + slideVelocityX / speed * distance;
        double nextY = view().y() + slideVelocityY / speed * distance;
        moveToClamped(nextX, nextY);
        double nextSpeed = speed - throwFriction * dt;
        if (distance >= remainingDistance - 1e-6 || nextSpeed <= throwStopSpeed) {
            stopSliding();
            return;
        }
        double ratio = nextSpeed / speed;
        slideVelocityX *= ratio;
        slideVelocityY *= ratio;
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
        return isLoaded() && input().nowNanos() < dizzyUntilNanos;
    }

    /**
     * 获取按键累计次数
     * 读取实体累计的按键次数，可从存档恢复并继续增长
     */
    public final long keyPressCount() {
        return input().keyPressCount();
    }

    /**
     * 获取鼠标累计次数
     * 读取实体累计的鼠标次数，可从存档恢复并继续增长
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
        InputSnapshot input = input();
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
        // 自行移动或正在与物品互动时朝向由移动与互动逻辑决定，不被鼠标位置覆盖
        if (!facePointerEnabled || dragging || isFacingLocked(now)) {
            return;
        }
        if (now - lastFacingNanos < facingIntervalNanos) {
            return;
        }
        lastFacingNanos = now;
        faceTo(input().pointerX());
    }

    /**
     * 秒换算成纳秒
     * 把秒数换算成纳秒，负数按零处理
     */
    private static long secondsToNanos(double seconds) {
        return (long) (Math.max(0.0, seconds) * 1_000_000_000L);
    }

    /**
     * 分发物品互动信号
     * 物品被点击激活或被抛出后停稳时都尝试靠近互动，物品移除时取消未完成的互动，
     * 其余信号留给 onSignal 钩子
     */
    private void handleInteractionSignal(Signal signal) {
        if (!interactItemsEnabled || signal == null) {
            return;
        }
        if (Signals.ITEM_ACTIVATED.equals(signal.name()) || Signals.ITEM_LANDED.equals(signal.name())) {
            onItemActivatedSignal(signal);
        } else if (Signals.ITEM_MOVING.equals(signal.name())) {
            onItemMovingSignal(signal);
        } else if (Signals.ITEM_GRABBED.equals(signal.name())) {
            onItemGrabbedSignal(signal);
        } else if (Signals.ITEM_REMOVED.equals(signal.name())) {
            onItemRemovedSignal(signal);
        }
    }

    /**
     * 处理移动中的物品信号
     * 进入可互动范围的宠物会朝物品当前位置移动；物品靠近到捕捉距离内时立即触发互动
     */
    private void onItemMovingSignal(Signal signal) {
        if (!interactItemsEnabled || !(signal.payload() instanceof EntitySignal item)) {
            return;
        }
        if (!"item".equals(item.kind()) || item.entityId().equals(id())) {
            return;
        }
        if (dragging || isDizzy()) {
            return;
        }
        // 冷却中或刚被玩家抓取过的物品不响应
        if (!isReady("item-use:" + item.entityId())) {
            return;
        }
        double petCenterX = view().x() + view().width() / 2.0;
        double petCenterY = view().y() + view().height() / 2.0;
        double distance = Math.hypot(item.centerX() - petCenterX, item.centerY() - petCenterY);
        if (distance > itemInteractRange) {
            // 物品飞出可互动范围后放弃正在进行的追赶
            if (item.entityId().equals(pendingItemId)) {
                pendingItemId = null;
                itemFacingUntilNanos = 0L;
                stopMoving();
            }
            return;
        }
        if (distance <= itemCatchDistance) {
            catchMovingItem(item);
        } else {
            startItemInteraction(item);
        }
    }

    /**
     * 立即与移动中的物品互动
     * 物品靠近到捕捉距离内时停止移动，朝向物品并播放触摸动画，同时向物品发送使用信号
     */
    private void catchMovingItem(EntitySignal item) {
        long now = input().nowNanos();
        String itemId = item.entityId();
        if (cooldown("item-use:" + itemId, itemCooldownMillis)) {
            return;
        }
        pendingItemId = null;
        stopMoving();
        faceTo(item.centerX());
        touch();
        itemFacingUntilNanos = Math.max(touchUntilNanos, now + itemFacingLingerNanos);
        sendItemUsed(itemId);
    }

    /**
     * 处理物品被点击或拖拽的信号
     * 宠物正在前往该物品时，玩家按下物品即停止靠近，并暂时忽略该物品随后的激活与落点信号，
     * 避免松手后的点击或投掷又让宠物立刻重新靠近
     */
    private void onItemGrabbedSignal(Signal signal) {
        if (pendingItemId == null
            || !(signal.payload() instanceof EntitySignal item)
            || !"item".equals(item.kind())
            || !pendingItemId.equals(item.entityId())) {
            return;
        }
        String itemId = pendingItemId;
        pendingItemId = null;
        itemFacingUntilNanos = 0L;
        stopMoving();
        cooldown("item-use:" + itemId, Math.max(1000L, itemCooldownMillis));
    }

    /**
     * 处理物品激活或落点信号
     * 收到物品被点击激活、被抛出后停稳的广播后，如果物品在可互动距离内就准备走向它
     */
    private void onItemActivatedSignal(Signal signal) {
        if (!interactItemsEnabled || !(signal.payload() instanceof EntitySignal item)) {
            return;
        }
        if (!"item".equals(item.kind()) || item.entityId().equals(id())) {
            return;
        }
        if (dragging || isDizzy()) {
            return;
        }
        // 拖拽、眩晕或正在等待该物品冷却时忽略重复激活
        if (!isReady("item-use:" + item.entityId())) {
            return;
        }
        startItemInteraction(item);
    }

    /**
     * 处理物品移除信号
     * 正在前往的物品被移除时取消行走
     */
    private void onItemRemovedSignal(Signal signal) {
        if (pendingItemId != null
            && signal.payload() instanceof EntitySignal item
            && pendingItemId.equals(item.entityId())) {
            pendingItemId = null;
            itemFacingUntilNanos = 0L;
            stopMoving();
        }
    }

    /**
     * 开始走向物品
     * 目标位置让宠物中心对准物品中心、脚底对齐物品底边，距离过远时忽略
     */
    private void startItemInteraction(EntitySignal item) {
        double petCenterX = view().x() + view().width() / 2.0;
        double petCenterY = view().y() + view().height() / 2.0;
        double distance = Math.hypot(item.centerX() - petCenterX, item.centerY() - petCenterY);
        if (distance > itemInteractRange) {
            return;
        }
        double targetX = item.centerX() - view().width() / 2.0;
        double targetY = item.bottom() - view().height();
        pendingItemId = item.entityId();
        pendingItemX = item.centerX();
        // 从出发到互动结束都锁定朝向，途中和停留时都不被鼠标位置翻转
        itemFacingUntilNanos = Long.MAX_VALUE;
        faceTo(pendingItemX);
        walkTo(targetX, targetY, itemInteractSpeed);
    }

    /**
     * 完成物品互动
     * 走到物品旁后清除待办，进入使用冷却，播放触摸反应并向物品定向发送使用信号
     */
    private void finishItemInteraction(long now) {
        String itemId = pendingItemId;
        pendingItemId = null;
        if (itemId == null) {
            itemFacingUntilNanos = 0L;
            return;
        }
        if (cooldown("item-use:" + itemId, itemCooldownMillis)) {
            itemFacingUntilNanos = 0L;
            return;
        }
        // 到达物品旁后保持移动时面向物品的朝向，直到触摸动画与设定的停留时间结束
        touch();
        itemFacingUntilNanos = Math.max(touchUntilNanos, now + itemFacingLingerNanos);
        sendItemUsed(itemId);
    }

    /**
     * 发送使用物品信号
     * 向物品定向发送包含宠物当前位置的 item.used 信号，并调用互动回调记录日志
     */
    private void sendItemUsed(String itemId) {
        EntitySignal self = new EntitySignal(
            id(),
            "pet",
            "used",
            view().x(),
            view().y(),
            view().width(),
            view().height()
        );
        signals().sendTo(itemId, Signals.ITEM_USED, self);
        onItemInteracted(itemId);
        log("与物品互动：" + itemId);
    }

    /**
     * 响应物品互动
     * 宠物走到物品旁并发出使用信号后调用，子类可覆盖以播放额外动画或说话
     */
    protected void onItemInteracted(String itemId) {
    }
}
