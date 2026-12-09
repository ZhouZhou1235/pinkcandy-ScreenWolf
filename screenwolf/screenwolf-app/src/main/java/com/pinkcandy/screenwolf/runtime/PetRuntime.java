package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.AppSettings;
import com.pinkcandy.screenwolf.loader.LoadedPet;

import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 所有桌宠的运行时集合：启动、每帧推进、设置变更与关闭。
 */
public final class PetRuntime {
    private final GlobalInput globalInput;
    private final Path saveDirectory;
    private final Consumer<String> logger;
    private final List<PetSession> sessions = new ArrayList<>();

    public PetRuntime(GlobalInput globalInput, Path saveDirectory, Consumer<String> logger) {
        this.globalInput = globalInput;
        this.saveDirectory = saveDirectory;
        this.logger = logger;
    }

    /**
     * 启动一批宠物，返回失败信息。成功加载的宠物会立即显示。
     */
    public List<String> start(List<LoadedPet> pets, AppSettings settings, Window owner) {
        List<String> errors = new ArrayList<>();
        int index = 0;
        for (LoadedPet loaded : pets) {
            PetWindow window = null;
            PetSession session = null;
            try {
                // 用户没有显式设置全局大小时，优先使用宠物 jar 建议的 scale。
                double scale = settings.hasExplicitPixelScale()
                    ? settings.pixelScale()
                    : loaded.descriptor().defaultScale();
                window = new PetWindow(loaded, owner, scale, settings.alwaysOnTop(), globalInput);
                session = new PetSession(loaded, window, globalInput, saveDirectory, logger);
                window.setSession(session);

                double[] position = initialPosition(index, window);
                window.placeAt(position[0], position[1]);
                window.show();
                // 窗口先显示，宠物在 onLoad 里就可以安全地弹气泡或设置动画。
                session.load();

                sessions.add(session);
                index++;
            } catch (Throwable t) {
                String message = loaded.name() + "：" + rootMessage(t);
                errors.add(message);
                log("宠物启动失败 " + message);
                t.printStackTrace(System.err);
                if (session != null) {
                    session.close();
                } else if (window != null) {
                    window.close();
                    loaded.close();
                }
            }
        }
        return errors;
    }

    /** 每帧推进所有宠物。 */
    public void tick(long deltaNanos, double speed) {
        for (PetSession session : List.copyOf(sessions)) {
            try {
                session.tick(deltaNanos, speed);
            } catch (Throwable t) {
                log("宠物帧更新失败 " + session.id() + "：" + t);
                t.printStackTrace(System.err);
            }
        }
    }

    /** 设置变更后应用缩放与置顶。 */
    public void applySettings(AppSettings settings) {
        for (PetSession session : List.copyOf(sessions)) {
            try {
                session.window().setScale(settings.pixelScale());
                session.window().setAlwaysOnTop(settings.alwaysOnTop());
            } catch (Throwable t) {
                log("应用设置失败 " + session.id() + "：" + t);
            }
        }
    }

    /** 停止并释放所有宠物。 */
    public void stop() {
        for (PetSession session : List.copyOf(sessions)) {
            try {
                session.close();
            } catch (Throwable t) {
                log("关闭宠物失败 " + session.id() + "：" + t);
            }
        }
        sessions.clear();
    }

    public int count() {
        return sessions.size();
    }

    private double[] initialPosition(int index, PetWindow window) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = window.width();
        double height = window.height();
        double step = width + 24;
        double columnCount = Math.max(1, Math.floor((bounds.getWidth() - 240) / step));
        double x = bounds.getMinX() + 120 + (index % columnCount) * step;
        double y = bounds.getMinY() + 120 + Math.floor(index / columnCount) * (height + 24);
        return new double[]{x, y};
    }

    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.toString() : message;
    }
}
