package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.Assets;
import com.pinkcandy.screenwolf.Fonts;
import com.pinkcandy.screenwolf.Lang;
import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;

import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.net.URL;
import java.util.stream.Collectors;

/**
 * 宠物信息窗口
 *
 * <p>原始显示宠物配置文件与存档键值内容。</p>
 */
final class PetInfoWindow {
    // 当前打开的信息窗口
    private Stage stage;

    /**
     * 打开信息窗口
     * 按原始键值格式显示配置文件与存档内容
     */
    void show(PetDescriptor descriptor, PetConfig config, PetStorage storage) {
        if (isShowing()) {
            requestFocus();
            return;
        }
        Stage dialog = new Stage();
        dialog.setTitle(Lang.t("文件信息", "File info"));
        Assets.applyIcon(dialog);
        dialog.setAlwaysOnTop(true);
        dialog.setResizable(true);
        dialog.setMinWidth(420);
        dialog.setMinHeight(360);

        String configSource = descriptor.source() == null
            ? Lang.t("内置资源", "Built-in resource")
            : descriptor.source().toString();
        Label configTitle = new Label(Lang.t("配置文件：", "Config file: ") + "pet.properties（" + configSource + "）");
        configTitle.getStyleClass().add("field-title");
        TextArea configArea = readOnlyArea(configRaw(config), 10);

        Label storageTitle = new Label(
            Lang.t("存档文件：", "Save file: ") + "save/" + descriptor.id() + ".properties"
        );
        storageTitle.getStyleClass().add("field-title");
        TextArea storageArea = readOnlyArea(storageRaw(storage), 10);

        VBox root = new VBox(8, configTitle, configArea, storageTitle, storageArea);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("page");
        root.getStyleClass().add("root");
        root.setStyle("-fx-font-family: '" + Fonts.uiFamily() + "';");

        Scene scene = new Scene(root, 560, 620);
        URL css = PetInfoWindow.class.getResource("/theme.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        dialog.setScene(scene);
        dialog.setOnHidden(event -> {
            if (stage == dialog) {
                stage = null;
            }
        });
        dialog.centerOnScreen();
        dialog.show();
        stage = dialog;
    }

    /**
     * 生成配置文件原文
     * 按配置键排序后逐行输出 key=value
     */
    private static String configRaw(PetConfig config) {
        if (config == null) {
            return "";
        }
        return config.keys().stream()
            .sorted()
            .map(key -> key + "=" + config.get(key, ""))
            .collect(Collectors.joining("\n"));
    }

    /**
     * 生成存档键值原文
     * 按存档实际存在的键排序后逐行输出，值中的换行按 properties 文件转义形式显示
     */
    private static String storageRaw(PetStorage storage) {
        if (storage == null) {
            return "";
        }
        return storage.keys().stream()
            .sorted()
            .map(key -> key + "=" + escapeValue(storage.get(key, "")))
            .collect(Collectors.joining("\n"));
    }

    /**
     * 转义存档值
     * 把换行、回车与反斜杠转成 properties 文件中常见的转义形式
     */
    private static String escapeValue(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\r", "\\r")
            .replace("\n", "\\n");
    }

    /**
     * 创建只读文本区域
     * 允许滚动与复制但不可编辑
     */
    private static TextArea readOnlyArea(String text, int rows) {
        TextArea area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefRowCount(rows);
        area.setPrefColumnCount(42);
        area.setMaxWidth(Double.MAX_VALUE);
        area.setStyle("-fx-font-size: 12px; -fx-font-family: '" + Fonts.monoFamily() + "';");
        return area;
    }

    /**
     * 判断信息窗口是否正在显示
     */
    boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    /**
     * 把信息窗口提到最前
     */
    void requestFocus() {
        if (stage != null) {
            stage.toFront();
            stage.requestFocus();
        }
    }

    /**
     * 关闭信息窗口
     */
    void close() {
        if (stage != null) {
            stage.close();
            stage = null;
        }
    }
}
