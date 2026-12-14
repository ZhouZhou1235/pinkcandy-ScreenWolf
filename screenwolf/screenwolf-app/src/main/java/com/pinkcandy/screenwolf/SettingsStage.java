package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 设置窗口
 *
 * 编辑宠物缩放、动画速度、置顶、启动后关闭管理窗口、调试开关与界面语言。
 * 保存时把新配置写入配置文件并回调调用方，取消则直接关闭窗口。
 */
final class SettingsStage {
    // 设置窗口
    private final Stage stage = new Stage();
    // 配置文件路径，保存时写回该文件
    private final Path settingsFile;
    // 保存成功后的回调，接收新配置
    private final Consumer<AppSettings> onSaved;
    // 打开窗口时的配置，用于沿用本窗口未修改的字段
    private final AppSettings originalSettings;

    // 宠物缩放滑块
    private final Slider scaleSlider;
    // 动画速度滑块
    private final Slider speedSlider;
    // 是否始终置顶
    private final CheckBox alwaysOnTop;
    // 开始游戏后是否关闭管理窗口
    private final CheckBox closeManagerOnStart;
    // 是否启用调试入口
    private final CheckBox debugCheck;
    // 界面语言下拉框
    private final ComboBox<String> languageBox;

    /**
     * 创建实例
     * 构建窗口并初始化各控件，控件初值取自传入的配置
     */
    SettingsStage(
        Window owner,
        AppSettings settings,
        Path settingsFile,
        Consumer<AppSettings> onSaved
    ) {
        this.settingsFile = settingsFile;
        this.onSaved = onSaved;
        this.originalSettings = settings;

        scaleSlider = new Slider(
            AppSettings.MIN_PIXEL_SCALE,
            AppSettings.MAX_PIXEL_SCALE,
            settings.pixelScale()
        );
        scaleSlider.setSnapToTicks(true);
        scaleSlider.setShowTickMarks(false);
        scaleSlider.setShowTickLabels(false);
        scaleSlider.setMajorTickUnit(1);
        scaleSlider.setMinorTickCount(0);
        scaleSlider.setBlockIncrement(1);
        scaleSlider.setPrefWidth(320);
        scaleSlider.setMinWidth(200);

        speedSlider = new Slider(
            AppSettings.MIN_SPEED,
            AppSettings.MAX_SPEED,
            settings.animationSpeed()
        );
        speedSlider.setSnapToTicks(true);
        speedSlider.setShowTickMarks(false);
        speedSlider.setShowTickLabels(false);
        speedSlider.setMajorTickUnit(0.5);
        speedSlider.setMinorTickCount(1);
        speedSlider.setBlockIncrement(0.25);
        speedSlider.setPrefWidth(320);
        speedSlider.setMinWidth(200);

        alwaysOnTop = new CheckBox(Lang.t("启用", "Enabled"));
        alwaysOnTop.setSelected(settings.alwaysOnTop());

        closeManagerOnStart = new CheckBox(Lang.t("启用", "Enabled"));
        closeManagerOnStart.setSelected(settings.closeManagerOnStart());

        debugCheck = new CheckBox(Lang.t("启用", "Enabled"));
        debugCheck.setSelected(settings.isDebugEnabled());

        languageBox = new ComboBox<>();
        languageBox.getItems().addAll("简体中文", "繁體中文", "English");
        languageBox.setValue(languageLabel(Lang.current()));
        languageBox.setPrefWidth(150);

        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Lang.t("设置", "Settings"));
        stage.setResizable(true);
        stage.setMinWidth(Ui.WINDOW_MIN_WIDTH);
        stage.setMinHeight(460);
        Assets.applyIcon(stage);
        Scene scene = new Scene(buildContent(), Ui.PANEL_WIDTH, Ui.PANEL_HEIGHT);
        Ui.apply(scene);
        stage.setScene(scene);
    }

    /**
     * 显示窗口
     * 以模态方式显示并等待关闭
     */
    void show() {
        stage.showAndWait();
    }

    /**
     * 搭建设置页
     * 组织各项设置行与底部取消、保存按钮，返回带页面样式的根节点
     */
    private StackPane buildContent() {
        // 滑块右侧实时显示当前缩放值
        Label scaleValue = Ui.meta(formatScale(scaleSlider.getValue()));
        scaleValue.setMinWidth(70);
        scaleValue.setAlignment(Pos.CENTER_RIGHT);
        scaleSlider.valueProperty().addListener((observable, oldValue, newValue) ->
            scaleValue.setText(formatScale(newValue.doubleValue()))
        );
        HBox scaleBox = new HBox(10, scaleSlider, scaleValue);
        scaleBox.setAlignment(Pos.CENTER_LEFT);

        Label speedValue = Ui.meta(formatSpeed(speedSlider.getValue()));
        speedValue.setMinWidth(70);
        speedValue.setAlignment(Pos.CENTER_RIGHT);
        speedSlider.valueProperty().addListener((observable, oldValue, newValue) ->
            speedValue.setText(formatSpeed(newValue.doubleValue()))
        );
        HBox speedBox = new HBox(10, speedSlider, speedValue);
        speedBox.setAlignment(Pos.CENTER_LEFT);

        VBox settings = new VBox(14);
        settings.getChildren().addAll(
            settingRow(
                Lang.t("宠物大小", "Pet size"),
                Lang.t("整数缩放宠物大小", "Integer pixel scale"),
                scaleBox
            ),
            Ui.divider(),
            settingRow(
                Lang.t("动画速度", "Animation speed"),
                Lang.t("影响全局动画速度", "Affects all frame animations"),
                speedBox
            ),
            Ui.divider(),
            settingRow(
                Lang.t("始终置顶", "Always on top"),
                Lang.t("宠物始终在顶部显示", "Pets stay above other windows"),
                alwaysOnTop
            ),
            Ui.divider(),
            settingRow(
                Lang.t("自动关闭窗口", "Close window on start"),
                Lang.t("开始游戏后自动关闭管理窗口", "Hide the manager window when the game starts"),
                closeManagerOnStart
            ),
            Ui.divider(),
            settingRow(
                Lang.t("调试", "Debug"),
                Lang.t("显示调试按钮和实时输出窗口", "Show the debug button and live console window"),
                debugCheck
            ),
            Ui.divider(),
            settingRow(
                Lang.t("系统语言", "System language"),
                Lang.t("切换后立即生效", "Applied immediately"),
                languageBox
            )
        );

        Button cancel = Ui.ghost(Lang.t("取消", "Cancel"), null);
        cancel.setCancelButton(true);
        cancel.setOnAction(event -> stage.close());
        Button save = Ui.primary(Lang.t("保存并关闭", "Save and close"), "checkmark");
        save.setDefaultButton(true);
        save.setOnAction(event -> save());

        HBox actions = new HBox(10, Ui.spacer(), cancel, save);
        actions.setAlignment(Pos.CENTER_LEFT);

        // 内容自上而下排列，按钮固定在底部
        VBox content = new VBox(
            18,
            Ui.header("gear", Lang.t("设置", "Settings")),
            settings,
            Ui.vspacer(),
            actions
        );
        content.setPadding(new Insets(24));
        content.setMaxHeight(Double.MAX_VALUE);

        return Ui.page(content);
    }

    /**
     * 生成设置行
     * 左侧放标题与说明文字，右侧放控件
     */
    private HBox settingRow(String title, String hint, Node control) {
        Label hintLabel = Ui.fieldHint(hint);
        hintLabel.setWrapText(true);
        hintLabel.setMaxWidth(210);
        VBox text = new VBox(3, Ui.fieldTitle(title), hintLabel);
        text.setMinWidth(210);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(16, text, control);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /**
     * 格式化缩放值
     * 把数值转换为带“倍”字的整数文本
     */
    private static String formatScale(double value) {
        return Math.round(value) + Lang.t(" 倍", "x");
    }

    /**
     * 格式化动画速度
     * 把速度值转换为保留两位小数的倍率文本
     */
    private static String formatSpeed(double value) {
        return String.format(Locale.ROOT, "%.2f", value) + Lang.t(" 倍", "x");
    }

    /**
     * 转换语言标签
     * 把语言代码映射为下拉框显示的标签
     */
    private static String languageLabel(String code) {
        return switch (code) {
            case Lang.ZH_HANT -> "繁體中文";
            case Lang.EN -> "English";
            default -> "简体中文";
        };
    }

    /**
     * 转换语言代码
     * 把下拉框标签映射回语言代码，未知标签按简体中文处理
     */
    private static String languageCode(String label) {
        return switch (label) {
            case "繁體中文" -> Lang.ZH_HANT;
            case "English" -> Lang.EN;
            default -> Lang.ZH_HANS;
        };
    }

    /**
     * 保存设置
     * 把控件值写入新配置并保存到文件，失败时提示并保留窗口，成功后回调并关闭窗口
     */
    private void save() {
        AppSettings updated = new AppSettings();
        updated.setPixelScale((int) Math.round(scaleSlider.getValue()));
        updated.setAnimationSpeed(speedSlider.getValue());
        updated.setAlwaysOnTop(alwaysOnTop.isSelected());
        updated.setCloseManagerOnStart(closeManagerOnStart.isSelected());
        updated.setDebugEnabled(debugCheck.isSelected());
        updated.setLanguage(languageCode(languageBox.getValue()));
        updated.setDisabledPetIds(originalSettings.disabledPetIds());
        try {
            updated.save(settingsFile);
        } catch (IOException e) {
            showError(Lang.t("保存失败", "Save failed"), e.getMessage());
            return;
        }
        onSaved.accept(updated);
        stage.close();
    }

    /**
     * 显示错误提示
     * 弹出错误对话框，消息为空时显示未知错误
     */
    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(stage);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message == null || message.isBlank()
            ? Lang.t("未知错误", "Unknown error")
            : message);
        alert.showAndWait();
    }
}
