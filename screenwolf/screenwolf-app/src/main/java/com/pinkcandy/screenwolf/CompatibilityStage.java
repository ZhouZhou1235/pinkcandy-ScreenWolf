package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 兼容说明窗口
 *
 * 展示游戏在非 Windows 系统上的兼容性说明，由管理窗口的“兼容说明”按钮打开。
 */
final class CompatibilityStage {
    // 说明窗口
    private final Stage stage = new Stage();
    // 页面标题
    private final Label titleLabel = new Label();
    // 说明正文
    private final TextArea textArea = new TextArea();
    // 关闭按钮
    private final Button closeButton = Ui.ghost(Lang.t("关闭", "Close"), null);

    /**
     * 创建实例
     * 构建只读说明文本与关闭按钮
     */
    CompatibilityStage(Window owner) {
        if (owner != null) {
            stage.initOwner(owner);
        }
        Assets.applyIcon(stage);
        stage.setResizable(true);
        stage.setMinWidth(420);
        stage.setMinHeight(280);

        titleLabel.getStyleClass().add("title");
        titleLabel.setWrapText(true);
        titleLabel.setMaxWidth(Double.MAX_VALUE);

        textArea.setEditable(false);
        textArea.setWrapText(true);
        textArea.setMaxWidth(Double.MAX_VALUE);
        textArea.setStyle("-fx-font-size: 14px; -fx-font-family: '" + Fonts.uiFamily() + "';");
        VBox.setVgrow(textArea, Priority.ALWAYS);

        closeButton.setOnAction(event -> stage.hide());
        HBox buttons = new HBox(10, Ui.spacer(), closeButton);
        buttons.setAlignment(javafx.geometry.Pos.CENTER_RIGHT);

        VBox root = new VBox(12, titleLabel, textArea, buttons);
        root.setPadding(new Insets(20));
        root.getStyleClass().add("page");
        root.getStyleClass().add("root");
        Scene scene = new Scene(root, 640, 420);
        Ui.apply(scene);
        stage.setScene(scene);
        applyLanguage();
    }

    /**
     * 应用当前界面语言
     * 同步刷新窗口标题、页面标题、说明正文与关闭按钮文字
     */
    void applyLanguage() {
        stage.setTitle(Lang.t("兼容说明", "Compatibility notes"));
        titleLabel.setText(Lang.t("兼容说明", "Compatibility notes"));
        textArea.setText(content());
        closeButton.setText(Lang.t("关闭", "Close"));
    }

    /**
     * 生成兼容说明文本
     * 按当前界面语言输出说明内容
     */
    private static String content() {
        String title = Lang.t("兼容说明", "Compatibility notes");
        String intro = Lang.t(
            "本游戏在Windows系统下完整运行，下面作出适配其它操作系统的兼容说明。",
            "This game runs fully on Windows. Below are compatibility notes for other operating systems."
        );
        String linuxTitle = Lang.t("对于Linux：", "For Linux:");
        String line1 = Lang.t(
            "1. 不设置托盘，关闭管理窗口视为结束程序。",
            "1. No tray icon is provided; closing the manager window ends the program."
        );
        String line2 = Lang.t(
            "2. 宠物的“跟随我”功能不可用",
            "2. The pet's \"Follow me\" feature is unavailable"
        );
        String line3 = Lang.t(
            "3. 添加实体的选择窗口使用javafx实现",
            "3. The entity picker dialog when adding entities is implemented with JavaFX"
        );
        return title + "\n" + intro + "\n" + linuxTitle + "\n" + line1 + "\n" + line2 + "\n" + line3;
    }

    /**
     * 显示窗口
     * 窗口已显示时提到最前
     */
    void show() {
        stage.show();
        stage.toFront();
    }

    /**
     * 关闭窗口
     */
    void close() {
        stage.close();
    }
}
