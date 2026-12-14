package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.api.entity.EntityKind;
import com.pinkcandy.screenwolf.loader.LoadedEntity;
import com.pinkcandy.screenwolf.loader.EntityDirectory;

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
import javafx.scene.control.ScrollPane;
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
import java.util.Locale;
import java.util.Optional;

/**
 * 宠物管理窗口
 *
 * 列出已加载的宠物，可切换启用状态、导入 jar、删除宠物与打开宠物目录。
 * 每次显示前重新扫描宠物目录，窗口隐藏时释放已加载的宠物 jar。
 */
final class PetsStage {
    // 宠物管理窗口
    private final Stage stage = new Stage();
    // 宠物目录服务，负责扫描、导入与删除
    private final EntityDirectory directory;
    // 当前设置，用于读取并保存宠物的启用状态
    private final AppSettings settings;
    // 配置文件路径，保存启用状态时写回该文件
    private final Path settingsFile;
    // 宠物列表视图
    private final ListView<LoadedEntity> petList = new ListView<>();
    // 状态栏标签，显示宠物数量或加载错误
    private final Label status = new Label();
    // 本次显示期间已加载的宠物，窗口隐藏时统一释放
    private final List<LoadedEntity> loaded = new ArrayList<>();
    // 上次扫描目录时的加载错误
    private List<String> loadErrors = List.of();

    /**
     * 创建实例
     * 初始化窗口标题、尺寸与图标，并在窗口隐藏时释放已加载的宠物
     */
    PetsStage(Window owner, EntityDirectory directory, AppSettings settings, Path settingsFile) {
        this.directory = directory;
        this.settings = settings;
        this.settingsFile = settingsFile;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Lang.t("宠物", "Pets"));
        stage.setResizable(true);
        stage.setMinWidth(Ui.WINDOW_MIN_WIDTH);
        stage.setMinHeight(320);
        Assets.applyIcon(stage);
        Scene scene = new Scene(buildContent(), Ui.PANEL_WIDTH, Ui.PANEL_HEIGHT);
        Ui.apply(scene);
        stage.setScene(scene);
        stage.setOnHidden(event -> cleanup());
    }

    /**
     * 显示窗口
     * 重新扫描宠物目录后以模态方式显示并等待关闭
     */
    void show() {
        refresh();
        stage.showAndWait();
    }

    /**
     * 搭建宠物管理页
     * 包含标题栏与添加按钮、宠物列表、状态栏和工具栏
     */
    private ScrollPane buildContent() {
        HBox header = Ui.headerPlain("menuGrid", Lang.t("宠物", "Pets"));
        Button add = Ui.primary(Lang.t("添加", "Add"), "plus");
        add.setOnAction(event -> addPet());
        header.getChildren().addAll(Ui.spacer(), add);

        petList.getStyleClass().add("pet-list");
        petList.setPrefHeight(320);
        petList.setMinHeight(220);
        petList.setCellFactory(view -> new ListCell<>() {
            /**
             * 刷新列表项
             * 覆盖父类方法，按宠物信息重建图标、名称、来源、作者与启用开关
             */
            @Override
            protected void updateItem(LoadedEntity item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }

                StackPane iconWrap = new StackPane();
                iconWrap.setMinSize(64, 64);
                iconWrap.setPrefSize(64, 64);
                iconWrap.setMaxSize(64, 64);
                Image icon = iconOf(item);
                if (icon != null) {
                    // 图标按 64 像素平滑缩放后放入图标容器
                    iconWrap.getChildren().add(Assets.smoothImage(icon, 64));
                } else {
                    Label placeholder = new Label(item.name().isBlank() ? "?" : item.name().substring(0, 1));
                    placeholder.getStyleClass().add("pet-name");
                    placeholder.setWrapText(true);
                    placeholder.setMaxWidth(Double.MAX_VALUE);
                    iconWrap.getChildren().add(placeholder);
                }

                Label name = new Label(item.name());
                name.getStyleClass().add("pet-name");
                name.setWrapText(true);
                name.setMaxWidth(Double.MAX_VALUE);
                String author = item.descriptor().author().isBlank()
                    ? Lang.t("未知作者", "Unknown author")
                    : item.descriptor().author();
                String origin = item.isBuiltin()
                    ? Lang.t("内置宠物", "Built-in pet")
                    : Lang.t("号码：", "ID: ") + item.id();
                Label meta = new Label(
                    origin
                        + Lang.t(" 版本：", "  Version: ") + item.descriptor().version()
                        + Lang.t(" 作者：", "  Author: ") + author
                );
                meta.getStyleClass().add("pet-meta");
                meta.setWrapText(true);
                meta.setMaxWidth(Double.MAX_VALUE);
                Label description = new Label(item.descriptor().description());
                description.getStyleClass().add("pet-description");
                description.setWrapText(true);
                description.setMaxWidth(Double.MAX_VALUE);

                VBox text = new VBox(2, name, meta, description);
                text.setMinWidth(0);
                CheckBox enabled = new CheckBox(Lang.t("启用", "Enabled"));
                enabled.getStyleClass().add("pet-toggle");
                enabled.setFocusTraversable(false);
                enabled.setMinWidth(64);
                boolean defaultEnabled = item.petDescriptor().defaultEnabled();
                enabled.setSelected(settings.isPetEnabled(item.id(), defaultEnabled));
                enabled.setOnAction(event -> togglePet(item.id(), enabled, defaultEnabled));

                HBox row = new HBox(12, iconWrap, text, enabled);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("pet-row");
                row.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(text, Priority.ALWAYS);
                setText(null);
                setGraphic(row);
            }
        });
        petList.setPlaceholder(createEmptyState());

        status.getStyleClass().add("status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);

        Button delete = Ui.danger(Lang.t("删除选中", "Delete selected"), "trashcan");
        delete.disableProperty().bind(Bindings.createBooleanBinding(
            () -> {
                LoadedEntity selected = petList.getSelectionModel().getSelectedItem();
                return selected == null || selected.isBuiltin();
            },
            petList.getSelectionModel().selectedItemProperty()
        ));
        delete.setOnAction(event -> deletePet());
        Button open = Ui.secondary(Lang.t("打开目录", "Open folder"), "open");
        open.setOnAction(event -> openDirectory());
        Button refresh = Ui.ghost(Lang.t("刷新", "Refresh"), "return", Ui.ICON_BUTTON);
        refresh.setOnAction(event -> refresh());
        Button close = Ui.ghost(Lang.t("关闭", "Close"), null);
        close.setDefaultButton(true);
        close.setOnAction(event -> stage.close());

        HBox toolbar = new HBox(8, open, delete, refresh, Ui.spacer(), close);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, header, petList, status, toolbar);
        content.setPadding(new Insets(24));
        content.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(petList, Priority.ALWAYS);

        return Ui.scrollPage(content);
    }

    /**
     * 创建空状态提示
     * 生成列表为空时显示的占位区域，引导用户导入宠物 jar
     */
    private static VBox createEmptyState() {
        Label title = new Label(Lang.t("还没有宠物", "No pets yet"));
        title.getStyleClass().add("empty-title");
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label(Lang.t(
            "点击右上角“添加宠物”，导入一个宠物 jar",
            "Use Add in the top-right corner to import a pet jar"
        ));
        hint.getStyleClass().add("empty-hint");
        hint.setWrapText(true);
        hint.setMaxWidth(Double.MAX_VALUE);
        VBox empty = new VBox(6, title, hint);
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(30));
        return empty;
    }

    /**
     * 解码宠物图标
     * 把图标字节读成图像，没有图标或解码失败时返回 null
     */
    private static Image iconOf(LoadedEntity pet) {
        byte[] bytes = pet.icon();
        if (bytes.length == 0) {
            return null;
        }
        Image image = new Image(new ByteArrayInputStream(bytes));
        return image.isError() ? null : image;
    }

    /**
     * 刷新宠物列表
     * 释放旧宠物后重新扫描目录，只保留宠物加入列表，本次顺带加载的物品立即释放
     */
    private void refresh() {
        cleanup();
        EntityDirectory.LoadReport report = directory.loadAll();
        List<LoadedEntity> pets = new ArrayList<>();
        for (LoadedEntity entity : report.entities()) {
            if (entity.isPet()) {
                pets.add(entity);
            } else {
                // 宠物列表不需要物品，及时释放物品的类加载器
                entity.close();
            }
        }
        loaded.addAll(pets);
        loadErrors = report.errors();
        petList.getItems().setAll(pets);
        updateStatus();
    }

    /**
     * 切换宠物启用
     * 修改指定宠物的启用状态并立即保存，保存失败时把勾选与设置一并回滚
     */
    private void togglePet(String petId, CheckBox enabled, boolean defaultEnabled) {
        boolean target = enabled.isSelected();
        settings.setPetEnabled(petId, target, defaultEnabled);
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            settings.setPetEnabled(petId, !target, defaultEnabled);
            enabled.setSelected(!target);
            showError(Lang.t("保存失败", "Save failed"), e.getMessage());
        }
        updateStatus();
    }

    /**
     * 刷新状态栏
     * 优先显示加载错误，否则显示宠物总数与已启用数量
     */
    private void updateStatus() {
        status.getStyleClass().remove("status-error");
        if (!loadErrors.isEmpty()) {
            status.getStyleClass().add("status-error");
            status.setText(Lang.t("部分宠物加载失败：\n", "Some pets failed to load:\n") + String.join("\n", loadErrors));
            return;
        }
        long enabledCount = loaded.stream()
            .filter(pet -> settings.isPetEnabled(pet.id(), pet.petDescriptor().defaultEnabled()))
            .count();
        if (Lang.isEnglish()) {
            status.setText(loaded.size() + " pets, " + enabledCount + " enabled");
        } else {
            status.setText(String.format(
                Locale.ROOT,
                Lang.zh("共 %d 只宠物，已启用 %d 只"),
                loaded.size(),
                enabledCount
            ));
        }
    }

    /**
     * 导入宠物
     * 弹出文件选择框选取宠物 jar，导入后立即释放加载器并刷新列表
     */
    private void addPet() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Lang.t("选择宠物 jar", "Select pet jar"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
            Lang.t("宠物 jar (*.jar)", "Pet jar (*.jar)"),
            "*.jar"
        ));
        File selected = chooser.showOpenDialog(stage);
        if (selected == null) {
            return;
        }
        try {
            LoadedEntity imported = directory.importJar(selected.toPath(), EntityKind.PET);
            imported.close();
            refresh();
        } catch (IOException e) {
            showError(Lang.t("添加失败", "Add failed"), e.getMessage());
        }
    }

    /**
     * 删除宠物
     * 确认后删除选中的非内置宠物及其 jar 文件，随后刷新列表
     */
    private void deletePet() {
        LoadedEntity selected = petList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError(Lang.t("删除失败", "Delete failed"), Lang.t("请先选中一只宠物", "Select a pet first"));
            return;
        }
        if (selected.isBuiltin()) {
            showError(Lang.t("无法删除", "Cannot delete"), Lang.t("内置宠物不能删除", "Built-in pets cannot be deleted"));
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(stage);
        confirm.setTitle(Lang.t("删除宠物", "Delete pet"));
        confirm.setHeaderText(null);
        confirm.setContentText(String.format(
            Locale.ROOT,
            Lang.t(
                "确定删除 \"%s\"？\njar 文件会从 %s 中删除。",
                "Delete \"%s\"?\nThe jar file will be removed from %s."
            ),
            selected.name(),
            directory.directory()
        ));
        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }
        try {
            directory.delete(selected);
            loaded.remove(selected);
            refresh();
        } catch (IOException e) {
            showError(Lang.t("删除失败", "Delete failed"), e.getMessage());
        }
    }

    /**
     * 打开宠物目录
     * 用系统文件管理器打开目录，系统不支持时给出提示
     */
    private void openDirectory() {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(directory.directory().toFile());
            } else {
                showError(Lang.t("无法打开", "Cannot open"), Lang.t("当前系统不支持打开文件夹", "This system cannot open folders"));
            }
        } catch (IOException | RuntimeException e) {
            showError(Lang.t("无法打开", "Cannot open"), e.getMessage());
        }
    }

    /**
     * 释放已加载宠物
     * 逐个关闭本次加载的宠物，释放它们的 jar 与类加载器
     */
    private void cleanup() {
        for (LoadedEntity pet : loaded) {
            pet.close();
        }
        loaded.clear();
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
