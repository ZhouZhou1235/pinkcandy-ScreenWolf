package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.Assets;
import com.pinkcandy.screenwolf.Fonts;
import com.pinkcandy.screenwolf.Lang;
import com.pinkcandy.screenwolf.api.view.BubbleSettings;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 宠物气泡文字设置窗口
 *
 * <p>编辑气泡文字与触发概率，保存结果通过回调交给气泡组件。</p>
 */
final class PetBubbleSettingsWindow {
    // 气泡文字允许的最大行数
    private static final int MAX_LINES = 30;
    // 当前打开的设置窗口
    private Stage stage;

    /**
     * 打开设置窗口
     * 使用当前气泡文字与概率预填界面，保存时通过回调返回结果
     */
    void show(List<String> lines, int probabilityPercent, Consumer<BubbleSettings> onSave) {
        if (isShowing()) {
            requestFocus();
            return;
        }
        Stage dialog = new Stage();
        dialog.setTitle(Lang.t("气泡文字", "Bubble text"));
        Assets.applyIcon(dialog);
        dialog.setAlwaysOnTop(true);
        dialog.setResizable(true);

        Label title = new Label(Lang.t("气泡文字", "Bubble text"));
        title.getStyleClass().add("title");

        Label hint = new Label(Lang.t(
            "输入文字，多个句子需换行。",
            "Enter text; put each sentence on a new line."
        ));
        hint.getStyleClass().add("field-hint");
        hint.setWrapText(true);

        TextArea textArea = new TextArea(String.join("\n", lines));
        textArea.setPrefColumnCount(28);
        textArea.setPrefRowCount(7);
        textArea.setWrapText(true);

        int clampedPercent = Math.max(0, Math.min(100, probabilityPercent));
        String probabilityPrefix = Lang.t("触发概率：", "Trigger probability: ");
        Label probabilityLabel = new Label(probabilityPrefix + clampedPercent + "%");
        probabilityLabel.getStyleClass().add("field-title");
        Slider probabilitySlider = new Slider(0, 100, clampedPercent);
        probabilitySlider.setShowTickMarks(true);
        probabilitySlider.setShowTickLabels(true);
        probabilitySlider.setMajorTickUnit(25);
        probabilitySlider.setMinorTickCount(4);
        probabilitySlider.setBlockIncrement(5);
        probabilitySlider.setPrefWidth(260);
        probabilitySlider.valueProperty().addListener((observable, oldValue, newValue) ->
            probabilityLabel.setText(probabilityPrefix + (int) Math.round(newValue.doubleValue()) + "%")
        );

        Label message = new Label();
        message.getStyleClass().add("status-error");
        message.setMinHeight(18);

        Button cancelButton = new Button(Lang.t("取消", "Cancel"));
        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setCancelButton(true);
        cancelButton.setOnAction(event -> dialog.close());
        Button saveButton = new Button(Lang.t("保存", "Save"));
        saveButton.getStyleClass().add("primary-button");
        saveButton.setDefaultButton(true);
        saveButton.setOnAction(event -> {
            List<String> parsed = parseLines(textArea.getText());
            if (parsed.isEmpty()) {
                message.setText(Lang.t("请至少填写一行气泡文字", "Please enter at least one line of bubble text"));
                return;
            }
            if (parsed.size() > MAX_LINES) {
                message.setText(String.format(
                    Lang.t("气泡文字最多 %d 行", "Bubble text can have at most %d lines"),
                    MAX_LINES
                ));
                return;
            }
            int percent = (int) Math.round(probabilitySlider.getValue());
            onSave.accept(new BubbleSettings(parsed, percent));
            dialog.close();
        });

        HBox buttonRow = new HBox(10, cancelButton, saveButton);
        buttonRow.setAlignment(Pos.CENTER_RIGHT);
        VBox probabilityBox = new VBox(8, probabilityLabel, probabilitySlider);

        VBox root = new VBox(
            12,
            title,
            hint,
            textArea,
            probabilityBox,
            message,
            buttonRow
        );
        root.getStyleClass().add("page");
        root.getStyleClass().add("root");
        root.setPadding(new Insets(20));
        root.setStyle("-fx-font-family: '" + Fonts.uiFamily() + "';");
        VBox.setVgrow(textArea, Priority.ALWAYS);

        // 默认窗口大小为 600×400，并允许用户自由调整
        Scene scene = new Scene(root, 600, 400);
        URL css = PetBubbleSettingsWindow.class.getResource("/theme.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        dialog.setScene(scene);
        dialog.show();
        stage = dialog;
    }

    /**
     * 判断窗口是否正在显示
     */
    boolean isShowing() {
        return stage != null && stage.isShowing();
    }

    /**
     * 把设置窗口提到最前
     */
    void requestFocus() {
        if (stage != null) {
            stage.toFront();
            stage.requestFocus();
        }
    }

    /**
     * 关闭设置窗口
     */
    void close() {
        if (stage != null) {
            stage.close();
            stage = null;
        }
    }

    /**
     * 解析气泡文字
     * 按行拆分，去掉每行首尾空白并过滤空行
     */
    private static List<String> parseLines(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (!line.isEmpty()) {
                result.add(line);
            }
        }
        return result;
    }
}
