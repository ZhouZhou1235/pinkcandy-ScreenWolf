package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.Fonts;
import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.BubbleSettings;
import com.pinkcandy.screenwolf.api.view.ItemView;
import com.pinkcandy.screenwolf.api.view.PetMenuActions;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.api.view.ScreenArea;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import javafx.animation.PauseTransition;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.PixelReader;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 实体窗口
 *
 * <p>负责实体的透明窗口、帧动画渲染与输入转发。</p>
 */
public final class EntityWindow implements PetView, ItemView, AutoCloseable {
    // 是否打印输入与移动调试日志，由 -Dscreenwolf.debug.input 开关
    private static final boolean DEBUG_INPUT = Boolean.getBoolean("screenwolf.debug.input");

    // 已加载的实体，提供描述、帧数据与 id
    private final LoadedEntity entity;
    // 全局输入统计，窗口内按键与点击作兜底计入；允许为 null
    private final GlobalInput globalInput;
    // 透明无边框舞台，一个实体一个
    private final Stage stage;
    // 绘制当前帧的画布，尺寸等于帧尺寸乘缩放
    private final Canvas canvas;
    // 画布绘图上下文，重绘时先清屏再画
    private final GraphicsContext graphics;
    // 调试覆盖画布，位于动画画布上层，绘制边框与实时信息
    private final Canvas overlay;
    // 调试覆盖画布绘图上下文
    private final GraphicsContext overlayGraphics;
    // 动画名到已解码帧序列的映射，保持声明顺序
    private final Map<String, List<Image>> animations = new LinkedHashMap<>();
    // 动画名到播放参数的映射，来自实体描述
    private final Map<String, AnimationClip> clips;
    // 单帧原始宽度，未乘缩放
    private final double frameWidth;
    // 单帧原始高度，未乘缩放
    private final double frameHeight;
    // 透明根容器，统一接收鼠标输入
    private final StackPane root;

    // 绑定后的实体会话，事件都转发给它；绑定前为 null
    private EntitySession session;
    // 窗口标题，同时作为在 Windows 与 Linux 上查找并接管原生窗口的唯一标识
    private final String windowTitle;
    // 原生窗口句柄：Windows 为 HWND，Linux 为 X11 Window，未接管时为 0
    private long nativeHandle;
    // 是否从非透明像素开始按下，用于拖动与点击的穿透判断
    private boolean pressStartedOnOpaque;
    // 本次点击是否发生在非透明像素上
    private boolean clickOnOpaque;
    // 上一次同步到 X11 输入区域的像素命中掩码，掩码不变时跳过设置
    private boolean[] lastHitMask;
    // Linux 上查找并接管原生窗口的重试计时器
    private PauseTransition adoptRetry;
    // Linux 上接管原生窗口的已重试次数
    private int adoptAttempts;
    // 窗口被系统激活或被按下时请求重新整理层叠顺序的回调，可为 null
    private Runnable restackCallback;
    // 是否已经排队了一次延后的层叠整理
    private boolean restackScheduled;
    // Linux 上延后整理层叠的计时器
    private PauseTransition restackDelay;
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
    // 是否显示调试边框与信息
    private boolean debug;
    // 指针是否停在实体窗口内
    private boolean pointerInside;
    // 是否已关闭，关闭后不再转发事件
    private boolean closed;
    // 宠物右键菜单，调用 showPetMenu 后创建
    private PetMenuPopup petMenuPopup;
    // 宠物气泡文字设置窗口
    private PetBubbleSettingsWindow bubbleSettingsWindow;
    // 宠物信息窗口
    private PetInfoWindow petInfoWindow;

    // 上一次拖拽事件的屏幕 X 坐标，用于计算本次增量
    private double lastDragScreenX;
    // 上一次拖拽事件的屏幕 Y 坐标，用于计算本次增量
    private double lastDragScreenY;

    /**
     * 创建实体窗口
     * 解码全部帧，装配透明舞台与画布，装上输入监听并播放默认动画。
     * 描述里的默认动画缺失时改用第一个可用动画；尺寸取该动画首帧，所有帧共用同一网格。
     * 非交互物品会关闭根容器的鼠标事件响应，只保留动画显示。
     */
    EntityWindow(
        LoadedEntity entity,
        Window owner,
        double scale,
        boolean alwaysOnTop,
        boolean debugEnabled,
        GlobalInput globalInput
    ) {
        this.entity = entity;
        this.globalInput = globalInput;
        this.clips = entity.descriptor().animations();
        this.scale = Math.max(0.25, scale);
        this.alwaysOnTop = alwaysOnTop;
        this.debug = debugEnabled;
        decodeFrames();

        String defaultAnimation = entity.descriptor().defaultAnimation();
        List<Image> defaults = animations.get(defaultAnimation);
        if (defaults == null || defaults.isEmpty()) {
            defaultAnimation = animations.keySet().iterator().next();
            defaults = animations.get(defaultAnimation);
        }
        this.frameWidth = defaults.get(0).getWidth();
        this.frameHeight = defaults.get(0).getHeight();

        this.canvas = new Canvas();
        this.graphics = canvas.getGraphicsContext2D();
        // 实体动画是像素画，必须最近邻采样，缩放后不能出现平滑模糊
        this.graphics.setImageSmoothing(false);
        this.overlay = new Canvas();
        this.overlayGraphics = overlay.getGraphicsContext2D();
        // 调试层不拦截鼠标事件
        this.overlay.setMouseTransparent(true);

        this.root = new StackPane(canvas, overlay);
        this.root.setStyle("-fx-background-color: transparent;");

        this.windowTitle = entity.name() + " (" + entity.id() + ")";
        this.stage = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) {
            this.stage.initOwner(owner);
        }
        this.stage.setTitle(windowTitle);
        this.stage.setResizable(false);
        this.stage.setScene(new Scene(root, Color.TRANSPARENT));
        this.stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppKeyPress();
            }
        });
        this.stage.focusedProperty().addListener((observable, wasFocused, focused) -> {
            if (focused && !closed) {
                requestRestack();
            }
        });

        applyScale();
        installInput();
        play(defaultAnimation);
    }

    /**
     * 解码动画帧
     * 把实体给出的帧字节解码成图像，跳过损坏或尺寸为空的帧。
     * 一帧都没有时抛出异常，由运行时按启动失败处理。
     */
    private void decodeFrames() {
        for (Map.Entry<String, List<byte[]>> entry : entity.frames().entrySet()) {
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
            throw new IllegalStateException("实体没有可解码的帧: " + entity.id());
        }
    }

    /**
     * 安装输入监听
     * 给根容器装上鼠标事件处理器，把 JavaFX 事件翻译成实体事件。
     * 透明像素在系统输入区域之外，组件层再做一次命中判断作为兜底：
     * 只有按在非透明像素上才开始拖动、点击与滚轮，指针是否在内也按非透明像素计算。
     */
    private void installInput() {
        root.setOnMouseEntered(event -> {
            boolean over = isOpaqueAt(event.getX(), event.getY());
            if (over && !pointerInside) {
                pointerInside = true;
                fire(new PetEvent.PointerEntered(event.getScreenX(), event.getScreenY()));
            }
        });
        root.setOnMouseExited(event -> {
            if (pointerInside) {
                pointerInside = false;
                fire(new PetEvent.PointerExited());
            }
        });
        root.setOnMouseMoved(event -> {
            boolean over = isOpaqueAt(event.getX(), event.getY());
            if (over && !pointerInside) {
                pointerInside = true;
                fire(new PetEvent.PointerEntered(event.getScreenX(), event.getScreenY()));
            } else if (!over && pointerInside) {
                pointerInside = false;
                fire(new PetEvent.PointerExited());
            }
            if (over) {
                fire(new PetEvent.PointerMoved(event.getScreenX(), event.getScreenY()));
            }
        });
        root.setOnMousePressed(event -> {
            boolean over = isOpaqueAt(event.getX(), event.getY());
            pressStartedOnOpaque = over;
            clickOnOpaque = over;
            if (!over) {
                return;
            }
            if (!pointerInside) {
                pointerInside = true;
                fire(new PetEvent.PointerEntered(event.getScreenX(), event.getScreenY()));
            }
            lastDragScreenX = event.getScreenX();
            lastDragScreenY = event.getScreenY();
            if (globalInput != null) {
                globalInput.recordAppMousePress();
            }
            fire(new PetEvent.Pressed(button(event.getButton()), event.getScreenX(), event.getScreenY(), event.getClickCount()));
        });
        root.setOnMouseDragged(event -> {
            if (!pressStartedOnOpaque) {
                return;
            }
            double dx = event.getScreenX() - lastDragScreenX;
            double dy = event.getScreenY() - lastDragScreenY;
            lastDragScreenX = event.getScreenX();
            lastDragScreenY = event.getScreenY();
            fire(new PetEvent.Dragged(event.getScreenX(), event.getScreenY(), dx, dy));
        });
        root.setOnMouseReleased(event -> {
            if (!pressStartedOnOpaque) {
                return;
            }
            pressStartedOnOpaque = false;
            fire(new PetEvent.Released(button(event.getButton()), event.getScreenX(), event.getScreenY()));
        });
        root.setOnMouseClicked(event -> {
            if (!clickOnOpaque) {
                return;
            }
            clickOnOpaque = false;
            fire(new PetEvent.Clicked(button(event.getButton()), event.getClickCount(), event.getScreenX(), event.getScreenY()));
        });
        root.setOnScroll(event -> {
            if (isOpaqueAt(event.getX(), event.getY())) {
                fire(new PetEvent.Wheel(event.getDeltaY()));
            }
        });
    }

    /**
     * 判断窗口局部坐标是否落在当前帧的不透明像素上
     * 局部坐标按缩放换算回帧像素，水平翻转时镜像取样；越界、没有帧或像素完全透明都返回 false
     */
    private boolean isOpaqueAt(double localX, double localY) {
        Image image = currentFrameImage();
        if (image == null || scale <= 0) {
            return false;
        }
        PixelReader reader = image.getPixelReader();
        if (reader == null) {
            return false;
        }
        int imageWidth = (int) image.getWidth();
        int imageHeight = (int) image.getHeight();
        int x = (int) Math.floor(localX / scale);
        int y = (int) Math.floor(localY / scale);
        if (x < 0 || y < 0 || x >= imageWidth || y >= imageHeight) {
            return false;
        }
        if (flipX) {
            x = imageWidth - 1 - x;
        }
        try {
            return (reader.getArgb(x, y) >>> 24) > 0;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * 取当前帧图像
     * 当前动画与帧下标对应的图像，没有可显示的帧时返回 null
     */
    private Image currentFrameImage() {
        List<Image> frames = currentAnimation == null ? null : animations.get(currentAnimation);
        if (frames == null || frames.isEmpty()) {
            return null;
        }
        return frames.get(Math.min(frameIndex, frames.size() - 1));
    }

    /**
     * 同步 X11 输入区域
     * 按当前帧在窗口像素上的不透明度生成横向连续矩形，交给 XShape 设置输入区域；
     * 掩码没有变化时不重复请求，非 X11 平台直接跳过
     */
    private void syncInputShape() {
        long handle = nativeHandle;
        if (!LinuxWindow.available() || handle == 0L) {
            return;
        }
        int width = (int) Math.round(canvas.getWidth());
        int height = (int) Math.round(canvas.getHeight());
        if (width <= 0 || height <= 0) {
            return;
        }
        boolean[] mask = new boolean[width * height];
        Image image = currentFrameImage();
        PixelReader reader = image == null ? null : image.getPixelReader();
        if (reader != null && scale > 0) {
            int imageWidth = (int) image.getWidth();
            int imageHeight = (int) image.getHeight();
            for (int y = 0; y < height; y++) {
                int sourceY = (int) Math.floor(y / scale);
                if (sourceY < 0 || sourceY >= imageHeight) {
                    continue;
                }
                for (int x = 0; x < width; x++) {
                    int sourceX = (int) Math.floor(x / scale);
                    if (sourceX < 0 || sourceX >= imageWidth) {
                        continue;
                    }
                    if (flipX) {
                        sourceX = imageWidth - 1 - sourceX;
                    }
                    try {
                        mask[y * width + x] = (reader.getArgb(sourceX, sourceY) >>> 24) > 0;
                    } catch (RuntimeException ignored) {
                        // 像素读取失败时按透明处理
                    }
                }
            }
        }
        if (Arrays.equals(mask, lastHitMask)) {
            return;
        }
        lastHitMask = mask;
        List<int[]> rectangles = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            int x = 0;
            while (x < width) {
                if (!mask[y * width + x]) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < width && mask[y * width + x]) {
                    x++;
                }
                rectangles.add(new int[] {start, y, x - start, 1});
            }
        }
        int[] packed = new int[rectangles.size() * 4];
        for (int i = 0; i < rectangles.size(); i++) {
            int[] rectangle = rectangles.get(i);
            System.arraycopy(rectangle, 0, packed, i * 4, 4);
        }
        LinuxWindow.setInputShape(handle, packed);
    }

    /**
     * 转换鼠标按键
     * 把 JavaFX 鼠标键映射成实体事件里的按键枚举，未识别的键统一算作 OTHER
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
     * 绑定实体会话
     * 记下会话引用，此后窗口事件才会转交给实体
     */
    void setSession(EntitySession session) {
        this.session = session;
    }

    /**
     * 设置层叠整理回调
     * 窗口获得焦点或被按下时调用，运行时借此把被系统抬起的窗口按固定层序放回原位
     */
    void setRestackCallback(Runnable callback) {
        this.restackCallback = callback;
    }

    /**
     * 取原生窗口句柄
     * 返回 Windows 原生窗口句柄，未接管时为 0
     */
    long nativeHandle() {
        return nativeHandle;
    }

    /**
     * 请求整理层叠顺序
     * 回调存在且窗口未关闭时触发。Windows 上立即整理；
     * Linux 窗口管理器会在焦点变化后再次把获得焦点的窗口抬到上层，
     * 因此延后约 60 毫秒再整理，确保排在窗口管理器处理焦点之后
     */
    private void requestRestack() {
        Runnable callback = restackCallback;
        if (callback == null || closed) {
            return;
        }
        if (Win32Window.available()) {
            callback.run();
            return;
        }
        if (restackScheduled) {
            return;
        }
        restackScheduled = true;
        restackDelay = new PauseTransition(Duration.millis(60));
        restackDelay.setOnFinished(event -> {
            restackScheduled = false;
            Runnable current = restackCallback;
            if (current != null && !closed) {
                current.run();
            }
        });
        restackDelay.play();
    }

    /**
     * 派发实体事件
     * 把事件转发给会话，未绑定会话或已关闭时静默丢弃。
     * 主键按下时系统可能把窗口抬到上层，事件处理完后立即请求恢复层叠顺序。
     * 打开调试开关时先把事件打印到标准输出。
     */
    private void fire(PetEvent event) {
        if (petMenuPopup != null
            && (event instanceof PetEvent.Pressed || event instanceof PetEvent.Wheel)) {
            petMenuPopup.hide();
        }
        if (DEBUG_INPUT) {
            System.out.println("[entity-input] " + entity.id() + " " + event);
        }
        if (session != null && !closed) {
            session.dispatch(event);
        }
        if (event instanceof PetEvent.Pressed) {
            requestRestack();
        }
    }

    /**
     * 显示窗口
     * 显示舞台并重新写入置顶状态；在 Windows 上把原生窗口接管为不激活窗口，
     * 恢复显示前的前台窗口，避免抢走用户的键盘焦点；
     * 在 Linux 上把原生窗口标记为工具窗口并同步透明像素的输入区域
     */
    void show() {
        long previousForeground = Win32Window.captureForeground();
        stage.show();
        stage.setAlwaysOnTop(alwaysOnTop);
        if (Win32Window.available()) {
            nativeHandle = Win32Window.adopt(windowTitle, previousForeground);
        } else if (LinuxWindow.available()) {
            adoptLinuxWindow();
        }
    }

    /**
     * Linux 接管原生窗口
     * 按窗口标题查找 X11 窗口并设置覆盖样式，尚未创建时用短计时器重试；
     * 接管成功后立即按当前帧同步输入区域
     */
    private void adoptLinuxWindow() {
        if (closed || nativeHandle != 0L) {
            return;
        }
        long handle = LinuxWindow.adopt(windowTitle, LinuxWindow.Role.ENTITY);
        if (handle != 0L) {
            nativeHandle = handle;
            syncInputShape();
            return;
        }
        if (adoptAttempts++ < 25) {
            adoptRetry = new PauseTransition(Duration.millis(40));
            adoptRetry.setOnFinished(event -> adoptLinuxWindow());
            adoptRetry.play();
        }
    }

    /**
     * 置前
     * 把窗口提升到实体窗口的最上层，供运行时按背景物品、宠物、覆盖物品的顺序整理层叠。
     * Windows 上使用不激活的 SetWindowPos，Linux 上使用 XRaiseWindow，都不会抢焦点也不会引起窗口闪烁
     */
    void raise() {
        if (closed || !stage.isShowing()) {
            return;
        }
        if (Win32Window.moveToTop(nativeHandle)) {
            return;
        }
        if (LinuxWindow.raise(nativeHandle)) {
            return;
        }
        stage.toFront();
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
            // 单帧动画也要刷新调试信息，保证位置等实时变化
            redrawDebug();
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
        redrawDebug();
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
        overlay.setWidth(width);
        overlay.setHeight(height);
        stage.setWidth(width);
        stage.setHeight(height);
        redraw();
        redrawDebug();
    }

    /**
     * 设置调试显示
     * 开启后为实体绘制边框并实时显示 id、位置与当前动画；关闭后清空调试层
     */
    void setDebug(boolean value) {
        if (debug == value) {
            return;
        }
        debug = value;
        if (!debug && petInfoWindow != null) {
            petInfoWindow.close();
            petInfoWindow = null;
        }
        redrawDebug();
    }

    /**
     * 重绘调试层
     * 在实体窗口上层绘制整窗边框与左上角信息条，信息包括实体 id、窗口坐标与当前动画
     */
    private void redrawDebug() {
        double width = overlay.getWidth();
        double height = overlay.getHeight();
        overlayGraphics.clearRect(0, 0, width, height);
        if (!debug || width <= 0 || height <= 0) {
            return;
        }
        double stripHeight = Math.min(height, 38);
        overlayGraphics.setFill(Color.rgb(0, 0, 0, 0.68));
        overlayGraphics.fillRect(0, 0, width, stripHeight);
        overlayGraphics.setFill(Color.WHITE);
        overlayGraphics.setFont(Fonts.mono(11));
        overlayGraphics.fillText(entity.id(), 4, 13);
        String info = String.format(
            Locale.ROOT,
            "x:%d y:%d %s",
            Math.round(x()),
            Math.round(y()),
            currentAnimation == null ? "-" : currentAnimation
        );
        overlayGraphics.fillText(info, 4, 28);
        overlayGraphics.setStroke(Color.web("#00E676"));
        overlayGraphics.setLineWidth(2);
        overlayGraphics.strokeRect(1, 1, Math.max(0, width - 2), Math.max(0, height - 2));
    }

    /**
     * 重绘当前帧
     * 清空画布并绘制当前动画的当前帧，flipX 为真时水平镜像
     */
    private void redraw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.clearRect(0, 0, width, height);
        Image image = currentFrameImage();
        if (image != null) {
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
        // 帧、缩放或翻转变化后，透明区域对应的输入区域也要同步更新
        syncInputShape();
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
     * 把窗口移动到指定屏幕坐标，并夹紧在所有屏幕拼成的桌面范围内，避免实体跑到屏幕外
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
        redrawDebug();
        if (DEBUG_INPUT) {
            System.out.println("[entity-window] " + entity.id() + " -> " + x + "," + y);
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
     * 取实体活动范围
     * 返回窗口所在屏幕的完整范围，供实体以窗口边缘贴住屏幕边缘为停止边界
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
     * 指针是否停在实体窗口内，供输入快照判断
     */
    boolean isPointerInside() {
        return pointerInside;
    }

    /**
     * 显示宠物右键菜单
     * 由宠物基类在右键点击时调用，按当前系统语言渲染菜单并摆在宠物四周
     */
    @Override
    public void showPetMenu(PetMenuActions actions) {
        if (closed || actions == null) {
            return;
        }
        if (petMenuPopup == null) {
            petMenuPopup = new PetMenuPopup();
        } else {
            petMenuPopup.hide();
        }
        petMenuPopup.show(stage, x(), y(), width(), height(), workArea(), actions, debug);
    }

    /**
     * 打开气泡文字设置窗口
     * 由宠物基类在点击“气泡文字”菜单项时调用，保存结果通过回调交回宠物基类
     */
    @Override
    public void openBubbleSettings(List<String> lines, int probabilityPercent, Consumer<BubbleSettings> onSave) {
        if (closed) {
            return;
        }
        if (bubbleSettingsWindow != null && bubbleSettingsWindow.isShowing()) {
            bubbleSettingsWindow.requestFocus();
            return;
        }
        PetBubbleSettingsWindow window = new PetBubbleSettingsWindow();
        bubbleSettingsWindow = window;
        window.show(lines, probabilityPercent, onSave);
    }

    /**
     * 打开宠物信息窗口
     * 只有调试模式下才允许显示，由宠物基类在点击“信息”菜单项时调用
     */
    @Override
    public void showPetInfo(PetDescriptor descriptor, PetConfig config, PetStorage storage) {
        if (closed || !debug) {
            return;
        }
        if (petInfoWindow != null && petInfoWindow.isShowing()) {
            petInfoWindow.requestFocus();
            return;
        }
        PetInfoWindow window = new PetInfoWindow();
        petInfoWindow = window;
        window.show(descriptor, config, storage);
    }

    /**
     * 取底层窗口
     * 底层舞台，用作气泡、右键菜单与设置窗口等子窗口的拥有者
     */
    public Window window() {
        return stage;
    }

    /**
     * 关闭窗口
     * 释放原生窗口句柄、解除事件监听与帧缓存后关闭舞台，重复调用无副作用
     */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (adoptRetry != null) {
            adoptRetry.stop();
            adoptRetry = null;
        }
        if (restackDelay != null) {
            restackDelay.stop();
            restackDelay = null;
        }
        if (petMenuPopup != null) {
            petMenuPopup.close();
            petMenuPopup = null;
        }
        if (bubbleSettingsWindow != null) {
            bubbleSettingsWindow.close();
            bubbleSettingsWindow = null;
        }
        if (petInfoWindow != null) {
            petInfoWindow.close();
            petInfoWindow = null;
        }
        Win32Window.release(nativeHandle);
        nativeHandle = 0L;
        session = null;
        restackCallback = null;
        root.setOnMouseEntered(null);
        root.setOnMouseExited(null);
        root.setOnMouseMoved(null);
        root.setOnMousePressed(null);
        root.setOnMouseDragged(null);
        root.setOnMouseReleased(null);
        root.setOnMouseClicked(null);
        root.setOnScroll(null);
        animations.clear();
        graphics.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        stage.close();
    }

    /**
     * 计算桌面范围
     * 求所有屏幕可视区域的并集，作为实体可移动的整个桌面范围，读不到屏幕时退回主屏
     */
    private static Rectangle2D desktopBounds() {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Screen screen : Screen.getScreens()) {
            // 使用完整屏幕范围而不是去掉任务栏的工作区，让窗口边缘可以贴到屏幕边缘
            Rectangle2D bounds = screen.getBounds();
            minX = Math.min(minX, bounds.getMinX());
            minY = Math.min(minY, bounds.getMinY());
            maxX = Math.max(maxX, bounds.getMaxX());
            maxY = Math.max(maxY, bounds.getMaxY());
        }
        if (minX == Double.MAX_VALUE) {
            Rectangle2D bounds = Screen.getPrimary().getBounds();
            return bounds;
        }
        return new Rectangle2D(minX, minY, maxX - minX, maxY - minY);
    }

    /**
     * 取当前屏幕范围
     * 取窗口所在屏幕的完整范围，跨屏时取相交的第一块，坐标非有限时回退主屏；
     * 实体移动边界以窗口边缘到达屏幕边缘为准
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
            return screen.getBounds();
        }
        return Screen.getPrimary().getBounds();
    }
}
