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
 * 一只宠物的透明窗口与帧动画渲染。
 *
 * <p>只负责「显示 + 输入转发」，所有行为逻辑在 {@code screenwolf-api} 的
 * {@code AbstractPet} 与宠物自己的代码里。</p>
 */
public final class PetWindow implements PetView, AutoCloseable {
    private static final boolean DEBUG_INPUT = Boolean.getBoolean("screenwolf.debug.input");

    private final LoadedPet pet;
    private final GlobalInput globalInput;
    private final Stage stage;
    private final Canvas canvas;
    private final GraphicsContext graphics;
    private final Map<String, List<Image>> animations = new LinkedHashMap<>();
    private final Map<String, AnimationClip> clips;
    private final double frameWidth;
    private final double frameHeight;
    private final StackPane root;

    private PetSession session;
    private String currentAnimation;
    private int frameIndex;
    private long frameElapsedNanos;
    private boolean flipX;
    private double scale;
    private boolean alwaysOnTop;
    private boolean pointerInside;
    private boolean closed;

    private double lastDragScreenX;
    private double lastDragScreenY;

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
        // 宠物动画精灵是像素画：始终最近邻采样，保持硬边像素感，不能平滑插值。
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

    void setSession(PetSession session) {
        this.session = session;
    }

    private void fire(PetEvent event) {
        if (DEBUG_INPUT) {
            System.out.println("[pet-input] " + pet.id() + " " + event);
        }
        if (session != null && !closed) {
            session.dispatch(event);
        }
    }

    /** 显示窗口；调用方必须在 JavaFX 线程。 */
    void show() {
        stage.show();
        // Windows 上 show() 之后重新设置置顶，避免创建窗口时标志被重置。
        stage.setAlwaysOnTop(alwaysOnTop);
    }

    void placeAt(double x, double y) {
        moveTo(x, y);
    }

    void advance(long deltaNanos, double speed) {
        if (closed || !stage.isShowing() || currentAnimation == null) {
            return;
        }
        List<Image> frames = animations.get(currentAnimation);
        if (frames == null || frames.size() <= 1) {
            return;
        }
        AnimationClip clip = clips.get(currentAnimation);
        double fps = clip == null ? 8.0 : clip.fps();
        long frameNanos = (long) (1_000_000_000L / Math.max(0.01, fps * Math.max(0.01, speed)));
        frameElapsedNanos += Math.max(0, deltaNanos);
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

    private void applyScale() {
        double width = frameWidth * scale;
        double height = frameHeight * scale;
        canvas.setWidth(width);
        canvas.setHeight(height);
        stage.setWidth(width);
        stage.setHeight(height);
        redraw();
    }

    private void redraw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.clearRect(0, 0, width, height);
        List<Image> frames = currentAnimation == null ? null : animations.get(currentAnimation);
        if (frames == null || frames.isEmpty()) {
            return;
        }
        Image image = frames.get(Math.min(frameIndex, frames.size() - 1));
        // 每帧重设一次，确保精灵缩放/翻转后仍是最近邻（像素级）显示。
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

    @Override
    public String currentAnimation() {
        return currentAnimation;
    }

    @Override
    public boolean hasAnimation(String animation) {
        return animation != null && animations.containsKey(animation);
    }

    @Override
    public void setFlipX(boolean flip) {
        if (flipX == flip) {
            return;
        }
        flipX = flip;
        redraw();
    }

    @Override
    public boolean isFlipX() {
        return flipX;
    }

    @Override
    public void setScale(double scale) {
        double value = Math.max(0.25, scale);
        if (Math.abs(this.scale - value) < 1e-6) {
            return;
        }
        this.scale = value;
        applyScale();
    }

    @Override
    public double scale() {
        return scale;
    }

    @Override
    public void moveTo(double screenX, double screenY) {
        Rectangle2D bounds = desktopBounds();
        double width = width();
        double height = height();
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

    @Override
    public void setAlwaysOnTop(boolean value) {
        alwaysOnTop = value;
        stage.setAlwaysOnTop(value);
    }

    @Override
    public void setOpacity(double opacity) {
        stage.setOpacity(Math.max(0.0, Math.min(1.0, opacity)));
    }

    @Override
    public double x() {
        return stage.getX();
    }

    @Override
    public double y() {
        return stage.getY();
    }

    @Override
    public double width() {
        return frameWidth * scale;
    }

    @Override
    public double height() {
        return frameHeight * scale;
    }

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

    boolean isPointerInside() {
        return pointerInside;
    }

    Window window() {
        return stage;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        stage.close();
    }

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

    /** 宠物窗口当前所在屏幕的工作区；窗口跨屏时取相交的第一块屏幕。 */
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
