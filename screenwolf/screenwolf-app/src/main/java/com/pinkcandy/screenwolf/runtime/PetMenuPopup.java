package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.Fonts;
import com.pinkcandy.screenwolf.Lang;
import com.pinkcandy.screenwolf.api.pet.FollowFeature;
import com.pinkcandy.screenwolf.api.view.PetMenuActions;
import com.pinkcandy.screenwolf.api.view.ScreenArea;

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
import javafx.stage.Window;

import java.util.List;

/**
 * 宠物右键菜单
 *
 * <p>与托盘菜单同样式的弹出菜单，按宠物四周定位，支持多语言与调试模式菜单项过滤。
 * 菜单使用独立的透明无边框舞台而不是带隐藏所有者的 Popup，避免 KDE 把隐藏所有者显示成无标题空窗口。</p>
 */
final class PetMenuPopup implements AutoCloseable {
    // 菜单面板宽度，与托盘菜单一致
    private static final double MENU_WIDTH = 208;
    // 单个菜单项高度，与托盘菜单一致
    private static final double MENU_ITEM_HEIGHT = 42;
    // 菜单面板内边距
    private static final double MENU_PADDING = 6;
    // 菜单边框宽度
    private static final double MENU_BORDER = 1;
    // 菜单与宠物、屏幕边缘之间保留的间距
    private static final double SCREEN_MARGIN = 8;

    // 菜单文字颜色，与托盘菜单一致
    private static final Color MENU_TEXT = Color.web("#183E8B");
    // 菜单边框颜色，与托盘菜单一致
    private static final Color MENU_BORDER_COLOR = Color.web("#EBDB8C");
    // 菜单项悬停时的背景，与托盘菜单一致
    private static final Background MENU_HOVER = new Background(
        new BackgroundFill(Color.web("#175CE6", 0.10), new CornerRadii(6), Insets.EMPTY)
    );

    // 菜单舞台
    private final Stage menuStage;
    // 菜单根面板
    private final VBox panel = new VBox();
    // 是否已经设置过属主窗口
    private boolean ownerInitialized;

    /**
     * 创建宠物右键菜单
     * 按托盘菜单样式构建面板，并启用失焦自动隐藏与 Esc 收起
     */
    PetMenuPopup() {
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

        menuStage = new Stage(StageStyle.TRANSPARENT);
        menuStage.setTitle("ScreenWolfPetMenu-" + System.identityHashCode(this));
        menuStage.setAlwaysOnTop(true);
        menuStage.setResizable(false);
        Scene scene = new Scene(panel, Color.TRANSPARENT);
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                hide();
                event.consume();
            }
        });
        menuStage.setScene(scene);
        menuStage.focusedProperty().addListener((observable, wasFocused, focused) -> {
            if (!focused && menuStage.isShowing()) {
                hide();
            }
        });
        menuStage.setOnCloseRequest(event -> {
            event.consume();
            hide();
        });
    }

    /**
     * 显示宠物菜单
     * 使用当前系统语言生成菜单项，调试模式下才包含“信息”，并在宠物四周选择能完整显示的位置。
     * 菜单以宠物窗口为属主，不再创建隐藏所有者窗口
     */
    void show(
        Window owner,
        double petX,
        double petY,
        double petWidth,
        double petHeight,
        ScreenArea workArea,
        PetMenuActions actions,
        boolean debug
    ) {
        if (actions == null || owner == null || !owner.isShowing()) {
            return;
        }
        if (menuStage.isShowing()) {
            menuStage.hide();
        }
        if (!ownerInitialized) {
            menuStage.initOwner(owner);
            ownerInitialized = true;
        }

        panel.getChildren().clear();
        int itemCount = 0;
        // Linux 下无法稳定获取全局鼠标位置，不显示跟随我菜单项
        if (FollowFeature.isSupported()) {
            panel.getChildren().add(createRow(Lang.t("跟随我", "Follow me"), actions::toggleFollow));
            itemCount++;
        }
        panel.getChildren().add(createRow(Lang.t("气泡文字", "Bubble text"), actions::openBubbleSettings));
        itemCount++;
        if (debug) {
            panel.getChildren().add(createRow(Lang.t("信息", "Info"), actions::openInfo));
            itemCount++;
        }
        double height = MENU_ITEM_HEIGHT * itemCount + MENU_PADDING * 2 + MENU_BORDER * 2;
        panel.setMinSize(MENU_WIDTH, height);
        panel.setPrefSize(MENU_WIDTH, height);
        panel.setMaxSize(MENU_WIDTH, height);

        double[] position = positionAround(petX, petY, petWidth, petHeight, workArea, MENU_WIDTH, height);
        try {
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
            hide();
        }
    }

    /**
     * 计算菜单位置
     * 依次尝试正下方、正上方、右侧、左侧，返回第一个能完整放进工作区的位置；
     * 四周都放不下时退化为正下方并夹紧到工作区边界
     */
    private static double[] positionAround(
        double petX,
        double petY,
        double petWidth,
        double petHeight,
        ScreenArea workArea,
        double menuWidth,
        double menuHeight
    ) {
        double minX;
        double minY;
        double maxX;
        double maxY;
        if (workArea != null && !workArea.isEmpty()) {
            minX = workArea.x();
            minY = workArea.y();
            maxX = workArea.maxX();
            maxY = workArea.maxY();
        } else {
            Rectangle2D bounds = screenBoundsAt(petX + petWidth / 2.0, petY + petHeight / 2.0);
            minX = bounds.getMinX();
            minY = bounds.getMinY();
            maxX = bounds.getMaxX();
            maxY = bounds.getMaxY();
        }

        double margin = SCREEN_MARGIN;
        double centeredX = petX + (petWidth - menuWidth) / 2.0;
        double centeredY = petY + (petHeight - menuHeight) / 2.0;
        double belowY = petY + petHeight + margin;
        double aboveY = petY - menuHeight - margin;
        double rightX = petX + petWidth + margin;
        double leftX = petX - menuWidth - margin;

        double clampedBelowX = clamp(centeredX, minX, maxX - menuWidth);
        double clampedSideY = clamp(centeredY, minY, maxY - menuHeight);

        if (belowY >= minY && belowY + menuHeight <= maxY) {
            return new double[] {clampedBelowX, belowY};
        }
        if (aboveY >= minY && aboveY + menuHeight <= maxY) {
            return new double[] {clampedBelowX, aboveY};
        }
        if (rightX >= minX && rightX + menuWidth <= maxX) {
            return new double[] {rightX, clampedSideY};
        }
        if (leftX >= minX && leftX + menuWidth <= maxX) {
            return new double[] {leftX, clampedSideY};
        }
        double fallbackY = belowY + menuHeight <= maxY ? belowY : aboveY;
        return new double[] {
            clampedBelowX,
            clamp(fallbackY, minY, maxY - menuHeight)
        };
    }

    /**
     * 把数值限制在给定上下界之间
     */
    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }

    /**
     * 查询屏幕可视区域
     * 定位坐标所在屏幕，找不到时退回主屏幕
     */
    private static Rectangle2D screenBoundsAt(double x, double y) {
        List<Screen> screens = Screen.getScreensForRectangle(x, y, 1, 1);
        Screen screen = screens.isEmpty() ? Screen.getPrimary() : screens.get(0);
        return screen.getVisualBounds();
    }

    /**
     * 判断菜单是否显示中
     */
    boolean isShowing() {
        return menuStage.isShowing();
    }

    /**
     * 隐藏菜单
     */
    void hide() {
        if (menuStage.isShowing()) {
            menuStage.hide();
        }
    }

    /**
     * 关闭菜单并释放窗口
     */
    @Override
    public void close() {
        hide();
        menuStage.close();
    }

    /**
     * 创建单个菜单项
     * 使用与托盘菜单相同的字体、内边距、悬停高亮与点击行为
     */
    private Label createRow(String text, Runnable action) {
        Label row = new Label(text);
        row.setMinWidth(0);
        row.setMaxWidth(Double.MAX_VALUE);
        row.setMinHeight(MENU_ITEM_HEIGHT);
        row.setPrefHeight(MENU_ITEM_HEIGHT);
        row.setMaxHeight(MENU_ITEM_HEIGHT);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 14, 0, 14));
        row.setFont(Fonts.ui(14));
        row.setTextFill(MENU_TEXT);
        row.setCursor(Cursor.HAND);
        row.setFocusTraversable(false);
        row.setOnMouseEntered(event -> row.setBackground(MENU_HOVER));
        row.setOnMouseExited(event -> row.setBackground(Background.EMPTY));
        row.setOnMouseClicked(event -> {
            hide();
            if (action != null) {
                Platform.runLater(action);
            }
        });
        return row;
    }
}
