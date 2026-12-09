package com.pinkcandy.screenwolf;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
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

    /**
     * 窗口内的普通图片（图标、Logo、宠物缩略图）：统一开启平滑插值，
     * 避免缩放时出现锯齿。
     *
     * <p>宠物动画精灵不适用：{@code PetWindow} 的 Canvas 用最近邻绘制，
     * 保持像素级硬边。</p>
     */
    static ImageView smoothImage(Image image, double size) {
        ImageView view = new ImageView(image);
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    /**
     * 加载 {@code /icons/<name>.png}，可选按透明度染色。
     * 返回 {@code null} 表示资源缺失，调用方应优雅降级。
     */
    static ImageView icon(String name, double size, javafx.scene.paint.Color tint) {
        Image source = load("/icons/" + name + ".png");
        if (source == null) {
            return null;
        }
        Image image = tint == null ? source : tinted(source, tint);
        return smoothImage(image, size);
    }

    private static Image tinted(Image source, javafx.scene.paint.Color tint) {
        int width = (int) Math.max(1, source.getWidth());
        int height = (int) Math.max(1, source.getHeight());
        PixelReader reader = source.getPixelReader();
        if (reader == null) {
            return source;
        }
        WritableImage result = new WritableImage(width, height);
        PixelWriter writer = result.getPixelWriter();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double opacity = reader.getColor(x, y).getOpacity();
                if (opacity > 0) {
                    writer.setColor(
                        x,
                        y,
                        new javafx.scene.paint.Color(tint.getRed(), tint.getGreen(), tint.getBlue(), opacity)
                    );
                }
            }
        }
        return result;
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
