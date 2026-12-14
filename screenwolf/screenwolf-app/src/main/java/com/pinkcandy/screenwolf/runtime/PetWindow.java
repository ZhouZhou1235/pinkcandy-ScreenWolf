package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;
import com.pinkcandy.screenwolf.loader.LoadedPet;

import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 宠物窗口
 *
 * <p>一只宠物的透明无边框窗口与帧动画渲染，只负责显示和输入转发；行为逻辑在
 * {@code screenwolf-api} 与宠物自己的代码里。</p>
 *
 * <p>舞台使用 {@link StageStyle#TRANSPARENT}，场景整体透明，鼠标事件由根容器统一
 * 接收后翻译成 {@link PetEvent}。像素画一律最近邻采样；置顶状态在窗口显示后必须再
 * 写一次，否则部分平台会丢掉。</p>
 */
public final class PetWindow implements PetView, AutoCloseable {
    // 是否打印输入与移动调试日志，由 -Dscreenwolf.debug.input 开关
    private static final boolean DEBUG_INPUT = Boolean.getBoolean("screenwolf.debug.input");

    // 已加载的宠物，提供描述、帧数据与 id
    private final LoadedPet pet;
    // 全局输入统计，窗口内按键与点击作兜底计入；允许为 null
    private final GlobalInput globalInput;
    // 透明无边框舞台，一只宠物一个
    private final Stage stage;
    // 绘制当前帧的画布，尺寸等于帧尺寸乘缩放
    private final Canvas canvas;
    // 画布绘图上下文，重绘时先清屏再画
    private final GraphicsContext graphics;
    // 动画名到已解码帧序列的映射，保持宠物声明顺序
    private final Map<String, List<Image>> animations = new LinkedHashMap<>();
    // 动画名到播放参数的映射，来自宠物描述
    private final Map<String, AnimationClip> clips;
    // 单帧原始宽度，未乘缩放
    private final double frameWidth;
    // 单帧原始高度，未乘缩放
    private final double frameHeight;
    // 透明根容器，统一接收鼠标输入
    private final StackPane root;

    // 绑定后的宠物会话，事件都转发给它；绑定前为 null
    private PetSession session;
    // 当前动画名，null 表示还没播放任何动画
    private String currentAnimation;
    // 当前帧下标
    private int frameIndex;
    // 当前帧已累计的时间（纳秒），用于换算成下一次换帧
    private long frameElapsedNanos;
    // 是否水平翻转绘制
    private boolean flipX;
    // 像素缩放倍数，最小 0.25
    private double scale;
    // 是否置顶，show 与设置变更时写入舞台
    private boolean alwaysOnTop;
    // 指针是否停在宠物窗口内
    private boolean pointerInside;
    // 是否已关闭，关闭后不再转发事件
    private boolean closed;

    // 上一次拖拽事件的屏幕 X 坐标，用于计算本次增量
    private double lastDragScreenX;
    // 上一次拖拽事件的屏幕 Y 坐标，用于计算本次增量
    private double lastDragScreenY;

    /**
     * 创建宠物窗口
     * 解码全部帧，装配透明舞台与画布，装上输入监听并播放默认动画。
     * 描述里的默认动画缺失时改用第一个可用动画；尺寸取该动画首帧，所有帧共用同一网格。
     */
    PetWindow(LoadedPet pet, Window owner, double scale, boolean alwaysOnTop, GlobalInput globalInput) {
        this.pet = pet;
        this.globalInput = globalInput;
        this.clips = pet.descriptor().animations();
        this.scale = Math.max(0.25, scale);
        this.alwaysOnTop = alwaysOnTop;
        decodeFrames();

        String defaultAnimation = pet.descriptor().defaultAnimation();
        List<Image> defaults = animations.get(defaultAnimation);
        if (defaults == null || defaults.isEmpty()) {
            defaultAnimation = animations.keySet().iterator().next();
            defaults = animations.get(defaultAnimation);
        }
        this.frameWidth = defaults.get(0).getWidth();
        this.frameHeight = defaults.get(0).getHeight();

        this.canvas = new Canvas();
        this.graphics = canvas.getGraphicsContext2D();
        // 宠物动画是像素画，必须最近邻采样，缩放后不能出现平滑模糊
        this.graphics.setImageSmoothing(false);

        this.root = new StackPane(canvas);
        this.root.setStyle("-fx-background-color: transparent;");

        this.stage = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) {
            this.stage.initOwner(owner);
        }
        this.stage.setTitle(pet.name());
        this.stage.setResizable(false);
        this.stage.setScene(new Scene(root, Color.TRANSPARENT));
        this.stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppKeyPress();
            }
        });

        applyScale();
        installInput();
        play(defaultAnimation);
    }

    /**
     * 解码动画帧
     * 把宠物给出的帧字节解码成图像，跳过损坏或尺寸为空的帧。
     * 一帧都没有时抛出异常，由运行时按启动失败处理。
     */
    private void decodeFrames() {
        for (Map.Entry<String, List<byte[]>> entry : pet.frames().entrySet()) {
            List<Image> images = new ArrayList<>();
            for (byte[] bytes : entry.getValue()) {
                Image image = new Image(new ByteArrayInputStream(bytes));
                if (!image.isError() && image.getWidth() > 0) {
                    images.add(image);
                }
            }
            if (!images.isEmpty()) {
                animations.put(entry.getKey(), List.copyOf(images));
            }
        }
        if (animations.isEmpty()) {
            throw new IllegalStateException("宠物没有可解码的帧: " + pet.id());
        }
    }

    /**
     * 安装输入监听
     * 给根容器装上鼠标事件处理器，把 JavaFX 事件翻译成宠物事件。
     * 进入与按下时记录指针在窗口内；按下时把屏幕坐标存成拖拽基准，并计入应用内点击次数。
     */
    private void installInput() {
        root.setOnMouseEntered(event -> {
            pointerInside = true;
            fire(new PetEvent.PointerEntered(event.getScreenX(), event.getScreenY()));
        });
        root.setOnMouseExited(event -> {
            pointerInside = false;
            fire(new PetEvent.PointerExited());
        });
        root.setOnMouseMoved(event -> fire(new PetEvent.PointerMoved(event.getScreenX(), event.getScreenY())));
        root.setOnMousePressed(event -> {
            pointerInside = true;
            lastDragScreenX = event.getScreenX();
            lastDragScreenY = event.getScreenY();
            if (globalInput != null) {
                globalInput.recordAppMousePress();
            }
            fire(new PetEvent.Pressed(button(event.getButton()), event.getScreenX(), event.getScreenY(), event.getClickCount()));
        });
        root.setOnMouseDragged(event -> {
            double dx = event.getScreenX() - lastDragScreenX;
            double dy = event.getScreenY() - lastDragScreenY;
            lastDragScreenX = event.getScreenX();
            lastDragScreenY = event.getScreenY();
            fire(new PetEvent.Dragged(event.getScreenX(), event.getScreenY(), dx, dy));
        });
        root.setOnMouseReleased(event -> {
            fire(new PetEvent.Released(button(event.getButton()), event.getScreenX(), event.getScreenY()));
        });
        root.setOnMouseClicked(event ->
            fire(new PetEvent.Clicked(button(event.getButton()), event.getClickCount(), event.getScreenX(), event.getScreenY()))
        );
        root.setOnScroll(event -> fire(new PetEvent.Wheel(event.getDeltaY())));
    }

    /**
     * 转换鼠标按键
     * 把 JavaFX 鼠标键映射成宠物事件里的按键枚举，未识别的键统一算作 OTHER
     */
    private static PetEvent.Button button(MouseButton button) {
        if (button == null) {
            return PetEvent.Button.OTHER;
        }
        return switch (button) {
            case PRIMARY -> PetEvent.Button.PRIMARY;
            case SECONDARY -> PetEvent.Button.SECONDARY;
            case MIDDLE -> PetEvent.Button.MIDDLE;
            default -> PetEvent.Button.OTHER;
        };
    }

    /**
     * 绑定宠物会话
     * 记下会话引用，此后窗口事件才会转发给宠物
     */
    void setSession(PetSession session) {
        this.session = session;
    }

    /**
     * 派发宠物事件
     * 把事件转发给会话，未绑定会话或已关闭时静默丢弃。
     * 打开调试开关时先把事件打印到标准输出。
     */
    private void fire(PetEvent event) {
        if (DEBUG_INPUT) {
            System.out.println("[pet-input] " + pet.id() + " " + event);
        }
        if (session != null && !closed) {
            session.dispatch(event);
        }
    }

    /**
     * 显示窗口
     * 显示舞台，并在显示后重新写入置顶状态。
     * 必须在 JavaFX 线程调用；Windows 上创建窗口时置顶标志可能被重置。
     */
    void show() {
        stage.show();
        stage.setAlwaysOnTop(alwaysOnTop);
    }

    /**
     * 摆放窗口
     * 把窗口摆到指定屏幕坐标，实际位置由 moveTo 夹紧到桌面范围
     */
    void placeAt(double x, double y) {
        moveTo(x, y);
    }

    /**
     * 推进帧动画
     * 按累计时间切换当前帧，必要时一次跨过多个帧。
     * 播放速度等于动画 fps 乘以全局倍速；非循环动画停在最后一帧。
     */
    void advance(long deltaNanos, double speed) {
        if (closed || !stage.isShowing() || currentAnimation == null) {
            return;
        }
        List<Image> frames = animations.get(currentAnimation);
        if (frames == null || frames.size() <= 1) {
            return;
        }
        AnimationClip clip = clips.get(currentAnimation);
        // 动画没有声明播放参数时按 8 fps 播放
        double fps = clip == null ? 8.0 : clip.fps();
        long frameNanos = (long) (1_000_000_000L / Math.max(0.01, fps * Math.max(0.01, speed)));
        frameElapsedNanos += Math.max(0, deltaNanos);
        // 单次补帧上限，避免长时间卡顿后一口气跳过大量帧
        int guard = 0;
        while (frameElapsedNanos >= frameNanos && guard++ < 240) {
            frameElapsedNanos -= frameNanos;
            int next = frameIndex + 1;
            if (next >= frames.size()) {
                if (clip != null && !clip.loop()) {
                    frameElapsedNanos = 0;
                    break;
                }
                next = 0;
            }
            frameIndex = next;
            redraw();
        }
    }

    /**
     * 应用缩放
     * 按当前缩放设置画布与舞台尺寸，并立即重绘
     */
    private void applyScale() {
        double width = frameWidth * scale;
        double height = frameHeight * scale;
        canvas.setWidth(width);
        canvas.setHeight(height);
        stage.setWidth(width);
        stage.setHeight(height);
        redraw();
    }

    /**
     * 重绘当前帧
     * 清空画布并绘制当前动画的当前帧，flipX 为真时水平镜像
     */
    private void redraw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.clearRect(0, 0, width, height);
        List<Image> frames = currentAnimation == null ? null : animations.get(currentAnimation);
        if (frames == null || frames.isEmpty()) {
            return;
        }
        Image image = frames.get(Math.min(frameIndex, frames.size() - 1));
        // 每帧重设一次，确保缩放与翻转后仍是最近邻像素
        graphics.setImageSmoothing(false);
        if (flipX) {
            graphics.save();
            graphics.translate(width, 0);
            graphics.scale(-1, 1);
            graphics.drawImage(image, 0, 0, width, height);
            graphics.restore();
        } else {
            graphics.drawImage(image, 0, 0, width, height);
        }
    }

    /**
     * 播放动画
     * 切换到指定动画并从头播放；动画名为 null、与当前相同或没有帧时不做改动
     */
    @Override
    public void play(String animation) {
        if (animation == null || animation.equals(currentAnimation)) {
            return;
        }
        List<Image> frames = animations.get(animation);
        if (frames == null || frames.isEmpty()) {
            return;
        }
        currentAnimation = animation;
        frameIndex = 0;
        frameElapsedNanos = 0;
        redraw();
    }

    /**
     * 取当前动画名
     * 当前播放的动画名，可能为 null
     */
    @Override
    public String currentAnimation() {
        return currentAnimation;
    }

    /**
     * 判断动画是否存在
     * 是否存在该名称且有帧的动画
     */
    @Override
    public boolean hasAnimation(String animation) {
        return animation != null && animations.containsKey(animation);
    }

    /**
     * 设置水平翻转
     * 切换水平翻转，状态没有变化时不重绘
     */
    @Override
    public void setFlipX(boolean flip) {
        if (flipX == flip) {
            return;
        }
        flipX = flip;
        redraw();
    }

    /**
     * 判断是否翻转
     * 是否处于水平翻转状态
     */
    @Override
    public boolean isFlipX() {
        return flipX;
    }

    /**
     * 设置像素缩放
     * 调整像素缩放并立即应用，最小 0.25，值几乎没有变化时跳过
     */
    @Override
    public void setScale(double scale) {
        double value = Math.max(0.25, scale);
        if (Math.abs(this.scale - value) < 1e-6) {
            return;
        }
        this.scale = value;
        applyScale();
    }

    /**
     * 取像素缩放
     * 当前像素缩放倍数
     */
    @Override
    public double scale() {
        return scale;
    }

    /**
     * 移动窗口
     * 把窗口移动到指定屏幕坐标，并夹紧在所有屏幕拼成的桌面范围内，避免宠物跑到屏幕外
     */
    @Override
    public void moveTo(double screenX, double screenY) {
        Rectangle2D bounds = desktopBounds();
        double width = width();
        double height = height();
        // 允许的最大左上角坐标，保证窗口右下角也不越出桌面
        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - width);
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - height);
        double x = Math.max(bounds.getMinX(), Math.min(screenX, maxX));
        double y = Math.max(bounds.getMinY(), Math.min(screenY, maxY));
        stage.setX(x);
        stage.setY(y);
        if (DEBUG_INPUT) {
            System.out.println("[pet-window] " + pet.id() + " -> " + x + "," + y);
        }
    }

    /**
     * 设置置顶
     * 更新置顶状态并记住，窗口重新 show 时会再次应用
     */
    @Override
    public void setAlwaysOnTop(boolean value) {
        alwaysOnTop = value;
        stage.setAlwaysOnTop(value);
    }

    /**
     * 设置不透明度
     * 调整窗口不透明度，入参被夹紧到 0 到 1
     */
    @Override
    public void setOpacity(double opacity) {
        stage.setOpacity(Math.max(0.0, Math.min(1.0, opacity)));
    }

    /**
     * 取窗口 X 坐标
     * 窗口左上角的屏幕 X 坐标
     */
    @Override
    public double x() {
        return stage.getX();
    }

    /**
     * 取窗口 Y 坐标
     * 窗口左上角的屏幕 Y 坐标
     */
    @Override
    public double y() {
        return stage.getY();
    }

    /**
     * 取窗口宽度
     * 窗口当前显示宽度，等于帧宽乘缩放
     */
    @Override
    public double width() {
        return frameWidth * scale;
    }

    /**
     * 取窗口高度
     * 窗口当前显示高度，等于帧高乘缩放
     */
    @Override
    public double height() {
        return frameHeight * scale;
    }

    /**
     * 取屏幕工作区
     * 返回窗口所在屏幕的工作区，供宠物限制自身活动范围
     */
    @Override
    public ScreenArea workArea() {
        Rectangle2D bounds = currentScreenBounds();
        return new ScreenArea(
            bounds.getMinX(),
            bounds.getMinY(),
            bounds.getWidth(),
            bounds.getHeight()
        );
    }

    /**
     * 判断指针是否在内
     * 指针是否停在宠物窗口内，供输入快照判断
     */
    boolean isPointerInside() {
        return pointerInside;
    }

    /**
     * 取底层窗口
     * 底层舞台，用作气泡等子窗口的拥有者
     */
    Window window() {
        return stage;
    }

    /**
     * 关闭窗口
     * 关闭舞台，重复调用无副作用
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        stage.close();
    }

    /**
     * 计算桌面范围
     * 求所有屏幕可视区域的并集，作为宠物可移动的整个桌面范围，读不到屏幕时退回主屏
     */
    private static Rectangle2D desktopBounds() {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Screen screen : Screen.getScreens()) {
            Rectangle2D bounds = screen.getVisualBounds();
            minX = Math.min(minX, bounds.getMinX());
            minY = Math.min(minY, bounds.getMinY());
            maxX = Math.max(maxX, bounds.getMaxX());
            maxY = Math.max(maxY, bounds.getMaxY());
        }
        if (minX == Double.MAX_VALUE) {
            Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
            return bounds;
        }
        return new Rectangle2D(minX, minY, maxX - minX, maxY - minY);
    }

    /**
     * 取当前屏幕工作区
     * 取窗口所在屏幕的工作区，跨屏时取相交的第一块，坐标非有限时回退主屏
     */
    private Rectangle2D currentScreenBounds() {
        double windowX = Double.isFinite(x()) ? x() : 0;
        double windowY = Double.isFinite(y()) ? y() : 0;
        for (Screen screen : Screen.getScreensForRectangle(
            windowX,
            windowY,
            Math.max(1, width()),
            Math.max(1, height())
        )) {
            return screen.getVisualBounds();
        }
        return Screen.getPrimary().getVisualBounds();
    }
}
