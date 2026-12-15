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
 * 图像资源工具
 *
 * 统一处理 classpath 资源、窗口图标、图标着色与托盘图标。
 * <p>加载失败时静默返回 null 或绘制占位图，避免资源缺失中断启动。</p>
 */
public final class Assets {
    /**
     * 创建实例
     * 私有构造方法，该类型只提供静态工具方法
     */
    private Assets() {
    }

    /**
     * 加载图像
     * 从 classpath 读取图像，资源缺失或解码失败时返回 null
     */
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

    /**
     * 设置窗口图标
     * 为窗口添加应用图标，图标缺失时保持原样
     */
    public static void applyIcon(Stage stage) {
        Image icon = load("/images/icon.png");
        if (icon != null) {
            stage.getIcons().add(icon);
        }
    }

    /**
     * 创建平滑图像视图
     * 按等比方式缩放到给定边长，并开启平滑采样，供品牌图与图标使用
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
     * 加载图标
     * 按名称读取 /icons 下的 PNG，可选地整体染成指定颜色
     */
    static ImageView icon(String name, double size, javafx.scene.paint.Color tint) {
        Image source = load("/icons/" + name + ".png");
        if (source == null) {
            return null;
        }
        Image image = tint == null ? source : tinted(source, tint);
        return smoothImage(image, size);
    }

    /**
     * 图像着色
     * 用指定颜色重绘图像中所有不透明像素，保留原有透明度
     */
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

    /**
     * 生成托盘图标
     * 优先读取应用图标，失败时绘制占位图
     */
    static BufferedImage trayImage() {
        try (InputStream input = Assets.class.getResourceAsStream("/images/icon.png")) {
            if (input != null) {
                BufferedImage image = ImageIO.read(input);
                if (image != null) {
                    return image;
                }
            }
        } catch (IOException ignored) {
        }
        // 资源读取失败时绘制 32x32 的占位图标，避免托盘为空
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
