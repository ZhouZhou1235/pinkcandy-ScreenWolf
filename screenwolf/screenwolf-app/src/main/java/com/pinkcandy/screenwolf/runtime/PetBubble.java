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
 * 宠物头顶的消息气泡。透明无边框窗口，超时自动隐藏。
 */
final class PetBubble implements AutoCloseable {
    private final Stage stage = new Stage(StageStyle.TRANSPARENT);
    private final Label label = new Label();
    private final PauseTransition hide = new PauseTransition(Duration.millis(3000));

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

        StackPane root = new StackPane(label);
        root.setStyle("-fx-background-color: transparent;");
        stage.setScene(new Scene(root, Color.TRANSPARENT));
        hide.setOnFinished(event -> stage.hide());
    }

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

    private static Rectangle2D screenBounds(double x, double y) {
        return Screen.getScreensForRectangle(x, y, 1, 1)
            .stream()
            .findFirst()
            .map(Screen::getVisualBounds)
            .orElseGet(() -> Screen.getPrimary().getVisualBounds());
    }

    @Override
    public void close() {
        hide.stop();
        stage.close();
    }
}
