package com.pinkcandy.screenwolf;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.awt.AWTException;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * 托盘服务
 *
 * 管理系统托盘图标与右键菜单，左键单击显示管理窗口，右键单击在鼠标位置弹出菜单。
 * 系统不支持托盘或添加图标失败时整体降级为不可用，由调用方改为关闭窗口即退出。
 */
final class TrayService {
    // 托盘点击去抖间隔，屏蔽同一次点击产生的重复事件
    private static final long CLICK_DEBOUNCE_MILLIS = 300L;

    // 菜单面板宽度
    private static final double MENU_WIDTH = 208;
    // 单个菜单项高度
    private static final double MENU_ITEM_HEIGHT = 42;
    // 菜单面板内边距
    private static final double MENU_PADDING = 6;
    // 菜单边框宽度
    private static final double MENU_BORDER = 1;

    // 菜单与屏幕边缘保留的最小间距
    private static final double SCREEN_MARGIN = 8;

    // 菜单字体
    private static final String MENU_FONT = "Microsoft YaHei UI";
    // 菜单文字颜色
    private static final Color MENU_TEXT = Color.web("#183E8B");
    // 菜单边框颜色
    private static final Color MENU_BORDER_COLOR = Color.web("#EBDB8C");
    // 菜单项悬停时的背景
    private static final Background MENU_HOVER = new Background(
        new BackgroundFill(Color.web("#175CE6", 0.10), new CornerRadii(6), Insets.EMPTY)
    );

    // 系统托盘图标，托盘不可用时为 null
    private final TrayIcon trayIcon;
    // 菜单弹出层，托盘不可用时为 null
    private final Popup popup;
    // 菜单根面板
    private final VBox panel;
    // 开始游戏或结束游戏的菜单项
    private final MenuRow gameRow;
    // 打开桌面实体窗口的菜单项
    private final MenuRow entitiesRow;
    // 打开设置窗口的菜单项
    private final MenuRow settingsRow;
    // 打开调试窗口的菜单项
    private final MenuRow debugRow;
    // 退出程序的菜单项
    private final MenuRow exitRow;

    // 显示管理窗口的回调
    private final Runnable showWindow;
    // 开始或结束游戏的回调
    @SuppressWarnings("unused")
    private final Runnable toggleGame;
    // 打开桌面实体窗口的回调（游戏运行时菜单项禁用）
    @SuppressWarnings("unused")
    private final Runnable openEntities;
    // 打开设置窗口的回调
    @SuppressWarnings("unused")
    private final Runnable openSettings;
    // 打开调试窗口的回调
    @SuppressWarnings("unused")
    private final Runnable openDebug;
    // 退出程序的回调
    @SuppressWarnings("unused")
    private final Runnable exitProcess;
    // 托盘是否创建成功
    private final boolean available;

    // 弹出层当前使用的隐藏所有者窗口
    private Stage popupOwner;
    // 游戏是否正在运行，决定菜单项文字与可用状态
    private boolean gameRunning;
    // 当前是否存在启用的实体，没有时未运行状态下禁用开始游戏菜单项
    private boolean canStart = true;
    // 当前菜单高度，随调试项是否显示变化
    private double menuHeight = menuHeightFor(false);
    // 上次左键显示窗口的时间，用于去抖
    private long lastShowMillis;
    // 上次右键弹出菜单的时间，用于去抖
    private long lastMenuMillis;

    /**
     * 创建托盘菜单
     * 安装托盘图标与右键菜单，系统不支持托盘或添加图标失败时把可用状态置为 false
     */
    TrayService(
        Runnable showWindow,
        Runnable toggleGame,
        Runnable openEntities,
        Runnable openSettings,
        Runnable openDebug,
        Runnable exitProcess
    ) {
        this.showWindow = showWindow;
        this.toggleGame = toggleGame;
        this.openEntities = openEntities;
        this.openSettings = openSettings;
        this.openDebug = openDebug;
        this.exitProcess = exitProcess;

        if (!SystemTray.isSupported()) {
            this.trayIcon = null;
            this.popup = null;
            this.panel = null;
            this.gameRow = null;
            this.entitiesRow = null;
            this.settingsRow = null;
            this.debugRow = null;
            this.exitRow = null;
            this.available = false;
            return;
        }

        gameRow = new MenuRow(Lang.t("开始游戏", "Start game"), toggleGame);
        entitiesRow = new MenuRow(Lang.t("桌面实体", "Desktop entities"), openEntities);
        settingsRow = new MenuRow(Lang.t("设置", "Settings"), openSettings);
        debugRow = new MenuRow(Lang.t("日志", "Log"), openDebug);
        debugRow.setVisible(false);
        debugRow.setManaged(false);
        exitRow = new MenuRow(Lang.t("退出", "Exit"), exitProcess);

        panel = new VBox(gameRow, entitiesRow, settingsRow, debugRow, exitRow);
        panel.setPadding(new Insets(MENU_PADDING));
        panel.setMinSize(MENU_WIDTH, menuHeight);
        panel.setPrefSize(MENU_WIDTH, menuHeight);
        panel.setMaxSize(MENU_WIDTH, menuHeight);
        panel.setFocusTraversable(true);
        panel.setBackground(new Background(
            new BackgroundFill(Color.WHITE, new CornerRadii(10), Insets.EMPTY)
        ));
        panel.setBorder(new Border(new BorderStroke(
            MENU_BORDER_COLOR,
            BorderStrokeStyle.SOLID,
            new CornerRadii(10),
            new BorderWidths(MENU_BORDER)
        )));
        panel.setStyle("-fx-font-family: '" + MENU_FONT + "'; -fx-font-size: 14px;");

        popup = new Popup();
        popup.setAutoHide(true);
        popup.setHideOnEscape(true);
        popup.setAutoFix(false);
        popup.getContent().add(panel);
        popup.setOnHidden(event -> closeOwnerLater());

        TrayIcon icon = new TrayIcon(Assets.trayImage(), AppInfo.name());
        icon.setImageAutoSize(true);
        icon.addMouseListener(new MouseAdapter() {
            /**
             * 处理鼠标释放
             * 覆盖父类方法，把释放事件交给托盘点击处理
             */
            @Override
            public void mouseReleased(MouseEvent event) {
                handleTrayClick(event);
            }

            /**
             * 处理鼠标点击
             * 覆盖父类方法，把点击事件交给托盘点击处理
             */
            @Override
            public void mouseClicked(MouseEvent event) {
                handleTrayClick(event);
            }
        });

        try {
            SystemTray.getSystemTray().add(icon);
        } catch (AWTException e) {
            this.trayIcon = null;
            this.available = false;
            return;
        }
        this.trayIcon = icon;
        this.available = true;
    }

    /**
     * 查询可用状态
     * 返回托盘是否创建成功
     */
    boolean available() {
        return available;
    }

    /**
     * 同步游戏状态
     * 按游戏运行状态更新首项文字，并在运行期间禁用宠物与设置入口。
     * 方法可在任意线程调用，需要时切换到界面线程执行。
     */
    void setGameRunning(boolean running) {
        gameRunning = running;
        if (popup == null) {
            return;
        }
        Runnable update = () -> {
            gameRow.setText(Lang.t(running ? "结束游戏" : "开始游戏", running ? "End game" : "Start game"));
            gameRow.setEnabled(running || canStart);
            // 桌面实体窗口与设置窗口只在游戏未运行时可用
            entitiesRow.setEnabled(!running);
            settingsRow.setEnabled(!running);
            debugRow.setEnabled(true);
            exitRow.setEnabled(true);
        };
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    /**
     * 设置是否可以开始游戏
     * 没有启用任何实体时禁用开始游戏菜单项；游戏运行期间开始项用于结束游戏，保持可用
     */
    void setCanStart(boolean value) {
        canStart = value;
        if (popup == null) {
            return;
        }
        Runnable update = () -> gameRow.setEnabled(gameRunning || canStart);
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    /**
     * 切换调试入口
     * 按设置显示或隐藏调试菜单项并重算菜单高度，菜单正在显示时先将其关闭
     */
    void setDebugEnabled(boolean enabled) {
        if (popup == null) {
            return;
        }
        Runnable update = () -> {
            debugRow.setVisible(enabled);
            debugRow.setManaged(enabled);
            debugRow.setEnabled(true);
            menuHeight = menuHeightFor(enabled);
            panel.setMinHeight(menuHeight);
            panel.setPrefHeight(menuHeight);
            panel.setMaxHeight(menuHeight);
            if (popup.isShowing()) {
                popup.hide();
            }
        };
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    /**
     * 应用界面语言
     * 按当前语言重写所有菜单项文字与托盘提示，供设置窗口切换语言后立即调用
     */
    void applyLanguage() {
        if (popup == null) {
            return;
        }
        Runnable update = () -> {
            gameRow.setText(Lang.t(gameRunning ? "结束游戏" : "开始游戏", gameRunning ? "End game" : "Start game"));
            entitiesRow.setText(Lang.t("桌面实体", "Desktop entities"));
            settingsRow.setText(Lang.t("设置", "Settings"));
            debugRow.setText(Lang.t("日志", "Log"));
            exitRow.setText(Lang.t("退出", "Exit"));
            if (trayIcon != null) {
                trayIcon.setToolTip(AppInfo.name());
            }
        };
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    /**
     * 释放托盘资源
     * 关闭菜单与所有者窗口，并把图标从系统托盘中移除
     */
    void dispose() {
        if (popup != null) {
            popup.hide();
        }
        Stage owner = popupOwner;
        popupOwner = null;
        if (owner != null) {
            owner.close();
        }
        if (available && trayIcon != null) {
            SystemTray.getSystemTray().remove(trayIcon);
        }
    }

    /**
     * 处理托盘点击
     * 按鼠标键分发点击，左键显示管理窗口，右键弹出菜单
     */
    private void handleTrayClick(MouseEvent event) {
        if (event.getButton() == MouseEvent.BUTTON1) {
            requestShowWindow();
        } else if (event.getButton() == MouseEvent.BUTTON3) {
            requestMenu();
        }
    }

    /**
     * 请求显示窗口
     * 去抖后把显示窗口的动作交给界面线程执行
     */
    private void requestShowWindow() {
        long now = System.currentTimeMillis();
        if (now - lastShowMillis < CLICK_DEBOUNCE_MILLIS) {
            return;
        }
        lastShowMillis = now;
        Platform.runLater(() -> {
            hideMenu();
            showWindow.run();
        });
    }

    /**
     * 请求弹出菜单
     * 去抖后弹出菜单，避免同一次右键触发多次弹出
     */
    private void requestMenu() {
        long now = System.currentTimeMillis();
        if (now - lastMenuMillis < CLICK_DEBOUNCE_MILLIS) {
            return;
        }
        lastMenuMillis = now;
        showMenu();
    }

    /**
     * 隐藏菜单
     * 菜单正在显示时关闭弹出层
     */
    private void hideMenu() {
        if (popup != null && popup.isShowing()) {
            popup.hide();
        }
    }

    /**
     * 执行菜单动作
     * 先隐藏菜单，再把动作交给界面线程执行，避免动作阻塞菜单收起
     */
    private void runMenuAction(Runnable action) {
        if (popup != null) {
            popup.hide();
        }
        Platform.runLater(action);
    }

    /**
     * 延后关闭所有者
     * 菜单隐藏后再关闭所有者窗口，避免在弹出层事件中直接关闭引发异常
     */
    private void closeOwnerLater() {
        Stage owner = popupOwner;
        popupOwner = null;
        if (owner != null) {
            Platform.runLater(owner::close);
        }
    }

    /**
     * 弹出托盘菜单
     * 在鼠标位置附近弹出菜单，越界时翻转到鼠标左上方并限制在屏幕边距内，重复请求则收起菜单
     */
    private void showMenu() {
        if (popup == null) {
            return;
        }
        Point point = MouseInfo.getPointerInfo() == null
            ? new Point(0, 0)
            : MouseInfo.getPointerInfo().getLocation();
        Platform.runLater(() -> {
            if (popup.isShowing()) {
                popup.hide();
                return;
            }
            if (popupOwner != null) {
                Stage stale = popupOwner;
                popupOwner = null;
                stale.close();
            }
            Stage owner = createOwner();
            popupOwner = owner;
            double[] position = menuPosition(point, screenBoundsAt(point), menuHeight);
            try {
                popup.show(owner, position[0], position[1]);
                panel.requestFocus();
            } catch (RuntimeException e) {
                popupOwner = null;
                owner.close();
            }
        });
    }

    /**
     * 创建隐藏所有者窗口
     * 生成 1×1 的透明工具窗口作为弹出层所有者，使菜单能获得焦点并显示在任务栏之上
     */
    private static Stage createOwner() {
        Stage owner = new Stage(StageStyle.UTILITY);
        owner.setScene(new Scene(new StackPane(), 1, 1));
        owner.setX(-10000);
        owner.setY(-10000);
        owner.setOpacity(0.01);
        owner.show();
        return owner;
    }

    /**
     * 查询屏幕可视区域
     * 定位鼠标所在屏幕，返回它的可视区域，找不到时退回主屏幕
     */
    private static Rectangle2D screenBoundsAt(Point point) {
        List<Screen> screens = Screen.getScreensForRectangle(point.x, point.y, 1, 1);
        Screen screen = screens.isEmpty() ? Screen.getPrimary() : screens.get(0);
        return screen.getVisualBounds();
    }

    /**
     * 计算菜单位置
     * 求菜单左上角坐标，优先贴近鼠标，越界时翻到鼠标左侧或上方，并保证不超出屏幕边距
     */
    private static double[] menuPosition(Point point, Rectangle2D screen, double menuHeight) {
        double minX = screen.getMinX() + SCREEN_MARGIN;
        double minY = screen.getMinY() + SCREEN_MARGIN;
        double maxX = screen.getMaxX() - MENU_WIDTH - SCREEN_MARGIN;
        double maxY = screen.getMaxY() - menuHeight - SCREEN_MARGIN;

        double x = point.x;
        double y = point.y;
        if (x > maxX) {
            x = point.x - MENU_WIDTH;
        }
        if (y > maxY) {
            y = point.y - menuHeight;
        }
        x = Math.max(minX, Math.min(x, maxX));
        y = Math.max(minY, Math.min(y, maxY));
        return new double[] {x, y};
    }

    /**
     * 计算菜单高度
     * 按是否显示调试项汇总各菜单项高度与内边距
     */
    private static double menuHeightFor(boolean debugEnabled) {
        return MENU_ITEM_HEIGHT * (debugEnabled ? 5 : 4) + MENU_PADDING * 2 + MENU_BORDER * 2;
    }

    /**
     * 菜单行
     *
     * 单个菜单项，支持整体禁用、悬停高亮与手型光标
     */
    private final class MenuRow extends Label {
        // 点击该菜单项时执行的动作
        @SuppressWarnings("unused")
        private final Runnable action;
        // 菜单项的逻辑可用状态，禁用时同时改变外观与光标
        private boolean enabled = true;

        /**
         * 创建实例
         * 按统一尺寸与样式初始化菜单项，并绑定悬停与点击行为
         */
        MenuRow(String text, Runnable action) {
            super(text);
            this.action = action;
            setMinWidth(0);
            setMaxWidth(Double.MAX_VALUE);
            setMinHeight(MENU_ITEM_HEIGHT);
            setPrefHeight(MENU_ITEM_HEIGHT);
            setMaxHeight(MENU_ITEM_HEIGHT);
            setAlignment(Pos.CENTER_LEFT);
            setPadding(new Insets(0, 14, 0, 14));
            setFont(Font.font(MENU_FONT, 14));
            setTextFill(MENU_TEXT);
            setCursor(Cursor.HAND);
            setFocusTraversable(false);
            setOnMouseEntered(event -> {
                if (enabled) {
                    setBackground(MENU_HOVER);
                }
            });
            setOnMouseExited(event -> setBackground(Background.EMPTY));
            setOnMouseClicked(event -> {
                if (enabled) {
                    runMenuAction(action);
                }
            });
        }

        /**
         * 设置启用状态
         * 同步禁用外观、透明度与光标，禁用时清除悬停背景
         */
        void setEnabled(boolean value) {
            enabled = value;
            setDisable(!value);
            setOpacity(value ? 1.0 : 0.45);
            setCursor(value ? Cursor.HAND : Cursor.DEFAULT);
            if (!value) {
                setBackground(Background.EMPTY);
            }
        }
    }
}
