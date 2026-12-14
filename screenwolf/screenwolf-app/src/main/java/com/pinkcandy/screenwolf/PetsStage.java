package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.loader.LoadedPet;
import com.pinkcandy.screenwolf.loader.PetDirectory;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.beans.binding.Bindings;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 宠物管理窗口：显示、导入、删除独立宠物 jar。
 */
final class PetsStage {
    private final Stage stage = new Stage();
    private final PetDirectory directory;
    private final AppSettings settings;
    private final Path settingsFile;
    private final ListView<LoadedPet> petList = new ListView<>();
    private final Label status = new Label();
    private final List<LoadedPet> loaded = new ArrayList<>();
    private List<String> loadErrors = List.of();

    PetsStage(Window owner, PetDirectory directory, AppSettings settings, Path settingsFile) {
        this.directory = directory;
        this.settings = settings;
        this.settingsFile = settingsFile;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("宠物");
        stage.setResizable(true);
        stage.setMinWidth(600);
        stage.setMinHeight(460);
        Assets.applyIcon(stage);
        Scene scene = new Scene(buildContent(), Ui.PANEL_WIDTH, Ui.PANEL_HEIGHT);
        Ui.apply(scene);
        stage.setScene(scene);
        stage.setOnHidden(event -> cleanup());
    }

    void show() {
        refresh();
        stage.showAndWait();
    }

    private StackPane buildContent() {
        HBox header = Ui.header("menuGrid", "宠物");
        Button add = Ui.primary("添加", "plus");
        add.setOnAction(event -> addPet());
        header.getChildren().addAll(Ui.spacer(), add);

        petList.getStyleClass().add("pet-list");
        petList.setPrefHeight(320);
        petList.setMinHeight(220);
        petList.setFixedCellSize(86);
        petList.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(LoadedPet item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }

                StackPane iconWrap = new StackPane();
                iconWrap.getStyleClass().add("pet-icon-wrap");
                Image icon = iconOf(item);
                if (icon != null) {
                    // 列表缩略图属于窗口图片，平滑缩放；宠物动画精灵才保持最近邻。
                    iconWrap.getChildren().add(Assets.smoothImage(icon, 64));
                } else {
                    Label placeholder = new Label(item.name().isBlank() ? "?" : item.name().substring(0, 1));
                    placeholder.getStyleClass().add("pet-name");
                    iconWrap.getChildren().add(placeholder);
                }

                Label name = new Label(item.name());
                name.getStyleClass().add("pet-name");
                String author = item.descriptor().author().isBlank() ? "未知作者" : item.descriptor().author();
                String origin = item.isBuiltin() ? "内置宠物" : "号码：" + item.id();
                Label meta = new Label(
                    origin + " 版本：" + item.descriptor().version() + " 作者：" + author
                );
                meta.getStyleClass().add("pet-meta");
                Label description = new Label(item.descriptor().description());
                description.getStyleClass().add("pet-description");

                VBox text = new VBox(2, name, meta, description);
                CheckBox enabled = new CheckBox("启用");
                enabled.getStyleClass().add("pet-toggle");
                enabled.setFocusTraversable(false);
                enabled.setMinWidth(64);
                enabled.setSelected(settings.isPetEnabled(item.id()));
                enabled.setOnAction(event -> togglePet(item.id(), enabled));

                HBox row = new HBox(12, iconWrap, text, enabled);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("pet-row");
                HBox.setHgrow(text, Priority.ALWAYS);
                setText(null);
                setGraphic(row);
            }
        });
        petList.setPlaceholder(createEmptyState());

        status.getStyleClass().add("status");
        status.setWrapText(true);

        Button delete = Ui.danger("删除选中", "trashcan");
        delete.disableProperty().bind(Bindings.createBooleanBinding(
            () -> {
                LoadedPet selected = petList.getSelectionModel().getSelectedItem();
                return selected == null || selected.isBuiltin();
            },
            petList.getSelectionModel().selectedItemProperty()
        ));
        delete.setOnAction(event -> deletePet());
        Button open = Ui.secondary("打开目录", "open");
        open.setOnAction(event -> openDirectory());
        Button refresh = Ui.ghost("刷新", "return", Ui.ICON_BUTTON);
        refresh.setOnAction(event -> refresh());
        Button close = Ui.ghost("关闭", null);
        close.setDefaultButton(true);
        close.setOnAction(event -> stage.close());

        HBox toolbar = new HBox(8, delete, open, refresh, Ui.spacer(), close);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, header, petList, status, toolbar);
        content.setPadding(new Insets(24));
        content.setMaxWidth(Ui.PANEL_WIDTH);
        content.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(petList, Priority.ALWAYS);

        return Ui.page(content);
    }

    private static VBox createEmptyState() {
        Label title = new Label("还没有宠物");
        title.getStyleClass().add("empty-title");
        Label hint = new Label("点击右上角“添加宠物”，导入一个宠物 jar");
        hint.getStyleClass().add("empty-hint");
        VBox empty = new VBox(6, title, hint);
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(30));
        return empty;
    }

    private static Image iconOf(LoadedPet pet) {
        byte[] bytes = pet.icon();
        if (bytes.length == 0) {
            return null;
        }
        Image image = new Image(new ByteArrayInputStream(bytes));
        return image.isError() ? null : image;
    }

    private void refresh() {
        cleanup();
        PetDirectory.LoadReport report = directory.loadAll();
        loaded.addAll(report.pets());
        loadErrors = report.errors();
        petList.getItems().setAll(report.pets());
        updateStatus();
    }

    private void togglePet(String petId, CheckBox enabled) {
        boolean target = enabled.isSelected();
        settings.setPetEnabled(petId, target);
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            settings.setPetEnabled(petId, !target);
            enabled.setSelected(!target);
            showError("保存失败", e.getMessage());
        }
        updateStatus();
    }

    private void updateStatus() {
        status.getStyleClass().remove("status-error");
        if (!loadErrors.isEmpty()) {
            status.getStyleClass().add("status-error");
            status.setText("部分宠物加载失败：\n" + String.join("\n", loadErrors));
            return;
        }
        long enabledCount = loaded.stream().filter(pet -> settings.isPetEnabled(pet.id())).count();
        status.setText("共 " + loaded.size() + " 只宠物，已启用 " + enabledCount + " 只");
    }

    private void addPet() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("选择宠物 jar");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("宠物 jar (*.jar)", "*.jar"));
        File selected = chooser.showOpenDialog(stage);
        if (selected == null) {
            return;
        }
        try {
            LoadedPet imported = directory.importJar(selected.toPath());
            imported.close();
            refresh();
        } catch (IOException e) {
            showError("添加失败", e.getMessage());
        }
    }

    private void deletePet() {
        LoadedPet selected = petList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError("删除失败", "请先选中一只宠物");
            return;
        }
        if (selected.isBuiltin()) {
            showError("无法删除", "内置宠物不能删除");
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(stage);
        confirm.setTitle("删除宠物");
        confirm.setHeaderText(null);
        confirm.setContentText(
            "确定删除 \"" + selected.name() + "\"？\njar 文件会从 " + directory.directory() + " 中删除。"
        );
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }
        try {
            directory.delete(selected);
            loaded.remove(selected);
            refresh();
        } catch (IOException e) {
            showError("删除失败", e.getMessage());
        }
    }

    private void openDirectory() {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(directory.directory().toFile());
            } else {
                showError("无法打开", "当前系统不支持打开文件夹");
            }
        } catch (IOException | RuntimeException e) {
            showError("无法打开", e.getMessage());
        }
    }

    private void cleanup() {
        for (LoadedPet pet : loaded) {
            pet.close();
        }
        loaded.clear();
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
