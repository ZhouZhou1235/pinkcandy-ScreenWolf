package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * 关于窗口
 */
final class AboutStage {
    private final Stage stage = new Stage();

    AboutStage(Window owner) {
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("关于");
        stage.setResizable(false);
        Assets.applyIcon(stage);
        stage.setScene(new Scene(buildContent(), 520, 430));
    }

    void show() {
        stage.showAndWait();
    }

    private VBox buildContent() {
        Image logo = Assets.load("/images/logo.png");
        VBox header;
        if (logo != null) {
            ImageView logoView = new ImageView(logo);
            logoView.setPreserveRatio(true);
            logoView.setFitWidth(320);
            header = new VBox(logoView);
            header.setAlignment(Pos.CENTER);
        } else {
            Label fallback = new Label("屏幕有狼");
            fallback.setStyle("-fx-font-size: 28px; -fx-font-weight: bold;");
            header = new VBox(fallback);
            header.setAlignment(Pos.CENTER);
        }

        Label name = new Label("屏幕有狼");
        name.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");
        Label version = new Label("版本 2.0.0");
        version.setStyle("-fx-text-fill: #666;");
        Label description = new Label(
            "重构的原型"
        );
        description.setWrapText(true);
        description.setStyle("-fx-text-fill: #444;");

        Button close = new Button("关闭");
        close.setDefaultButton(true);
        close.setOnAction(event -> stage.close());

        VBox root = new VBox(12, header, name, version, description, close);
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(24));
        return root;
    }
}
