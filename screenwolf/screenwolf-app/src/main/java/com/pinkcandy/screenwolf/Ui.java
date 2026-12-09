package com.pinkcandy.screenwolf;

import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import java.net.URL;

/**
 * 统一的界面样式与小组件，避免每个窗口各写一套内联样式。
 */
final class Ui {
    static final double ICON_LARGE = 24;
    static final double ICON_MEDIUM = 18;
    static final double ICON_SMALL = 16;

    static final Color ACCENT = Color.web("#2F5BE3");
    static final Color WHITE = Color.WHITE;
    static final Color SECONDARY_ICON = Color.web("#394254");
    static final Color MUTED_ICON = Color.web("#6E7688");
    static final Color DANGER = Color.web("#C33D52");

    private Ui() {
    }

    /** 给窗口应用统一主题。 */
    static void apply(Scene scene) {
        URL css = Ui.class.getResource("/theme.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
    }

    static Label title(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("title");
        return label;
    }

    static Label fieldTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-title");
        return label;
    }

    static Label fieldHint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-hint");
        label.setWrapText(true);
        return label;
    }

    static Label meta(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("meta");
        return label;
    }

    static Button primary(String text, String icon) {
        return primary(text, icon, ICON_MEDIUM);
    }

    static Button primary(String text, String icon, double iconSize) {
        return button(text, icon, WHITE, "primary-button", iconSize);
    }

    static Button secondary(String text, String icon) {
        return secondary(text, icon, ICON_MEDIUM);
    }

    static Button secondary(String text, String icon, double iconSize) {
        return button(text, icon, SECONDARY_ICON, "secondary-button", iconSize);
    }

    static Button ghost(String text, String icon) {
        return ghost(text, icon, ICON_MEDIUM);
    }

    static Button ghost(String text, String icon, double iconSize) {
        return button(text, icon, MUTED_ICON, "ghost-button", iconSize);
    }

    static Button danger(String text, String icon) {
        return danger(text, icon, ICON_MEDIUM);
    }

    static Button danger(String text, String icon, double iconSize) {
        return button(text, icon, DANGER, "danger-button", iconSize);
    }

    private static Button button(String text, String icon, Color tint, String styleClass, double iconSize) {
        Button button = new Button(text);
        button.getStyleClass().add(styleClass);
        if (icon != null) {
            ImageView view = Assets.icon(icon, iconSize, tint);
            if (view != null) {
                button.setGraphic(view);
            }
        }
        button.setGraphicTextGap(9);
        return button;
    }

    static HBox header(String iconName, String titleText) {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);

        if (iconName != null) {
            ImageView icon = Assets.icon(iconName, ICON_LARGE, ACCENT);
            if (icon != null) {
                StackPane wrap = new StackPane(icon);
                wrap.getStyleClass().add("header-icon");
                header.getChildren().add(wrap);
            }
        }
        header.getChildren().add(title(titleText));
        return header;
    }

    static Region spacer() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    static Region divider() {
        Region region = new Region();
        region.getStyleClass().add("divider");
        return region;
    }
}
