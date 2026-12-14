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
 * 宠物运行时
 *
 * <p>所有桌宠的运行时集合：负责一批宠物的启动、每帧推进、设置变更与统一关闭，
 * 单只宠物出错时只记录日志和清理自己，不影响其他宠物。</p>
 *
 * <p>调用方是 JavaFX 应用线程（{@code AnimationTimer} 与菜单事件），因此内部
 * 直接用 {@link ArrayList} 保存会话；遍历前先做快照，避免会话在自己回调里被增删。</p>
 */
public final class PetRuntime {
    // 全局输入统计，传给每个宠物窗口与会话
    private final GlobalInput globalInput;
    // 存档根目录，每只宠物在其下写 <id>.properties
    private final Path saveDirectory;
    // 日志输出回调，允许为 null
    private final Consumer<String> logger;
    // 已成功启动的宠物会话，启动时追加，停止时清空
    private final List<PetSession> sessions = new ArrayList<>();

    /**
     * 创建宠物运行时
     * 保存全局输入、存档目录与日志回调，会话列表初始为空
     */
    public PetRuntime(GlobalInput globalInput, Path saveDirectory, Consumer<String> logger) {
        this.globalInput = globalInput;
        this.saveDirectory = saveDirectory;
        this.logger = logger;
    }

    /**
     * 启动宠物
     * 逐只创建窗口与会话，返回启动失败的说明列表。
     * 用户没有显式设置像素缩放时采用宠物描述里的默认缩放，启动失败的那只单独清理。
     * 窗口先显示再调用 onLoad，因此宠物在 onLoad 里可以安全地改动画或弹气泡。
     */
    public List<String> start(List<LoadedPet> pets, AppSettings settings, Window owner) {
        List<String> errors = new ArrayList<>();
        int index = 0;
        for (LoadedPet loaded : pets) {
            PetWindow window = null;
            PetSession session = null;
            try {
                double scale = settings.hasExplicitPixelScale()
                    ? settings.pixelScale()
                    : loaded.descriptor().defaultScale();
                window = new PetWindow(loaded, owner, scale, settings.alwaysOnTop(), globalInput);
                session = new PetSession(loaded, window, globalInput, saveDirectory, logger);
                window.setSession(session);

                double[] position = initialPosition(index, window);
                window.placeAt(position[0], position[1]);
                window.show();
                // 窗口已显示，宠物在 onLoad 里就能弹气泡或设置动画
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

    /**
     * 推进所有宠物
     * 逐一更新每只宠物的逻辑与帧动画，单只宠物抛异常时只记录并继续下一只
     */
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

    /**
     * 应用设置
     * 设置变更后把像素缩放与置顶状态应用到所有宠物窗口
     */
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

    /**
     * 停止宠物
     * 关闭所有宠物会话并清空列表，宠物卸载时会落盘存档
     */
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

    /**
     * 取宠物数量
     * 当前成功启动的宠物数量
     */
    public int count() {
        return sessions.size();
    }

    /**
     * 计算初始位置
     * 按网格求第 index 只宠物的初始屏幕坐标：从主屏左上角 120px 处起排列，横向排满后换行
     */
    private double[] initialPosition(int index, PetWindow window) {
        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = window.width();
        double height = window.height();
        // 相邻宠物之间留 24px 空隙
        double step = width + 24;
        double columnCount = Math.max(1, Math.floor((bounds.getWidth() - 240) / step));
        double x = bounds.getMinX() + 120 + (index % columnCount) * step;
        double y = bounds.getMinY() + 120 + Math.floor(index / columnCount) * (height + 24);
        return new double[]{x, y};
    }

    /**
     * 输出日志
     * 把日志交给外部回调，回调缺失时静默丢弃
     */
    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }

    /**
     * 取根异常消息
     * 沿异常原因链取最内层的可读消息，消息为空时退回异常自身的文本
     */
    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.toString() : message;
    }
}
