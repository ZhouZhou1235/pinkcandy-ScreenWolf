package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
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

        scaleSlider = new Slider(
            AppSettings.MIN_PIXEL_SCALE,
            AppSettings.MAX_PIXEL_SCALE,
            settings.pixelScale()
        );
        scaleSlider.setSnapToTicks(true);
        scaleSlider.setShowTickMarks(true);
        scaleSlider.setShowTickLabels(true);
        scaleSlider.setMajorTickUnit(1);
        scaleSlider.setMinorTickCount(0);
        scaleSlider.setBlockIncrement(1);
        scaleSlider.setPrefWidth(240);

        scaleSpinner = new Spinner<>(
            AppSettings.MIN_PIXEL_SCALE,
            AppSettings.MAX_PIXEL_SCALE,
            settings.pixelScale(),
            1
        );
        scaleSpinner.setEditable(true);
        scaleSpinner.setPrefWidth(88);

        speedSlider = new Slider(
            AppSettings.MIN_SPEED,
            AppSettings.MAX_SPEED,
            settings.animationSpeed()
        );
        speedSlider.setSnapToTicks(true);
        speedSlider.setShowTickMarks(true);
        speedSlider.setMajorTickUnit(0.5);
        speedSlider.setMinorTickCount(1);
        speedSlider.setBlockIncrement(0.25);
        speedSlider.setPrefWidth(240);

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
        speedSpinner.setPrefWidth(88);

        installScaleInput();
        installSpeedInput();
        syncScale();
        syncSpeed();

        alwaysOnTop = new CheckBox("始终置顶");
        alwaysOnTop.setSelected(settings.alwaysOnTop());

        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("设置");
        stage.setResizable(false);
        Assets.applyIcon(stage);
        stage.setScene(new Scene(buildContent(), 560, 340));
    }

    void show() {
        stage.showAndWait();
    }

    private VBox buildContent() {
        Label title = new Label("设置");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");

        HBox scaleBox = new HBox(8, scaleSlider, scaleSpinner, new Label("倍"));
        scaleBox.setAlignment(Pos.CENTER_LEFT);
        HBox speedBox = new HBox(8, speedSlider, speedSpinner, new Label("x"));
        speedBox.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.addRow(0, new Label("宠物大小"), scaleBox);
        grid.addRow(1, new Label("动画速度"), speedBox);
        grid.add(new Label("窗口"), 0, 2);
        grid.add(alwaysOnTop, 1, 2);

        Label hint = new Label("拖动滑块或输入数值调整");
        hint.setStyle("-fx-text-fill: #777;");
        hint.setWrapText(true);

        Button cancel = new Button("取消");
        cancel.setCancelButton(true);
        cancel.setOnAction(event -> stage.close());
        Button save = new Button("保存并关闭");
        save.setDefaultButton(true);
        save.setOnAction(event -> save());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, spacer, cancel, save);
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(
            12,
            title,
            section("全局设置"),
            grid,
            hint,
            new Separator(),
            actions
        );
        root.setPadding(new Insets(18));
        return root;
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

    private static Label section(String text) {
        Label label = new Label(text);
        label.setStyle("-fx-font-weight: bold; -fx-text-fill: #444;");
        return label;
    }
}
