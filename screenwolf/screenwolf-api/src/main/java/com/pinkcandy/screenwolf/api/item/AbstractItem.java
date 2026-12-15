package com.pinkcandy.screenwolf.api.item;

import com.pinkcandy.screenwolf.api.entity.DesktopEntity;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.signal.EntitySignal;
import com.pinkcandy.screenwolf.api.signal.Signal;
import com.pinkcandy.screenwolf.api.view.ItemView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;

/**
 * 物品基类
 *
 * <p>提供拖拽、投掷滑动、悬停按下动画与通用回调钩子，不包含宠物互动规则。</p>
 */
public abstract class AbstractItem extends DesktopEntity implements Item {

    // 指针是否位于物品窗口内
    private boolean pointerInside;
    // 主键是否处于按下状态
    private boolean pressed;
    // 按下点相对窗口左上角的水平偏移，拖拽时用来保持抓取位置
    private double grabOffsetX;
    // 按下点相对窗口左上角的垂直偏移
    private double grabOffsetY;
    // 按下点的屏幕横坐标，用于判断是否发生拖拽
    private double pressStartX;
    // 按下点的屏幕纵坐标
    private double pressStartY;
    // 本次按下后指针是否移动超过阈值，移动过则不算点击
    private boolean pressMoved;
    // 是否屏蔽紧接着的一次点击，拖拽后置位
    private boolean suppressNextClick;
    // 是否可投掷，来自 item.throwable 配置
    private boolean throwable;
    // 投掷后的摩擦减速度，单位像素每二次方秒
    private double throwFriction;
    // 松手速度折算系数，来自 item.throwFactor 配置
    private double throwFactor;
    // 触发投掷的最小松手速度，单位像素每秒
    private double throwMinSpeed;
    // 投掷速度上限，单位像素每秒
    private double throwMaxSpeed;
    // 滑动停止的速度阈值，单位像素每秒
    private double throwStopSpeed;
    // 是否正在滑动
    private boolean sliding;
    // 当前滑动速度的横向分量，单位像素每秒
    private double slideVelocityX;
    // 当前滑动速度的纵向分量，单位像素每秒
    private double slideVelocityY;
    // 拖拽速度估算的横向分量，单位像素每秒
    private double dragVelocityX;
    // 拖拽速度估算的纵向分量，单位像素每秒
    private double dragVelocityY;
    // 上一次拖拽事件的纳秒时间戳
    private long lastDragNanos;
    // 上一次拖拽事件的屏幕横坐标
    private double lastDragX;
    // 上一次拖拽事件的屏幕纵坐标
    private double lastDragY;

    /**
     * 获取物品上下文
     * 把基类上下文收窄为 ItemContext
     */
    @Override
    public ItemContext context() {
        return (ItemContext) requireContext();
    }

    /**
     * 获取物品视图
     * 返回物品窗口视图
     */
    @Override
    public ItemView view() {
        return context().view();
    }

    /**
     * 获取物品描述
     * 返回加载时解析的物品描述
     */
    @Override
    public ItemDescriptor descriptor() {
        return context().descriptor();
    }

    /**
     * 获取渲染层
     * 返回描述中声明的背景层或覆盖层
     */
    @Override
    public EntityLayer layer() {
        return descriptor().layer();
    }

    /**
     * 读取配置
     * 初始化投掷相关参数
     */
    @Override
    protected void onConfigure() {
        this.throwable = config().getBoolean("item.throwable", false);
        this.throwFriction = Math.max(100.0, config().getDouble("item.throwFriction", 1800.0));
        this.throwFactor = clamp(config().getDouble("item.throwFactor", 0.9), 0.0, 2.0);
        this.throwMinSpeed = Math.max(0.0, config().getDouble("item.throwMinSpeed", 220.0));
        this.throwMaxSpeed = Math.max(this.throwMinSpeed, config().getDouble("item.throwMaxSpeed", 1700.0));
        this.throwStopSpeed = Math.max(1.0, config().getDouble("item.throwStopSpeed", 60.0));
    }

    /**
     * 物品加载入口
     * 等价于桌面实体基类的 load
     */
    @Override
    public final void onLoad(ItemContext context) {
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
     * 每帧按状态机刷新一次动画
     */
    @Override
    protected void onTickEntity(long deltaNanos, long now) {
        updateSlide(deltaNanos, now);
        updateAnimation(now);
        onTickItem(deltaNanos);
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
     * 所有物品都响应主键按下、拖拽与松开以支持摆放；悬停与点击激活只对可交互物品生效。
     * 物品不会随鼠标位置翻转朝向
     */
    @Override
    protected void onEventEntity(PetEvent event) {
        boolean interactive = descriptor().interactive();
        switch (event) {
            case @SuppressWarnings("unused") PetEvent.PointerEntered e -> {
                if (interactive) {
                    pointerInside = true;
                    updateAnimation(input().nowNanos());
                }
            }
            case @SuppressWarnings("unused") PetEvent.PointerExited e -> {
                pointerInside = false;
                updateAnimation(input().nowNanos());
            }
            case @SuppressWarnings("unused") PetEvent.PointerMoved e -> {
                // 物品不跟随鼠标翻转
            }
            case PetEvent.Pressed e -> {
                if (e.button() == PetEvent.Button.PRIMARY) {
                    pressed = true;
                    // 抓住正在滑动的物品会中断滑动
                    sliding = false;
                    slideVelocityX = 0.0;
                    slideVelocityY = 0.0;
                    dragVelocityX = 0.0;
                    dragVelocityY = 0.0;
                    lastDragNanos = input().nowNanos();
                    lastDragX = e.x();
                    lastDragY = e.y();
                    grabOffsetX = e.x() - view().x();
                    grabOffsetY = e.y() - view().y();
                    pressStartX = e.x();
                    pressStartY = e.y();
                    pressMoved = false;
                    suppressNextClick = false;
                    onItemDragStarted(e);
                    updateAnimation(input().nowNanos());
                }
            }
            case PetEvent.Released e -> {
                if (e.button() == PetEvent.Button.PRIMARY) {
                    long now = input().nowNanos();
                    boolean dragged = pressMoved;
                    double releaseVelocityX = dragVelocityX;
                    double releaseVelocityY = dragVelocityY;
                    // 按住不动一段时间再松开不应带出速度
                    if (now - lastDragNanos > 180_000_000L) {
                        releaseVelocityX = 0.0;
                        releaseVelocityY = 0.0;
                    }
                    pressed = false;
                    dragVelocityX = 0.0;
                    dragVelocityY = 0.0;
                    if (dragged) {
                        suppressNextClick = true;
                        boolean launched = throwable && startThrow(releaseVelocityX, releaseVelocityY);
                        // 可投掷物品被拖动但没有达到投掷速度时，原地落下同样触发落点回调
                        if (throwable && !launched) {
                            onItemLanded();
                        }
                    }
                    updateAnimation(now);
                    onItemDragEnded(e, dragged);
                }
            }
            case PetEvent.Dragged e -> {
                if (!pressed) {
                    return;
                }
                long now = input().nowNanos();
                double dt = (now - lastDragNanos) / 1_000_000_000.0;
                if (dt > 0.0005 && dt < 0.5) {
                    // 用指数平滑估算拖拽速度，松手时作为投掷初速度
                    double instantX = (e.x() - lastDragX) / dt;
                    double instantY = (e.y() - lastDragY) / dt;
                    dragVelocityX = dragVelocityX * 0.35 + instantX * 0.65;
                    dragVelocityY = dragVelocityY * 0.35 + instantY * 0.65;
                } else if (dt >= 0.5) {
                    dragVelocityX = 0.0;
                    dragVelocityY = 0.0;
                }
                lastDragNanos = now;
                lastDragX = e.x();
                lastDragY = e.y();
                if (!pressMoved && Math.hypot(e.x() - pressStartX, e.y() - pressStartY) > 5) {
                    pressMoved = true;
                }
                // 保持按下时的抓取位置，让窗口跟随指针
                view().moveTo(e.x() - grabOffsetX, e.y() - grabOffsetY);
            }
            case PetEvent.Clicked e -> {
                if (e.button() != PetEvent.Button.PRIMARY) {
                    return;
                }
                if (consumeSuppressedClick()) {
                    return;
                }
                if (interactive) {
                    onItemClicked(e);
                }
            }
            default -> {
            }
        }
        onAnyItemEvent(event);
    }

    /**
     * 消费屏蔽点击标记
     * 拖拽结束后紧跟的点击应被忽略，命中时返回真并清除标记
     */
    private boolean consumeSuppressedClick() {
        if (suppressNextClick) {
            suppressNextClick = false;
            return true;
        }
        return false;
    }

    /**
     * 开始投掷
     * 按松手速度与配置的折算系数计算初速度，方向与拖动方向一致；速度不足时不投掷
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
     * 推进投掷滑动
     * 按摩擦减速度逐帧移动窗口；碰到当前屏幕工作区的边缘时按对应轴反弹并继续滑动，
     * 速度耗尽后停稳并调用落点钩子
     */
    private void updateSlide(long deltaNanos, long now) {
        if (!sliding) {
            return;
        }
        double speed = Math.hypot(slideVelocityX, slideVelocityY);
        if (speed <= throwStopSpeed) {
            finishSlide();
            return;
        }
        if (deltaNanos <= 0L) {
            return;
        }
        double dt = Math.min(0.05, deltaNanos / 1_000_000_000.0);
        // 按当前速度匀减速到停止还能滑行的总距离
        double remainingDistance = speed * speed / (2.0 * throwFriction);
        double distance = Math.min(speed * dt, remainingDistance);
        double nextX = view().x() + slideVelocityX / speed * distance;
        double nextY = view().y() + slideVelocityY / speed * distance;
        ScreenArea area = view().workArea();
        if (area != null && !area.isEmpty()) {
            double minX = area.x();
            double maxX = Math.max(minX, area.maxX() - view().width());
            double minY = area.y();
            double maxY = Math.max(minY, area.maxY() - view().height());
            // 左右边缘：横向速度反向；上下边缘：纵向速度反向
            if (nextX < minX) {
                nextX = minX;
                slideVelocityX = Math.abs(slideVelocityX);
            } else if (nextX > maxX) {
                nextX = maxX;
                slideVelocityX = -Math.abs(slideVelocityX);
            }
            if (nextY < minY) {
                nextY = minY;
                slideVelocityY = Math.abs(slideVelocityY);
            } else if (nextY > maxY) {
                nextY = maxY;
                slideVelocityY = -Math.abs(slideVelocityY);
            }
        }
        view().moveTo(nextX, nextY);
        double nextSpeed = speed - throwFriction * dt;
        if (distance >= remainingDistance - 1e-6 || nextSpeed <= throwStopSpeed) {
            finishSlide();
            return;
        }
        double ratio = nextSpeed / speed;
        slideVelocityX *= ratio;
        slideVelocityY *= ratio;
    }

    /**
     * 结束滑动
     * 清除速度并调用落点钩子
     */
    private void finishSlide() {
        if (!sliding) {
            return;
        }
        sliding = false;
        slideVelocityX = 0.0;
        slideVelocityY = 0.0;
        onItemLanded();
    }

    /**
     * 判断是否正在投掷滑动
     * 供子类在每帧回调中判断是否需要执行滑动相关的玩法
     */
    protected final boolean isSliding() {
        return sliding;
    }

    /**
     * 限制取值范围
     * 把数值限制在闭区间内
     */
    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 处理拖拽开始
     * 主键按下时立即调用，子类可覆盖以记录状态
     */
    protected void onItemDragStarted(PetEvent.Pressed event) {
    }

    /**
     * 处理拖拽结束
     * 主键抬起时调用，dragged 表示本次按下后是否真的移动过窗口
     */
    protected void onItemDragEnded(PetEvent.Released event, boolean dragged) {
    }

    /**
     * 物品卸载入口
     * 由具体实体接口声明，转交桌面实体基类的 unload 统一处理
     */
    @Override
    public final void onUnload() {
        unload();
    }

    /**
     * 卸载前处理
     * 调用 onUnloadItem 钩子
     */
    @Override
    protected void onUnloadEntity() {
        onUnloadItem();
    }

    /**
     * 推导目标动画
     * 优先级：按下或拖拽动画、悬停动画、待机动画
     */
    @Override
    protected String desiredAnimation(long nowNanos) {
        if (pressed) {
            return animationPress();
        }
        if (pointerInside && descriptor().interactive()) {
            return animationHover();
        }
        return animationIdle();
    }

    /**
     * 读取悬停动画名
     * 取自 animation.hover 配置，缺省时回退到默认动画
     */
    protected String animationHover() {
        return firstAvailable(
            config().get("animation.hover", "hover"),
            descriptor().defaultAnimation()
        );
    }

    /**
     * 读取按下动画名
     * 取自 animation.press 配置，缺省时依次回退到 press、默认动画
     */
    protected String animationPress() {
        return firstAvailable(
            config().get("animation.press", "press"),
            "press",
            descriptor().defaultAnimation()
        );
    }

    /**
     * 读取使用动画名
     * 取自 animation.use 配置，缺省时依次回退到 use、happy、默认动画
     */
    protected String animationUse() {
        return firstAvailable(
            config().get("animation.use", "use"),
            "use",
            "happy",
            descriptor().defaultAnimation()
        );
    }

    /**
     * 处理主键点击
     * 可交互物品被点击时调用，默认空实现，具体物品可覆盖以实现自己的激活玩法
     */
    protected void onItemClicked(PetEvent.Clicked event) {
    }

    /**
     * 处理落点
     * 可投掷物品原地落下或投掷滑动停稳后调用，默认空实现，具体物品可覆盖以广播自己的落点信号
     */
    protected void onItemLanded() {
    }

    /**
     * 停止投掷滑动
     * 清除滑动标记与速度，供子类在物品被接住或拾起时调用
     */
    protected final void stopSliding() {
        sliding = false;
        slideVelocityX = 0.0;
        slideVelocityY = 0.0;
    }

    /**
     * 构造自身信号载荷
     * 用当前窗口位置与尺寸生成 EntitySignal
     */
    protected final EntitySignal selfSignal(String action) {
        return new EntitySignal(
            id(),
            "item",
            action,
            view().x(),
            view().y(),
            view().width(),
            view().height()
        );
    }

    /**
     * 每帧回调
     * 在每帧末尾调用，参数为距上一帧的纳秒间隔
     */
    protected void onTickItem(long deltaNanos) {
    }

    /**
     * 处理任意事件
     * 指针与按键事件分发结束后调用
     */
    protected void onAnyItemEvent(PetEvent event) {
    }

    /**
     * 响应信号
     * 子类覆盖以处理订阅到的信号
     */
    @Override
    protected void onSignal(Signal signal) {
    }

    /**
     * 卸载前处理
     * 在定时器与上下文清理之前执行，子类可覆盖
     */
    protected void onUnloadItem() {
    }
}
