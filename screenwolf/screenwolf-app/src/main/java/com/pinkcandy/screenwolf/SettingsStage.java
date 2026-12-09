package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 设置窗口
 */
final class SettingsStage {
    private final Stage stage = new Stage();
    private final Path settingsFile;
    private final Consumer<AppSettings> onSaved;
    private final AppSettings originalSettings;

    private final Slider scaleSlider;
    private final Spinner<Integer> scaleSpinner;
    private final Slider speedSlider;
    private final Spinner<Double> speedSpinner;
    private final CheckBox alwaysOnTop;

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
        scaleSlider.setPrefWidth(150);
        scaleSlider.setMinWidth(150);

        scaleSpinner = new Spinner<>(
            AppSettings.MIN_PIXEL_SCALE,
            AppSettings.MAX_PIXEL_SCALE,
            settings.pixelScale(),
            1
        );
        scaleSpinner.setEditable(true);
        scaleSpinner.setPrefWidth(82);
        scaleSpinner.setMinWidth(82);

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
        speedSlider.setPrefWidth(150);
        speedSlider.setMinWidth(150);

        SpinnerValueFactory.DoubleSpinnerValueFactory speedFactory =
            new SpinnerValueFactory.DoubleSpinnerValueFactory(
                AppSettings.MIN_SPEED,
                AppSettings.MAX_SPEED,
                settings.animationSpeed(),
                0.25
            );
        speedFactory.setConverter(new StringConverter<>() {
            @Override
            public String toString(Double value) {
                return value == null ? "" : String.format(Locale.ROOT, "%.2f", value);
            }

            @Override
            public Double fromString(String text) {
                String trimmed = text == null ? "" : text.trim();
                try {
                    double value = Double.parseDouble(trimmed);
                    return Math.max(AppSettings.MIN_SPEED, Math.min(AppSettings.MAX_SPEED, value));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("请输入数字");
                }
            }
        });
        speedSpinner = new Spinner<>(speedFactory);
        speedSpinner.setEditable(true);
        speedSpinner.setPrefWidth(82);
        speedSpinner.setMinWidth(82);

        installScaleInput();
        installSpeedInput();
        syncScale();
        syncSpeed();

        alwaysOnTop = new CheckBox("始终置顶");
        alwaysOnTop.setSelected(settings.alwaysOnTop());

        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("设置");
        stage.setResizable(true);
        stage.setMinWidth(600);
        stage.setMinHeight(460);
        Assets.applyIcon(stage);
        Scene scene = new Scene(buildContent(), Ui.PANEL_WIDTH, Ui.PANEL_HEIGHT);
        Ui.apply(scene);
        stage.setScene(scene);
    }

    void show() {
        stage.showAndWait();
    }

    private StackPane buildContent() {
        Label scaleUnit = Ui.meta("倍");
        scaleUnit.setMinWidth(20);
        HBox scaleBox = new HBox(8, scaleSlider, scaleSpinner, scaleUnit);
        scaleBox.setAlignment(Pos.CENTER_LEFT);
        Label speedUnit = Ui.meta("x");
        speedUnit.setMinWidth(14);
        HBox speedBox = new HBox(8, speedSlider, speedSpinner, speedUnit);
        speedBox.setAlignment(Pos.CENTER_LEFT);

        VBox settings = new VBox(14);
        settings.getChildren().addAll(
            settingRow("宠物大小", "1-8 倍整数缩放", scaleBox),
            Ui.divider(),
            settingRow("动画速度", "0.25x-3.0x 影响所有帧动画", speedBox),
            Ui.divider(),
            settingRow("窗口行为", "宠物始终优先显示", alwaysOnTop)
        );

        Button cancel = Ui.ghost("取消", null);
        cancel.setCancelButton(true);
        cancel.setOnAction(event -> stage.close());
        Button save = Ui.primary("保存并关闭", "checkmark");
        save.setDefaultButton(true);
        save.setOnAction(event -> save());

        HBox actions = new HBox(10, Ui.meta("修改后立即生效"), Ui.spacer(), cancel, save);
        actions.setAlignment(Pos.CENTER_LEFT);

        // 上下弹性空白让整组设置内容在窗口内垂直居中，窗口变小/变大时自动收缩或扩展。
        VBox content = new VBox(
            18,
            Ui.vspacer(),
            Ui.header("gear", "设置"),
            settings,
            actions,
            Ui.vspacer()
        );
        content.setPadding(new Insets(26));
        content.setMaxWidth(Ui.PANEL_WIDTH);
        content.setMaxHeight(Double.MAX_VALUE);
        content.setAlignment(Pos.CENTER);

        return Ui.page(content);
    }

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

    private void syncScale() {
        boolean[] syncing = {false};
        scaleSlider.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (syncing[0]) {
                return;
            }
            int value = (int) Math.round(newValue.doubleValue());
            syncing[0] = true;
            scaleSpinner.getValueFactory().setValue(value);
            syncing[0] = false;
        });
        scaleSpinner.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue == null || syncing[0]) {
                return;
            }
            syncing[0] = true;
            scaleSlider.setValue(newValue);
            syncing[0] = false;
        });
    }

    private void syncSpeed() {
        boolean[] syncing = {false};
        speedSlider.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (syncing[0]) {
                return;
            }
            syncing[0] = true;
            speedSpinner.getValueFactory().setValue(newValue.doubleValue());
            syncing[0] = false;
        });
        speedSpinner.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue == null || syncing[0]) {
                return;
            }
            syncing[0] = true;
            speedSlider.setValue(newValue);
            syncing[0] = false;
        });
    }

    private void installScaleInput() {
        scaleSpinner.getEditor().focusedProperty().addListener((observable, oldValue, newValue) -> {
            if (!newValue) {
                commitScale();
            }
        });
        scaleSpinner.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                commitScale();
                event.consume();
            }
        });
    }

    private void installSpeedInput() {
        speedSpinner.getEditor().focusedProperty().addListener((observable, oldValue, newValue) -> {
            if (!newValue) {
                commitSpeed();
            }
        });
        speedSpinner.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                commitSpeed();
                event.consume();
            }
        });
    }

    private void commitScale() {
        try {
            int value = Integer.parseInt(scaleSpinner.getEditor().getText().trim());
            value = Math.max(AppSettings.MIN_PIXEL_SCALE, Math.min(AppSettings.MAX_PIXEL_SCALE, value));
            scaleSpinner.getValueFactory().setValue(value);
        } catch (NumberFormatException e) {
            scaleSpinner.getEditor().setText(Integer.toString(scaleSpinner.getValue()));
        }
    }

    private void commitSpeed() {
        try {
            double value = Double.parseDouble(speedSpinner.getEditor().getText().trim());
            value = Math.max(AppSettings.MIN_SPEED, Math.min(AppSettings.MAX_SPEED, value));
            speedSpinner.getValueFactory().setValue(value);
        } catch (NumberFormatException e) {
            speedSpinner.getEditor().setText(String.format(Locale.ROOT, "%.2f", speedSpinner.getValue()));
        }
    }

    private void save() {
        commitScale();
        commitSpeed();
        AppSettings updated = new AppSettings();
        updated.setPixelScale(scaleSpinner.getValue());
        updated.setAnimationSpeed(speedSpinner.getValue());
        updated.setAlwaysOnTop(alwaysOnTop.isSelected());
        updated.setDisabledPetIds(originalSettings.disabledPetIds());
        try {
            updated.save(settingsFile);
        } catch (IOException e) {
            showError("保存失败", e.getMessage());
            return;
        }
        onSaved.accept(updated);
        stage.close();
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(stage);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message == null || message.isBlank() ? "未知错误" : message);
        alert.showAndWait();
    }
}
