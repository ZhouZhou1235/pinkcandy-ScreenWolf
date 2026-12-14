package com.pinkcandy.screenwolf;

import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 调试输出窗口
 *
 * 显示 ConsoleLog 收集的运行日志，并提供清空与关闭按钮。
 * 窗口显示时监听日志列表并自动滚动到最新一行，隐藏时移除监听。
 */
final class DebugStage {
    // 调试输出窗口
    private final Stage stage = new Stage();
    // 日志列表视图，数据源直接使用 ConsoleLog 的行列表
    private final ListView<String> output = new ListView<>(ConsoleLog.lines());

    // 列表变化监听器，有新行时滚动到末尾
    private final ListChangeListener<String> scrollListener = change -> {
        int size = output.getItems().size();
        if (size > 0) {
            output.scrollTo(size - 1);
        }
    };

    // 是否已注册滚动监听，避免重复添加
    private boolean listening;

    /**
     * 创建实例
     * 初始化窗口，把列表设为深色等宽字体并加上清空与关闭按钮
     */
    DebugStage(Window owner) {
        stage.initOwner(owner);
        stage.setTitle(Lang.t("调试输出", "Debug output"));
        stage.setResizable(true);
        stage.setMinWidth(560);
        stage.setMinHeight(360);
        Assets.applyIcon(stage);

        output.setFocusTraversable(false);
        output.setFixedCellSize(20);
        output.setStyle(
            "-fx-font-family: 'Consolas', 'Cascadia Mono', 'Courier New', monospace;"
                + " -fx-font-size: 13px;"
                + " -fx-control-inner-background: #1E1E1E;"
                + " -fx-background-color: #1E1E1E;"
                + " -fx-border-color: #333333;"
        );
        output.setCellFactory(view -> new ListCell<>() {
            /**
             * 渲染日志行
             * 覆盖父类方法，按行文本渲染日志，使用浅色文字并清除单元格背景
             */
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                setTextFill(Color.web("#D4D4D4"));
                setStyle("-fx-background-color: transparent; -fx-padding: 0 8;");
            }
        });

        Button clear = Ui.ghost(Lang.t("清空", "Clear"), null);
        clear.setOnAction(event -> ConsoleLog.lines().clear());
        Button close = Ui.ghost(Lang.t("关闭", "Close"), null);
        close.setOnAction(event -> stage.hide());

        HBox toolbar = new HBox(8, clear, Ui.spacer(), close);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(10, toolbar, output);
        root.setPadding(new Insets(14));
        root.setStyle("-fx-background-color: #FFFFFF;");
        VBox.setVgrow(output, Priority.ALWAYS);

        Scene scene = new Scene(root, Ui.PANEL_WIDTH, Ui.PANEL_HEIGHT);
        Ui.apply(scene);
        stage.setScene(scene);
        stage.setOnHidden(event -> stopListening());
    }

    /**
     * 显示窗口
     * 置于最前，首次显示时注册日志监听，有内容时滚动到最新一行
     */
    void show() {
        if (!listening) {
            ConsoleLog.lines().addListener(scrollListener);
            listening = true;
        }
        stage.show();
        stage.toFront();
        if (!output.getItems().isEmpty()) {
            output.scrollTo(output.getItems().size() - 1);
        }
    }

    /**
     * 关闭窗口
     * 关闭后由隐藏事件移除日志监听
     */
    void close() {
        stage.close();
    }

    /**
     * 停止日志监听
     * 窗口隐藏时移除监听器，下次显示时重新注册
     */
    private void stopListening() {
        if (listening) {
            ConsoleLog.lines().removeListener(scrollListener);
            listening = false;
        }
    }
}
