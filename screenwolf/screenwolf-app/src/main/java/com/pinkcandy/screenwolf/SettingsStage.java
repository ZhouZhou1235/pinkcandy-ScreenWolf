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
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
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
 * 编辑宠物缩放、动画速度、强制调整、置顶、启动后关闭管理窗口、调试开关、界面语言、
 * 管理窗口副标题与自定义 CSS 样式。保存时把新配置写入配置文件并回调调用方，取消则直接关闭窗口。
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
    // 是否强制使用设置中的缩放与动画速度
    private final CheckBox forceAdjustCheck;
    // 是否隐藏管理窗口副标题
    private final CheckBox hideSubtitleCheck;
    // 管理窗口副标题输入框
    private final TextField subtitleField;
    // 自定义 CSS 样式输入框
    private final TextArea customCssArea;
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
        boolean fixedOff = AppSettings.isLinux();
        closeManagerOnStart.setSelected(!fixedOff && settings.closeManagerOnStart());
        closeManagerOnStart.setDisable(fixedOff);

        debugCheck = new CheckBox(Lang.t("启用", "Enabled"));
        debugCheck.setSelected(settings.isDebugEnabled());

        forceAdjustCheck = new CheckBox(Lang.t("启用", "Enabled"));
        forceAdjustCheck.setSelected(settings.forceAdjust());

        hideSubtitleCheck = new CheckBox(Lang.t("启用", "Enabled"));
        hideSubtitleCheck.setSelected(settings.hideSubtitle());

        subtitleField = new TextField(settings.subtitle());
        subtitleField.setPromptText(AppInfo.tagline());
        subtitleField.setPrefWidth(320);
        subtitleField.setMaxWidth(320);

        customCssArea = new TextArea(settings.customCss());
        customCssArea.setPromptText(".page {-fx-background-color: #FFFFFF;}");
        customCssArea.setWrapText(true);
        customCssArea.setPrefRowCount(6);
        customCssArea.setPrefWidth(320);
        customCssArea.setMaxWidth(320);

        languageBox = new ComboBox<>();
        languageBox.getItems().addAll("简体中文", "繁體中文", "English", "日本語", "한국어");
        languageBox.setValue(languageLabel(Lang.current()));
        languageBox.setPrefWidth(170);

        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Lang.t("设置", "Settings"));
        stage.setResizable(true);
        stage.setMinWidth(Ui.WINDOW_MIN_WIDTH);
        stage.setMinHeight(320);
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
     * 设置项放在可滚动区域中，取消与保存按钮固定在底部操作栏，高度不足时按钮仍完整显示
     */
    private VBox buildContent() {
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
                Lang.t("语言", "Language"),
                Lang.t(
                    "切换系统语言，立即生效。",
                    "Switch the system language, takes effect immediately."
                ),
                languageBox
            ),
            Ui.divider(),
            settingRow(
                Lang.t("实体大小", "Entity size"),
                Lang.t("整数缩放实体大小", "Integer pixel scale for entities"),
                scaleBox
            ),
            Ui.divider(),
            settingRow(
                Lang.t("动画速度", "Animation speed"),
                Lang.t("影响实体动画播放速度", "Affects entity animation playback speed"),
                speedBox
            ),
            Ui.divider(),
            settingRow(
                Lang.t("始终置顶", "Always on top"),
                Lang.t("实体始终在顶部显示", "Entities always stay on top"),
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
                Lang.t("强制调整", "Force adjustment"),
                Lang.t("强制使用设置中的数值", "Force the values from settings"),
                forceAdjustCheck
            ),
            Ui.divider(),
            settingRow(
                Lang.t("调试", "Debug"),
                Lang.t("启用调试模式", "Enable debug mode"),
                debugCheck
            ),
            Ui.divider(),
            settingRow(
                Lang.t("隐藏副标题", "Hide subtitle"),
                Lang.t("隐藏标志下方的副标题", "Hide the subtitle below the logo"),
                hideSubtitleCheck
            ),
            Ui.divider(),
            settingRow(
                Lang.t("副标题内容", "Subtitle text"),
                Lang.t(
                    "可以修改标志下方的副标题",
                    "Edit the subtitle below the logo"
                ),
                subtitleField
            ),
            Ui.divider(),
            settingRow(
                Lang.t("自定义样式", "Custom style"),
                Lang.t(
                    "修改界面外观",
                    "Change the interface appearance"
                ),
                customCssArea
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
        actions.setMaxWidth(Ui.CONTENT_MAX_WIDTH);
        actions.setPadding(new Insets(12, 24, 20, 24));

        // 设置内容放入滚动区域，高度不足时出现纵向滚动条
        VBox content = new VBox(
            18,
            Ui.headerPlain("gear", Lang.t("设置", "Settings")),
            settings
        );
        content.setPadding(new Insets(24, 24, 12, 24));
        content.setMaxWidth(Ui.CONTENT_MAX_WIDTH);
        content.setMaxHeight(Double.MAX_VALUE);
        StackPane contentArea = new StackPane(content);
        contentArea.setAlignment(Pos.TOP_CENTER);
        contentArea.getStyleClass().add("page");

        ScrollPane scroll = new ScrollPane(contentArea);
        scroll.getStyleClass().add("page-scroll");
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        // 底部操作栏固定在滚动区域下方，窗口高度再小也不会遮住按钮
        StackPane actionArea = new StackPane(actions);
        actionArea.setAlignment(Pos.CENTER);
        actionArea.getStyleClass().add("page");
        actionArea.setMinHeight(Region.USE_PREF_SIZE);

        VBox layout = new VBox(scroll, actionArea);
        layout.getStyleClass().add("page");
        layout.setMaxHeight(Double.MAX_VALUE);
        return layout;
    }

    /**
     * 生成设置行
     * 左侧放标题与说明文字，右侧放控件
     */
    private HBox settingRow(String title, String hint, Node control) {
        Label titleLabel = Ui.fieldTitle(title);
        Label hintLabel = Ui.fieldHint(hint);
        // 左侧文本列随行宽伸展，把右侧控件推到最右边；标题与说明在列宽内自动换行
        titleLabel.setMinWidth(0);
        hintLabel.setMinWidth(0);
        VBox text = new VBox(3, titleLabel, hintLabel);
        text.setMinWidth(210);
        text.setMaxWidth(Double.MAX_VALUE);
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
            case Lang.JA -> "日本語";
            case Lang.KO -> "한국어";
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
            case "日本語" -> Lang.JA;
            case "한국어" -> Lang.KO;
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
        updated.setForceAdjust(forceAdjustCheck.isSelected());
        updated.setHideSubtitle(hideSubtitleCheck.isSelected());
        updated.setSubtitle(subtitleField.getText());
        updated.setCustomCss(customCssArea.getText());
        updated.setLanguage(languageCode(languageBox.getValue()));
        updated.setDisabledPetIds(originalSettings.disabledPetIds());
        updated.setEnabledPetIds(originalSettings.enabledPetIds());
        updated.setDisabledItemIds(originalSettings.disabledItemIds());
        updated.setEnabledItemIds(originalSettings.enabledItemIds());
        updated.setEntityOrder(originalSettings.entityOrder());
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
