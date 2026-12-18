package com.pinkcandy.screenwolf;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 界面工具
 *
 * 集中定义管理界面的窗口尺寸、配色与样式类，并提供布局与控件工厂。
 * <p>这里只负责外观，不绑定业务逻辑，事件由各窗口自行挂载。</p>
 */
final class Ui {
    // 管理窗口的默认宽度
    static final double MANAGER_WIDTH = 800;
    // 管理窗口的默认高度
    static final double MANAGER_HEIGHT = 600;
    // 面板类窗口的默认宽度
    static final double PANEL_WIDTH = 1200;
    // 面板类窗口的默认高度
    static final double PANEL_HEIGHT = 800;

    // 品牌标识的显示宽度
    static final double LOGO_WIDTH = 360;

    // 页面内容允许的最小宽度
    static final double CONTENT_MIN_WIDTH = 600;
    // 页面内容允许的最大宽度
    static final double CONTENT_MAX_WIDTH = 1000;

    // 窗口允许缩放的最小宽度
    static final double WINDOW_MIN_WIDTH = 650;

    // 大号图标与主按钮图标的边长
    static final double ICON_LARGE = 42;
    // 普通按钮内图标的边长
    static final double ICON_BUTTON = 28;

    // 主题强调色
    static final Color ACCENT = Color.web("#2F5BE3");
    // 主按钮使用的前景白色
    static final Color WHITE = Color.WHITE;
    // 次级按钮图标的深灰色
    static final Color SECONDARY_ICON = Color.web("#394254");
    // 弱化按钮图标的灰色
    static final Color MUTED_ICON = Color.web("#6E7688");
    // 危险操作使用的红色
    static final Color DANGER = Color.web("#C33D52");

    // 自定义 CSS 文件的临时 URL，为空表示未设置自定义样式
    private static String customCssUrl;

    /**
     * 创建实例
     * 私有构造方法，该类型只提供静态工厂方法
     */
    private Ui() {
    }

    /**
     * 设置自定义样式
     * 把用户填写的 CSS 文本写入临时样式文件并记住其 URL，之后创建的场景都会加载它。
     * 传入空白文本时清除自定义样式
     */
    static void setCustomCss(String css) {
        customCssUrl = null;
        if (css == null || css.isBlank()) {
            return;
        }
        try {
            Path file = Files.createTempFile("screenwolf-custom-", ".css");
            file.toFile().deleteOnExit();
            Files.writeString(file, css, StandardCharsets.UTF_8);
            customCssUrl = file.toUri().toString();
        } catch (IOException e) {
            System.err.println("[screenwolf] 无法写入自定义样式：" + e.getMessage());
        }
    }

    /**
     * 应用主题样式
     * 为场景加载主题样式表与自定义样式表，样式表缺失时忽略
     */
    static void apply(Scene scene) {
        URL css = Ui.class.getResource("/theme.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        if (customCssUrl != null) {
            scene.getStylesheets().add(customCssUrl);
        }
        // 主题里的字体在 Windows 与 Linux 上不一定同时存在，这里把当前系统可用的字体写到根节点并向下继承
        if (scene.getRoot() != null) {
            String existing = scene.getRoot().getStyle();
            String fontStyle = "-fx-font-family: '" + Fonts.uiFamily() + "';";
            scene.getRoot().setStyle(existing == null || existing.isBlank() ? fontStyle : existing + ";" + fontStyle);
        }
    }

    /**
     * 创建主标题
     * 页面顶部的大号标题标签
     */
    static Label title(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("title");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    /**
     * 创建设置项标题
     * 设置项上方的小标题标签
     */
    static Label fieldTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-title");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    /**
     * 创建设置项提示
     * 文本过长时自动换行
     */
    static Label fieldHint(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-hint");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    /**
     * 创建元信息标签
     * 弱化显示作者、版本等附加信息
     */
    static Label meta(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("meta");
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    /**
     * 创建主按钮
     * 使用默认图标尺寸
     */
    static Button primary(String text, String icon) {
        return primary(text, icon, ICON_BUTTON);
    }

    /**
     * 创建主按钮
     * 使用白色图标
     */
    static Button primary(String text, String icon, double iconSize) {
        return button(text, icon, WHITE, "primary-button", iconSize);
    }

    /**
     * 创建次级按钮
     * 使用默认图标尺寸
     */
    static Button secondary(String text, String icon) {
        return secondary(text, icon, ICON_BUTTON);
    }

    /**
     * 创建次级按钮
     * 使用深灰色图标
     */
    static Button secondary(String text, String icon, double iconSize) {
        return button(text, icon, SECONDARY_ICON, "secondary-button", iconSize);
    }

    /**
     * 创建弱化按钮
     * 使用默认图标尺寸
     */
    static Button ghost(String text, String icon) {
        return ghost(text, icon, ICON_BUTTON);
    }

    /**
     * 创建弱化按钮
     * 使用灰色图标
     */
    static Button ghost(String text, String icon, double iconSize) {
        return button(text, icon, MUTED_ICON, "ghost-button", iconSize);
    }

    /**
     * 创建危险按钮
     * 使用默认图标尺寸
     */
    static Button danger(String text, String icon) {
        return danger(text, icon, ICON_BUTTON);
    }

    /**
     * 创建危险按钮
     * 使用红色图标
     */
    static Button danger(String text, String icon, double iconSize) {
        return button(text, icon, DANGER, "danger-button", iconSize);
    }

    /**
     * 组装按钮
     * 按文案、图标、着色和样式类组装按钮，图标加载失败时只保留文字
     */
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

    /**
     * 创建页头
     * 带图标和标题，图标放在圆角底色卡片中；图标缺失时只保留标题
     */
    static HBox header(String iconName, String titleText) {
        return header(iconName, titleText, true);
    }

    /**
     * 创建无底色页头
     * 图标直接展示，不使用圆角卡片背景；图标缺失时只保留标题
     */
    static HBox headerPlain(String iconName, String titleText) {
        return header(iconName, titleText, false);
    }

    /**
     * 创建页头
     * framed 为真时给图标加上圆角底色卡片，否则直接展示图标
     */
    private static HBox header(String iconName, String titleText, boolean framed) {
        HBox header = new HBox(16);
        header.setAlignment(Pos.CENTER_LEFT);

        if (iconName != null) {
            ImageView icon = Assets.icon(iconName, ICON_LARGE, ACCENT);
            if (icon != null) {
                if (framed) {
                    StackPane wrap = new StackPane(icon);
                    wrap.getStyleClass().add("header-icon");
                    header.getChildren().add(wrap);
                } else {
                    header.getChildren().add(icon);
                }
            }
        }
        header.getChildren().add(title(titleText));
        return header;
    }

    /**
     * 创建页面容器
     * 内容居中并限制宽度区间
     */
    static StackPane page(Node content) {
        if (content instanceof Region region) {
            region.setMinWidth(CONTENT_MIN_WIDTH);
            region.setMaxWidth(CONTENT_MAX_WIDTH);
        }
        StackPane page = new StackPane(content);
        page.getStyleClass().add("page");
        StackPane.setAlignment(content, Pos.CENTER);
        return page;
    }

    /**
     * 创建可滚动页面
     * 把内容居中放入带纵向滚动条的滚动区域，窗口高度不足时自动出现滚动条
     */
    static ScrollPane scrollPage(Node content) {
        if (content instanceof Region region) {
            region.setMinWidth(CONTENT_MIN_WIDTH);
            region.setMaxWidth(CONTENT_MAX_WIDTH);
        }
        StackPane page = new StackPane(content);
        page.getStyleClass().add("page");
        StackPane.setAlignment(content, Pos.TOP_CENTER);

        ScrollPane scroll = new ScrollPane(page);
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        return scroll;
    }

    /**
     * 创建水平弹性空白
     * 在 HBox 中占满剩余宽度
     */
    static Region spacer() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    /**
     * 创建垂直弹性空白
     * 在 VBox 中占满剩余高度
     */
    static Region vspacer() {
        Region region = new Region();
        VBox.setVgrow(region, Priority.ALWAYS);
        return region;
    }

    /**
     * 创建分隔线
     * 水平分隔线
     */
    static Region divider() {
        Region region = new Region();
        region.getStyleClass().add("divider");
        return region;
    }
}
