package com.pinkcandy.screenwolf;

import javafx.scene.image.Image;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/**
 * 程序资源
 */
final class Assets {
    private Assets() {
    }

    static Image load(String resourcePath) {
        try (InputStream input = Assets.class.getResourceAsStream(resourcePath)) {
            if (input == null) {
                return null;
            }
            Image image = new Image(input);
            return image.isError() ? null : image;
        } catch (IOException e) {
            return null;
        }
    }

    static void applyIcon(Stage stage) {
        Image icon = load("/images/icon.png");
        if (icon != null) {
            stage.getIcons().add(icon);
        }
    }

    static BufferedImage trayImage() {
        try (InputStream input = Assets.class.getResourceAsStream("/images/icon.png")) {
            if (input != null) {
                BufferedImage image = ImageIO.read(input);
                if (image != null) {
                    return image;
                }
            }
        } catch (IOException ignored) {
            // 使用下面的占位图标。
        }
        BufferedImage image = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setColor(new Color(35, 38, 48));
            graphics.fillRoundRect(1, 1, 30, 30, 8, 8);
            graphics.setColor(new Color(245, 245, 250));
            graphics.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
            FontMetrics metrics = graphics.getFontMetrics();
            String text = "W";
            graphics.drawString(
                text,
                (32 - metrics.stringWidth(text)) / 2,
                (32 + metrics.getAscent() - metrics.getDescent()) / 2
            );
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
