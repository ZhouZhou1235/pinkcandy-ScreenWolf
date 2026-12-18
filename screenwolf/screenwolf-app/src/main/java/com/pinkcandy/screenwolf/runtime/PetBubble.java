package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.Fonts;

import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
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
 * <p>气泡使用独立的 Stage，不改变宠物窗口本身的场景内容；位置始终在宠物窗口上边缘的正上方，
 * 水平居中并夹紧在屏幕可视区域内。气泡显示期间会周期性置顶，避免被移动或获得焦点的宠物窗口遮挡。</p>
 */
final class PetBubble implements AutoCloseable {
    // 气泡窗口，透明无边框且始终置顶
    private final Stage stage = new Stage(StageStyle.TRANSPARENT);
    // 显示气泡文字并负责圆角白底样式的标签
    private final Label label = new Label();
    // 自动隐藏计时器，每次重新显示都会重新计时
    private final PauseTransition hide = new PauseTransition(Duration.millis(3000));
    // 气泡窗口标题，作为在 Windows 与 Linux 上查找并接管原生窗口的唯一标识
    private final String windowTitle = "ScreenWolfBubble-" + System.identityHashCode(this);
    // 原生窗口句柄：Windows 为 HWND，Linux 为 X11 Window，未接管时为 0
    private long nativeHandle;
    // 气泡显示期间周期性把气泡窗口重新置顶，避免被实体窗口盖住
    private final Timeline keepOnTop = new Timeline(new KeyFrame(Duration.millis(100), event -> {
        if (stage.isShowing() && nativeHandle != 0L) {
            if (!Win32Window.moveToTop(nativeHandle)) {
                LinuxWindow.raise(nativeHandle);
            }
        }
    }));

    /**
     * 创建气泡窗口
     * 构建透明舞台与文字样式。
     * 传入拥有者时把气泡挂到该窗口上，随拥有者一起关闭。
     */
    PetBubble(Window owner) {
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.setTitle(windowTitle);
        stage.setAlwaysOnTop(true);
        stage.setResizable(false);

        label.setWrapText(true);
        label.setMaxWidth(280);
        label.setStyle("""
            -fx-background-color: #F8F8FF;
            -fx-background-radius: 0;
            -fx-border-color: #00008B;
            -fx-border-width: 1;
            -fx-border-radius: 0;
            -fx-padding: 8 12 8 12;
            -fx-text-fill: #00008B;
            -fx-font-size: 18px;
            """);

        // 根容器保持透明，气泡背景由 Label 自己绘制
        StackPane root = new StackPane(label);
        root.setStyle("-fx-background-color: transparent; -fx-font-family: '" + Fonts.uiFamily() + "';");
        stage.setScene(new Scene(root, Color.TRANSPARENT));
        keepOnTop.setCycleCount(Timeline.INDEFINITE);
        hide.setOnFinished(event -> {
            keepOnTop.stop();
            stage.hide();
            Win32Window.release(nativeHandle);
            nativeHandle = 0L;
        });
    }

    /**
     * 显示气泡
     * 在宠物窗口上边缘正上方弹出气泡，并启动自动隐藏计时。
     * 文本为空时直接忽略；水平方向以宠物中心对齐并按屏幕边缘留 4px 夹紧，
     * 上方空间不足时贴到屏幕上边缘，始终保持在宠物窗口之上且不被遮挡。
     */
    void show(String text, double petX, double petY, double petWidth, long millis) {
        if (text == null || text.isBlank()) {
            return;
        }
        label.setText(text);
        long previousForeground = Win32Window.captureForeground();
        stage.show();
        stage.sizeToScene();
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
        stage.sizeToScene();

        double width = stage.getWidth();
        double height = stage.getHeight();
        // 水平居中于宠物窗口，显示在窗口上边缘正上方并留出间距
        double x = petX + (petWidth - width) / 2.0;
        double y = petY - height - 8;

        Rectangle2D bounds = screenBounds(petX, petY);
        x = Math.max(bounds.getMinX() + 4, Math.min(x, bounds.getMaxX() - width - 4));
        // 上方空间不足时贴到屏幕顶部，不再跳到宠物下方
        y = Math.max(bounds.getMinY() + 4, y);
        stage.setX(x);
        stage.setY(y);
        Win32Window.release(nativeHandle);
        if (Win32Window.available()) {
            nativeHandle = Win32Window.adopt(windowTitle, previousForeground);
            // 立即并把气泡保持在实体窗口之上，避免被宠物挡住
            if (nativeHandle != 0L) {
                Win32Window.moveToTop(nativeHandle);
            }
        } else if (LinuxWindow.available()) {
            nativeHandle = LinuxWindow.adopt(windowTitle, LinuxWindow.Role.BUBBLE);
            if (nativeHandle != 0L) {
                LinuxWindow.raise(nativeHandle);
            }
        } else {
            nativeHandle = 0L;
        }
        keepOnTop.playFromStart();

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
        keepOnTop.stop();
        Win32Window.release(nativeHandle);
        nativeHandle = 0L;
        stage.close();
    }
}
