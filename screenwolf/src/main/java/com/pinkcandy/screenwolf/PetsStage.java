package com.pinkcandy.screenwolf;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Separator;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.util.Optional;

/**
 * 宠物窗口
 */
final class PetsStage {
    private final Stage stage = new Stage();
    private final PetRepository repository;
    private final ListView<PetDefinition> petList = new ListView<>();

    PetsStage(Window owner, PetRepository repository) {
        this.repository = repository;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("宠物");
        stage.setResizable(false);
        Assets.applyIcon(stage);
        stage.setScene(new Scene(buildContent(), 600, 520));
    }

    void show() {
        refresh();
        stage.showAndWait();
    }

    private VBox buildContent() {
        Label title = new Label("宠物");
        title.setStyle("-fx-font-size: 22px; -fx-font-weight: bold;");
        Label hint = new Label("宠物文件夹需要包含 pet.properties 和 frames/ 帧图片。");
        hint.setStyle("-fx-text-fill: #777;");

        petList.setPrefHeight(330);
        petList.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(PetDefinition item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                ImageView icon = new ImageView(item.icon());
                icon.setFitWidth(48);
                icon.setFitHeight(48);
                icon.setPreserveRatio(true);
                icon.setSmooth(false);

                Label name = new Label(item.name());
                name.setStyle("-fx-font-size: 14px; -fx-font-weight: bold;");
                Label info = new Label(
                    item.id() + "    " + item.frames().size() + " 帧    " + item.fps() + " FPS"
                );
                info.setStyle("-fx-text-fill: #666;");
                VBox text = new VBox(3, name, info);
                HBox row = new HBox(10, icon, text);
                row.setAlignment(Pos.CENTER_LEFT);
                setText(null);
                setGraphic(row);
            }
        });

        Button add = new Button("添加宠物...");
        add.setOnAction(event -> addPet());
        Button delete = new Button("删除选中");
        delete.setOnAction(event -> deletePet());

        Button close = new Button("关闭");
        close.setDefaultButton(true);
        close.setOnAction(event -> stage.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bottom = new HBox(8, add, delete, spacer, close);
        bottom.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(10, title, hint, petList, new Separator(), bottom);
        root.setPadding(new Insets(18));
        VBox.setVgrow(petList, Priority.ALWAYS);
        return root;
    }

    private void refresh() {
        petList.getItems().setAll(repository.loadAll());
    }

    private void addPet() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("选择宠物文件夹");
        File selected = chooser.showDialog(stage);
        if (selected == null) {
            return;
        }
        try {
            repository.add(selected.toPath());
            refresh();
        } catch (IOException e) {
            showError("添加失败", e.getMessage());
        }
    }

    private void deletePet() {
        PetDefinition selected = petList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError("删除失败", "请先选中一只宠物");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(stage);
        confirm.setTitle("删除宠物");
        confirm.setHeaderText(null);
        confirm.setContentText("确定删除 \"" + selected.name() + "\"？\n文件夹会从 data/pets 中删除。");
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }
        try {
            repository.delete(selected);
            refresh();
        } catch (IOException e) {
            showError("删除失败", e.getMessage());
        }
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
