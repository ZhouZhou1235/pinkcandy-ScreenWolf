package com.pinkcandy.screenwolf;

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

import java.util.List;
import java.util.function.Consumer;

/**
 * 宠物透明窗口
 */
final class PetStage {
    private final PetDefinition pet;
    private final List<Image> frames;
    private final Stage stage;
    private final Canvas canvas = new Canvas();
    private final GraphicsContext graphics = canvas.getGraphicsContext2D();
    private final Consumer<PetStage> onClosed;

    private int frameIndex;
    private int shownFrame;
    private long frameAccumulatorNanos;
    private double dragOffsetX;
    private double dragOffsetY;
    private boolean dragging;
    private boolean closed;

    PetStage(
        PetDefinition pet,
        AppSettings settings,
        int index,
        Window owner,
        Consumer<PetStage> onClosed
    ) {
        this.pet = pet;
        this.frames = pet.frames();
        this.onClosed = onClosed;
        this.stage = new Stage(StageStyle.TRANSPARENT);
        if (owner != null) {
            this.stage.initOwner(owner);
        }
        this.stage.setTitle(pet.name());
        this.stage.setResizable(false);

        // 像素画：最近邻采样，不做任何插值。
        graphics.setImageSmoothing(false);

        StackPane root = new StackPane(canvas);
        root.setStyle("-fx-background-color: transparent;");
        stage.setScene(new Scene(root, Color.TRANSPARENT));

        applySettings(settings);
        installDrag(root);

        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = pet.baseWidth() * settings.pixelScale();
        double step = width + 24;
        int columns = Math.max(1, (int) ((bounds.getWidth() - 240) / step));
        double startX = bounds.getMinX() + 120 + (index % columns) * step;
        double startY = bounds.getMinY() + 120 + (index / columns) * step;
        moveStage(startX, startY);
        stage.show();
        // Windows 上 show() 之后重新设置一次置顶，避免置顶标志在窗口创建时被重置。
        stage.setAlwaysOnTop(settings.alwaysOnTop());
    }

    void applySettings(AppSettings settings) {
        double width = pet.baseWidth() * settings.pixelScale();
        double height = pet.baseHeight() * settings.pixelScale();
        canvas.setWidth(width);
        canvas.setHeight(height);
        stage.setWidth(width);
        stage.setHeight(height);
        stage.setAlwaysOnTop(settings.alwaysOnTop());
        redraw();
    }

    void tick(long deltaNanos, double speed) {
        if (closed || !stage.isShowing() || frames.size() <= 1) {
            return;
        }
        frameAccumulatorNanos += deltaNanos;
        long frameNanos = (long) (1_000_000_000L / Math.max(1.0, pet.fps() * speed));
        while (frameAccumulatorNanos >= frameNanos) {
            frameAccumulatorNanos -= frameNanos;
            frameIndex = (frameIndex + 1) % frames.size();
        }
        if (frameIndex != shownFrame) {
            shownFrame = frameIndex;
            redraw();
        }
    }

    /** 用最近邻把当前帧画满整块画布：目标尺寸是原图尺寸的整数倍。 */
    private void redraw() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        graphics.clearRect(0, 0, width, height);
        graphics.setImageSmoothing(false);
        graphics.drawImage(frames.get(frameIndex), 0, 0, width, height);
    }

    void close() {
        if (closed) {
            return;
        }
        closed = true;
        stage.close();
        if (onClosed != null) {
            onClosed.accept(this);
        }
    }

    private void installDrag(StackPane root) {
        root.setOnMousePressed(event -> {
            if (event.getButton() == MouseButton.PRIMARY) {
                dragging = true;
                dragOffsetX = event.getScreenX() - stage.getX();
                dragOffsetY = event.getScreenY() - stage.getY();
            }
        });
        root.setOnMouseDragged(event -> {
            if (dragging) {
                moveStage(event.getScreenX() - dragOffsetX, event.getScreenY() - dragOffsetY);
            }
        });
        root.setOnMouseReleased(event -> dragging = false);
    }

    private void moveStage(double x, double y) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double maxX = Math.max(bounds.getMinX(), bounds.getMaxX() - stage.getWidth());
        double maxY = Math.max(bounds.getMinY(), bounds.getMaxY() - stage.getHeight());
        stage.setX(Math.max(bounds.getMinX(), Math.min(x, maxX)));
        stage.setY(Math.max(bounds.getMinY(), Math.min(y, maxY)));
    }
}
