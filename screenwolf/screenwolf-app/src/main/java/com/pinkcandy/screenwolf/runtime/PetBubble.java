package com.pinkcandy.screenwolf.runtime;

import javafx.animation.PauseTransition;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * 宠物气泡
 *
 * <p>宠物头顶的消息气泡：透明无边框的置顶窗口，只显示一段文字，超时后自动隐藏。</p>
 *
 * <p>气泡使用独立的 Stage，不改变宠物窗口本身的场景内容；位置按宠物坐标计算，并夹紧在
 * 屏幕可视区域内，上方放不下时改到宠物下方显示。</p>
 */
final class PetBubble implements AutoCloseable {
    // 气泡窗口，透明无边框且始终置顶
    private final Stage stage = new Stage(StageStyle.TRANSPARENT);
    // 显示气泡文字并负责圆角白底样式的标签
    private final Label label = new Label();
    // 自动隐藏计时器，每次重新显示都会重新计时
    private final PauseTransition hide = new PauseTransition(Duration.millis(3000));

    /**
     * 创建气泡窗口
     * 构建透明舞台与文字样式。
     * 传入拥有者时把气泡挂到该窗口上，随拥有者一起关闭。
     */
    PetBubble(Window owner) {
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);

        label.setWrapText(true);
        label.setMaxWidth(280);
        label.setStyle("""
            -fx-background-color: rgba(255,255,255,0.96);
            -fx-background-radius: 12;
            -fx-padding: 8 12 8 12;
            -fx-text-fill: #333333;
            -fx-font-size: 13px;
            -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.28), 8, 0.2, 0, 2);
            """);

        // 根容器保持透明，气泡背景由 Label 自己绘制
        StackPane root = new StackPane(label);
        root.setStyle("-fx-background-color: transparent;");
        stage.setScene(new Scene(root, Color.TRANSPARENT));
        hide.setOnFinished(event -> stage.hide());
    }

    /**
     * 显示气泡
     * 在宠物头顶弹出气泡，并启动自动隐藏计时。
     * 文本为空时直接忽略；水平方向以宠物中心对齐，并按屏幕边缘留 4px 夹紧。
     * 上方空间不足时改为显示在宠物下方 8px 处。
     */
    void show(String text, double petX, double petY, double petWidth, long millis) {
        if (text == null || text.isBlank()) {
            return;
        }
        label.setText(text);
        stage.show();
        stage.sizeToScene();

        double width = stage.getWidth();
        double height = stage.getHeight();
        double x = petX + petWidth / 2.0 - width / 2.0;
        // 默认放在宠物上方，留 8px 间距
        double y = petY - height - 8;

        Rectangle2D bounds = screenBounds(petX, petY);
        x = Math.max(bounds.getMinX() + 4, Math.min(x, bounds.getMaxX() - width - 4));
        if (y < bounds.getMinY() + 4) {
            y = petY + 8;
        }
        stage.setX(x);
        stage.setY(y);

        hide.stop();
        hide.setDuration(Duration.millis(Math.max(500, millis)));
        hide.playFromStart();
    }

    /**
     * 取屏幕可视区域
     * 根据坐标找到所在屏幕的可视区域，找不到时回退到主屏
     */
    private static Rectangle2D screenBounds(double x, double y) {
        return Screen.getScreensForRectangle(x, y, 1, 1)
            .stream()
            .findFirst()
            .map(Screen::getVisualBounds)
            .orElseGet(() -> Screen.getPrimary().getVisualBounds());
    }

    /**
     * 关闭气泡窗口
     * 停止计时并销毁窗口
     */
    @Override
    public void close() {
        hide.stop();
        stage.close();
    }
}
