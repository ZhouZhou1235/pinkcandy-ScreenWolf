package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.runtime.LinuxWindow;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Border;
import javafx.scene.layout.BorderStroke;
import javafx.scene.layout.BorderStrokeStyle;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.CornerRadii;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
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
import java.util.Locale;

/**
 * 托盘服务
 *
 * 管理系统托盘图标与右键菜单，左键单击显示管理窗口，右键单击在鼠标位置弹出菜单。
 * Linux 不设置托盘（各桌面托盘兼容性不足），Windows 使用 AWT SystemTray。
 * 系统不支持托盘或添加图标失败时整体降级为不可用，由调用方决定关闭窗口时的行为。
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

    // 菜单文字颜色
    private static final Color MENU_TEXT = Color.web("#183E8B");
    // 菜单边框颜色
    private static final Color MENU_BORDER_COLOR = Color.web("#EBDB8C");
    // 菜单项悬停时的背景
    private static final Background MENU_HOVER = new Background(
        new BackgroundFill(Color.web("#175CE6", 0.10), new CornerRadii(6), Insets.EMPTY)
    );

    // AWT 系统托盘实现，未使用时为 null
    private final AwtTray awtTray;
    // 托盘是否创建成功
    private final boolean available;

    /**
     * 创建托盘服务
     * Linux 不创建托盘；其它平台使用 AWT 系统托盘
     */
    TrayService(
        Runnable showWindow,
        Runnable toggleGame,
        Runnable openEntities,
        Runnable openSettings,
        Runnable openDebug,
        Runnable exitProcess
    ) {
        if (isLinux()) {
            this.awtTray = null;
            this.available = false;
            return;
        }
        AwtTray created = null;
        try {
            created = new AwtTray(showWindow, toggleGame, openEntities, openSettings, openDebug, exitProcess);
        } catch (Throwable error) {
            System.err.println("[screenwolf] 初始化系统托盘失败：" + error);
        }
        this.awtTray = created;
        this.available = created != null && created.available;
    }

    /**
     * 判断当前平台是否 Linux
     */
    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    /**
     * 查询可用状态
     * 返回任一托盘实现是否创建成功
     */
    boolean available() {
        return available;
    }

    /**
     * 同步游戏状态
     * 按游戏运行状态更新首项文字，并在运行期间禁用宠物与设置入口
     */
    void setGameRunning(boolean running) {
        if (awtTray != null) {
            awtTray.setGameRunning(running);
        }
    }

    /**
     * 设置是否可以开始游戏
     */
    void setCanStart(boolean value) {
        if (awtTray != null) {
            awtTray.setCanStart(value);
        }
    }

    /**
     * 切换调试入口
     */
    void setDebugEnabled(boolean enabled) {
        if (awtTray != null) {
            awtTray.setDebugEnabled(enabled);
        }
    }

    /**
     * 应用界面语言
     */
    void applyLanguage() {
        if (awtTray != null) {
            awtTray.applyLanguage();
        }
    }

    /**
     * 释放托盘资源
     * 关闭托盘实现并移除图标
     */
    void dispose() {
        if (awtTray != null) {
            awtTray.dispose();
        }
    }

    /**
     * 计算菜单高度
     * 按是否显示调试项汇总各菜单项高度与内边距
     */
    private static double menuHeightFor(boolean debugEnabled) {
        return MENU_ITEM_HEIGHT * (debugEnabled ? 6 : 5) + MENU_PADDING * 2 + MENU_BORDER * 2;
    }

    /**
     * AWT 系统托盘实现
     *
     * 用于 Windows 以及不支持 StatusNotifierItem 的 Linux 桌面。
     * 右键菜单使用独立的透明舞台而不是带隐藏所有者的 Popup，避免 KDE 显示无标题空窗口。
     */
    private static final class AwtTray {
        // 显示管理窗口的回调
        private final Runnable showWindow;
        // 开始或结束游戏的回调
        private final Runnable toggleGame;
        // 打开桌面实体窗口的回调
        private final Runnable openEntities;
        // 打开设置窗口的回调
        private final Runnable openSettings;
        // 打开调试窗口的回调
        private final Runnable openDebug;
        // 退出程序的回调
        private final Runnable exitProcess;

        // 系统托盘图标
        private TrayIcon trayIcon;
        // 菜单舞台
        private Stage menuStage;
        // 菜单根面板
        private VBox panel;
        // 菜单项
        private MenuRow showRow;
        private MenuRow gameRow;
        private MenuRow entitiesRow;
        private MenuRow settingsRow;
        private MenuRow debugRow;
        private MenuRow exitRow;
        // 托盘是否创建成功
        private boolean available;

        // 游戏是否正在运行
        private boolean gameRunning;
        // 当前是否存在启用的实体
        private boolean canStart = true;
        // 是否显示调试项
        @SuppressWarnings("unused")
        private boolean debugEnabled;
        // 当前菜单高度
        private double menuHeight = menuHeightFor(false);
        // 上次左键显示窗口的时间
        private long lastShowMillis;
        // 上次右键弹出菜单的时间
        private long lastMenuMillis;

        AwtTray(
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
            if (!buildMenu() || !installTrayIcon()) {
                dispose();
                this.available = false;
            } else {
                this.available = true;
            }
        }

        /**
         * 构建菜单舞台与菜单项
         * 必须在界面线程调用，TrayService 在主程序启动时创建
         */
        private boolean buildMenu() {
            try {
                showRow = new MenuRow(Lang.t("显示管理窗口", "Show manager"), showWindow);
                gameRow = new MenuRow(Lang.t("开始游戏", "Start game"), toggleGame);
                entitiesRow = new MenuRow(Lang.t("桌面实体", "Desktop entities"), openEntities);
                settingsRow = new MenuRow(Lang.t("设置", "Settings"), openSettings);
                debugRow = new MenuRow(Lang.t("日志", "Log"), openDebug);
                debugRow.setVisible(false);
                debugRow.setManaged(false);
                exitRow = new MenuRow(Lang.t("退出", "Exit"), exitProcess);

                panel = new VBox(showRow, gameRow, entitiesRow, settingsRow, debugRow, exitRow);
                panel.setPadding(new Insets(MENU_PADDING));
                panel.setBackground(new Background(
                    new BackgroundFill(Color.WHITE, new CornerRadii(10), Insets.EMPTY)
                ));
                panel.setBorder(new Border(new BorderStroke(
                    MENU_BORDER_COLOR,
                    BorderStrokeStyle.SOLID,
                    new CornerRadii(10),
                    new BorderWidths(MENU_BORDER)
                )));
                panel.setStyle("-fx-font-family: '" + Fonts.uiFamily() + "'; -fx-font-size: 14px;");
                panel.setFocusTraversable(true);
                updateMenuSize();

                menuStage = new Stage(StageStyle.TRANSPARENT);
                menuStage.setTitle("ScreenWolfTrayMenu-" + System.identityHashCode(this));
                menuStage.setAlwaysOnTop(true);
                menuStage.setResizable(false);
                Scene scene = new Scene(panel, Color.TRANSPARENT);
                scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
                    if (event.getCode() == KeyCode.ESCAPE) {
                        hideMenu();
                        event.consume();
                    }
                });
                menuStage.setScene(scene);
                menuStage.focusedProperty().addListener((observable, wasFocused, focused) -> {
                    if (!focused && menuStage.isShowing()) {
                        hideMenu();
                    }
                });
                menuStage.setOnCloseRequest(event -> {
                    event.consume();
                    hideMenu();
                });
                return true;
            } catch (Throwable error) {
                System.err.println("[screenwolf] 构建托盘菜单失败：" + error);
                return false;
            }
        }

        /**
         * 安装 AWT 托盘图标
         * 系统不支持托盘或添加失败时返回 false
         */
        private boolean installTrayIcon() {
            try {
                if (!SystemTray.isSupported()) {
                    return false;
                }
                TrayIcon icon = new TrayIcon(Assets.trayImage(), AppInfo.name());
                icon.setImageAutoSize(true);
                icon.addMouseListener(new MouseAdapter() {
                    /**
                     * 处理鼠标释放
                     * 把释放事件交给托盘点击处理
                     */
                    @Override
                    public void mouseReleased(MouseEvent event) {
                        handleTrayClick(event);
                    }

                    /**
                     * 处理鼠标点击
                     * 把点击事件交给托盘点击处理
                     */
                    @Override
                    public void mouseClicked(MouseEvent event) {
                        handleTrayClick(event);
                    }
                });
                SystemTray.getSystemTray().add(icon);
                trayIcon = icon;
                return true;
            } catch (AWTException | RuntimeException | LinkageError error) {
                System.err.println("[screenwolf] 系统托盘不可用：" + error);
                return false;
            }
        }

        /**
         * 更新菜单面板尺寸
         */
        private void updateMenuSize() {
            if (panel == null) {
                return;
            }
            panel.setMinSize(MENU_WIDTH, menuHeight);
            panel.setPrefSize(MENU_WIDTH, menuHeight);
            panel.setMaxSize(MENU_WIDTH, menuHeight);
        }

        /**
         * 同步游戏状态
         */
        void setGameRunning(boolean running) {
            gameRunning = running;
            Runnable update = this::applyState;
            if (Platform.isFxApplicationThread()) {
                update.run();
            } else {
                Platform.runLater(update);
            }
        }

        /**
         * 同步是否可开始游戏
         */
        void setCanStart(boolean value) {
            canStart = value;
            Runnable update = this::applyState;
            if (Platform.isFxApplicationThread()) {
                update.run();
            } else {
                Platform.runLater(update);
            }
        }

        /**
         * 同步调试入口
         */
        void setDebugEnabled(boolean enabled) {
            debugEnabled = enabled;
            Runnable update = () -> {
                if (debugRow == null) {
                    return;
                }
                debugRow.setVisible(enabled);
                debugRow.setManaged(enabled);
                debugRow.setEnabled(true);
                menuHeight = menuHeightFor(enabled);
                updateMenuSize();
                if (menuStage != null && menuStage.isShowing()) {
                    hideMenu();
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
         */
        void applyLanguage() {
            Runnable update = () -> {
                if (gameRow == null) {
                    return;
                }
                showRow.setText(Lang.t("显示管理窗口", "Show manager"));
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
         * 应用菜单项状态
         */
        private void applyState() {
            if (showRow == null) {
                return;
            }
            showRow.setEnabled(true);
            if (gameRow != null) {
                gameRow.setText(Lang.t(gameRunning ? "结束游戏" : "开始游戏", gameRunning ? "End game" : "Start game"));
                gameRow.setEnabled(gameRunning || canStart);
            }
            if (entitiesRow != null) {
                entitiesRow.setEnabled(!gameRunning);
            }
            if (settingsRow != null) {
                settingsRow.setEnabled(!gameRunning);
            }
            if (debugRow != null) {
                debugRow.setEnabled(true);
            }
            if (exitRow != null) {
                exitRow.setEnabled(true);
            }
        }

        /**
         * 释放托盘资源
         */
        void dispose() {
            hideMenu();
            if (trayIcon != null) {
                try {
                    SystemTray.getSystemTray().remove(trayIcon);
                } catch (RuntimeException ignored) {
                    // 系统托盘已不可用时忽略
                }
                trayIcon = null;
            }
            if (menuStage != null) {
                menuStage.close();
                menuStage = null;
            }
        }

        /**
         * 处理托盘点击
         * 左键显示管理窗口，右键弹出菜单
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
         */
        private void hideMenu() {
            if (menuStage != null && menuStage.isShowing()) {
                menuStage.hide();
            }
        }

        /**
         * 执行菜单动作
         * 先隐藏菜单，再在界面线程执行动作
         */
        private void runMenuAction(Runnable action) {
            hideMenu();
            Platform.runLater(action);
        }

        /**
         * 弹出托盘菜单
         * 在鼠标位置附近弹出，越界时翻转到鼠标左上方并限制在屏幕边距内，重复请求则收起菜单
         */
        private void showMenu() {
            if (menuStage == null) {
                return;
            }
            Point point = MouseInfo.getPointerInfo() == null
                ? new Point(0, 0)
                : MouseInfo.getPointerInfo().getLocation();
            Platform.runLater(() -> {
                try {
                    if (menuStage.isShowing()) {
                        hideMenu();
                        return;
                    }
                    double[] position = menuPosition(point, screenBoundsAt(point), menuHeight);
                    updateMenuSize();
                    menuStage.sizeToScene();
                    menuStage.setX(position[0]);
                    menuStage.setY(position[1]);
                    menuStage.show();
                    menuStage.setX(position[0]);
                    menuStage.setY(position[1]);
                    menuStage.toFront();
                    menuStage.requestFocus();
                    panel.requestFocus();
                    if (LinuxWindow.available()) {
                        LinuxWindow.adopt(menuStage.getTitle(), LinuxWindow.Role.MENU);
                    }
                } catch (RuntimeException error) {
                    hideMenu();
                }
            });
        }

        /**
         * 查询屏幕可视区域
         */
        private static Rectangle2D screenBoundsAt(Point point) {
            List<Screen> screens = Screen.getScreensForRectangle(point.x, point.y, 1, 1);
            Screen screen = screens.isEmpty() ? Screen.getPrimary() : screens.get(0);
            return screen.getVisualBounds();
        }

        /**
         * 计算菜单位置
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
         * 菜单行
         *
         * 单个菜单项，支持整体禁用、悬停高亮与手型光标
         */
        private final class MenuRow extends Label {
            // 点击该菜单项时执行的动作
            @SuppressWarnings("unused")
            private final Runnable action;
            // 菜单项的逻辑可用状态
            private boolean enabled = true;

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
                setFont(Fonts.ui(14));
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
}
