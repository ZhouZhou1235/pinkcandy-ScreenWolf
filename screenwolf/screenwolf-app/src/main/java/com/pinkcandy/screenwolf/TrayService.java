package com.pinkcandy.screenwolf;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.awt.AWTException;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * 系统托盘
 */
final class TrayService {
    private final TrayIcon trayIcon;
    private final ContextMenu menu;
    @SuppressWarnings("unused")
    private final Runnable showWindow;
    @SuppressWarnings("unused")
    private final Runnable exitProcess;
    private final boolean available;

    private Stage popupOwner;
    private long lastRequestMillis;

    TrayService(Runnable showWindow, Runnable exitProcess) {
        this.showWindow = showWindow;
        this.exitProcess = exitProcess;

        boolean supported = SystemTray.isSupported();
        if (!supported) {
            this.trayIcon = null;
            this.menu = null;
            this.available = false;
            return;
        }

        menu = new ContextMenu();
        MenuItem show = new MenuItem("显示窗口");
        show.setOnAction(event -> runMenuAction(showWindow));
        MenuItem exit = new MenuItem("结束进程");
        exit.setOnAction(event -> runMenuAction(exitProcess));
        menu.getItems().addAll(show, exit);
        menu.setStyle("-fx-font-family: 'Microsoft YaHei UI'; -fx-font-size: 13px;");
        menu.setOnHidden(event -> closeOwnerLater());

        TrayIcon icon = new TrayIcon(Assets.trayImage(), "屏幕有狼");
        icon.setImageAutoSize(true);
        icon.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1 || event.getButton() == MouseEvent.BUTTON3) {
                    requestMenu();
                }
            }

            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getButton() == MouseEvent.BUTTON1 || event.getButton() == MouseEvent.BUTTON3) {
                    requestMenu();
                }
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

    boolean available() {
        return available;
    }

    void dispose() {
        if (menu != null) {
            menu.hide();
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

    /** 先收起菜单，再等到当前事件处理结束执行动作，避免在弹窗收起过程中显示窗口。 */
    private void runMenuAction(Runnable action) {
        if (menu != null) {
            menu.hide();
        }
        Platform.runLater(action);
    }

    private void closeOwnerLater() {
        Stage owner = popupOwner;
        popupOwner = null;
        if (owner != null) {
            Platform.runLater(owner::close);
        }
    }

    private void requestMenu() {
        long now = System.currentTimeMillis();
        if (now - lastRequestMillis < 300) {
            return;
        }
        lastRequestMillis = now;
        showMenu();
    }

    private void showMenu() {
        if (menu == null) {
            return;
        }
        Point point = MouseInfo.getPointerInfo() == null
            ? new Point(0, 0)
            : MouseInfo.getPointerInfo().getLocation();
        Platform.runLater(() -> {
            if (menu.isShowing()) {
                menu.hide();
                return;
            }
            if (popupOwner != null) {
                Stage stale = popupOwner;
                popupOwner = null;
                stale.close();
            }
            Stage owner = new Stage(StageStyle.UTILITY);
            owner.setScene(new Scene(new StackPane(), 1, 1));
            owner.setX(-10000);
            owner.setY(-10000);
            owner.setOpacity(0.01);
            owner.show();
            popupOwner = owner;
            try {
                menu.show(owner, point.x, point.y);
            } catch (RuntimeException e) {
                popupOwner = null;
                owner.close();
            }
        });
    }
}
