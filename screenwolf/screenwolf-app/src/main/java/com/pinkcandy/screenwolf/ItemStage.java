package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.api.entity.EntityKind;
import com.pinkcandy.screenwolf.loader.EntityDirectory;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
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
 * 物品窗口
 *
 * 列出实体目录中的全部物品，可查看物品信息、导入物品 jar、勾选是否放置以及删除物品。
 * 窗口为非模态，只在游戏未运行时可用：开始游戏后主界面与托盘的物品入口都会被禁用，
 * 已经打开的物品窗口也会在开始游戏前关闭。放置状态写入设置文件，在下次开始游戏时生效。
 * 物品窗口自己加载的实体只用于列表展示，窗口隐藏时统一释放。
 */
final class ItemStage {
    // 物品窗口
    private final Stage stage = new Stage();
    // 实体目录服务，负责扫描、导入与删除
    private final EntityDirectory directory;
    // 当前设置，用于读取并保存物品的放置状态
    private final AppSettings settings;
    // 配置文件路径，保存放置状态时写回该文件
    private final Path settingsFile;
    // 物品列表视图
    private final ListView<LoadedEntity> itemList = new ListView<>();
    // 状态栏标签，显示物品数量、已放置数量或加载错误
    private final Label status = new Label();
    // 删除选中按钮，选中内置物品或没有选中时禁用
    private Button deleteButton;
    // 本次显示期间已加载的物品，用于列表展示，窗口隐藏或刷新时统一释放
    private final List<LoadedEntity> loaded = new ArrayList<>();
    // 上次扫描目录时的加载错误
    private List<String> loadErrors = List.of();

    /**
     * 创建实例
     * 初始化窗口标题、尺寸与图标，构建界面并在窗口隐藏时释放已加载的物品
     */
    ItemStage(
        Window owner,
        EntityDirectory directory,
        AppSettings settings,
        Path settingsFile
    ) {
        this.directory = directory;
        this.settings = settings;
        this.settingsFile = settingsFile;
        stage.initOwner(owner);
        stage.initModality(Modality.NONE);
        stage.setTitle(Lang.t("物品", "Items"));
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
     * 重新扫描实体目录并前置窗口
     */
    void show() {
        refresh();
        stage.show();
        stage.toFront();
    }

    /**
     * 隐藏窗口
     * 隐藏后由隐藏事件释放列表展示实体
     */
    void hide() {
        stage.hide();
    }

    /**
     * 搭建物品管理页
     * 包含标题栏与添加按钮、物品列表、状态栏和工具栏
     */
    private ScrollPane buildContent() {
        HBox header = Ui.headerPlain("menuGrid", Lang.t("物品", "Items"));
        Button add = Ui.primary(Lang.t("添加", "Add"), "plus");
        add.setOnAction(event -> addItem());
        header.getChildren().addAll(Ui.spacer(), add);

        itemList.getStyleClass().add("pet-list");
        itemList.setPrefHeight(320);
        itemList.setMinHeight(220);
        itemList.setCellFactory(view -> new ListCell<>() {
            /**
             * 刷新列表项
             * 覆盖父类方法，按物品信息重建图标、名称、来源、简介与放置开关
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
                    ? Lang.t("内置物品", "Built-in item")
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
                CheckBox placed = new CheckBox(Lang.t("放置", "Place"));
                placed.getStyleClass().add("pet-toggle");
                placed.setFocusTraversable(false);
                placed.setMinWidth(64);
                placed.setSelected(settings.isItemEnabled(item.id(), item.itemDescriptor().defaultEnabled()));
                placed.setOnAction(event -> toggleItem(item, placed));

                HBox row = new HBox(12, iconWrap, text, placed);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("pet-row");
                row.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(text, Priority.ALWAYS);
                setText(null);
                setGraphic(row);
            }
        });
        itemList.setPlaceholder(createEmptyState());

        status.getStyleClass().add("status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);

        deleteButton = Ui.danger(Lang.t("删除选中", "Delete selected"), "trashcan");
        // 没有选中物品或选中内置物品时禁用删除
        deleteButton.disableProperty().bind(Bindings.createBooleanBinding(
            () -> {
                LoadedEntity selected = itemList.getSelectionModel().getSelectedItem();
                return selected == null || selected.isBuiltin();
            },
            itemList.getSelectionModel().selectedItemProperty()
        ));
        deleteButton.setOnAction(event -> deleteItem());
        Button open = Ui.secondary(Lang.t("打开目录", "Open folder"), "open");
        open.setOnAction(event -> openDirectory());
        Button refresh = Ui.ghost(Lang.t("刷新", "Refresh"), "return", Ui.ICON_BUTTON);
        refresh.setOnAction(event -> refresh());
        Button close = Ui.ghost(Lang.t("关闭", "Close"), null);
        close.setOnAction(event -> stage.hide());

        HBox toolbar = new HBox(8, open, deleteButton, refresh, Ui.spacer(), close);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(14, header, itemList, status, toolbar);
        content.setPadding(new Insets(24));
        content.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(itemList, Priority.ALWAYS);

        return Ui.scrollPage(content);
    }

    /**
     * 创建空状态提示
     * 生成列表为空时显示的占位区域，引导用户导入物品 jar
     */
    private static VBox createEmptyState() {
        Label title = new Label(Lang.t("还没有物品", "No items yet"));
        title.getStyleClass().add("empty-title");
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label(Lang.t(
            "点击右上角“添加物品”，导入一个物品 jar",
            "Use Add in the top-right corner to import an item jar"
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
     * 解码物品图标
     * 把图标字节读成图像，没有图标或解码失败时返回 null
     */
    private static Image iconOf(LoadedEntity item) {
        byte[] bytes = item.icon();
        if (bytes.length == 0) {
            return null;
        }
        Image image = new Image(new ByteArrayInputStream(bytes));
        return image.isError() ? null : image;
    }

    /**
     * 刷新物品列表
     * 释放旧的列表展示实体后重新扫描目录，只保留物品加入列表并更新状态栏
     */
    private void refresh() {
        closeLoaded();
        itemList.getItems().clear();
        EntityDirectory.LoadReport report = directory.loadAll();
        List<LoadedEntity> items = new ArrayList<>();
        for (LoadedEntity entity : report.entities()) {
            if (entity.isItem()) {
                items.add(entity);
            } else {
                // 列表只需要物品，本次顺带加载的宠物立即释放
                entity.close();
            }
        }
        loaded.addAll(items);
        loadErrors = report.errors();
        itemList.getItems().setAll(items);
        updateStatus();
    }

    /**
     * 切换物品放置
     * 修改设置并立即保存，保存失败时回滚勾选与设置
     */
    private void toggleItem(LoadedEntity item, CheckBox placed) {
        boolean target = placed.isSelected();
        boolean defaultEnabled = item.itemDescriptor().defaultEnabled();
        boolean wasEnabled = settings.isItemEnabled(item.id(), defaultEnabled);
        settings.setItemEnabled(item.id(), target, defaultEnabled);
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            settings.setItemEnabled(item.id(), wasEnabled, defaultEnabled);
            placed.setSelected(wasEnabled);
            showError(Lang.t("保存失败", "Save failed"), e.getMessage());
            return;
        }
        updateStatus();
    }

    /**
     * 刷新状态栏
     * 优先显示加载错误，否则显示物品总数与已放置数量
     */
    private void updateStatus() {
        status.getStyleClass().remove("status-error");
        if (!loadErrors.isEmpty()) {
            status.getStyleClass().add("status-error");
            status.setText(Lang.t("部分实体加载失败：\n", "Some entities failed to load:\n") + String.join("\n", loadErrors));
            return;
        }
        long placedCount = loaded.stream()
            .filter(item -> settings.isItemEnabled(item.id(), item.itemDescriptor().defaultEnabled()))
            .count();
        if (Lang.isEnglish()) {
            status.setText(loaded.size() + " items, " + placedCount + " placed");
        } else {
            status.setText(String.format(
                Locale.ROOT,
                Lang.zh("共 %d 个物品，已放置 %d 个"),
                loaded.size(),
                placedCount
            ));
        }
    }

    /**
     * 导入物品
     * 弹出文件选择框选取物品 jar，导入后默认放置并刷新列表
     */
    private void addItem() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Lang.t("选择物品 jar", "Select item jar"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
            Lang.t("物品 jar (*.jar)", "Item jar (*.jar)"),
            "*.jar"
        ));
        File selected = chooser.showOpenDialog(stage);
        if (selected == null) {
            return;
        }
        try {
            LoadedEntity imported = directory.importJar(selected.toPath(), EntityKind.ITEM);
            String id = imported.id();
            boolean defaultEnabled = imported.itemDescriptor().defaultEnabled();
            imported.close();
            // 新导入的物品遵循配置中的默认启用状态，清除同 id 的历史手动覆盖
            settings.setItemEnabled(id, defaultEnabled, defaultEnabled);
            saveSettingsQuietly();
            refresh();
        } catch (IOException e) {
            showError(Lang.t("添加失败", "Add failed"), e.getMessage());
        }
    }

    /**
     * 删除物品
     * 确认后删除选中的非内置物品及其 jar 文件，随后刷新列表
     */
    private void deleteItem() {
        LoadedEntity selected = itemList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError(Lang.t("删除失败", "Delete failed"), Lang.t("请先选中一个物品", "Select an item first"));
            return;
        }
        if (selected.isBuiltin()) {
            showError(Lang.t("无法删除", "Cannot delete"), Lang.t("内置物品不能删除", "Built-in items cannot be deleted"));
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(stage);
        confirm.setTitle(Lang.t("删除物品", "Delete item"));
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
            boolean defaultEnabled = selected.itemDescriptor().defaultEnabled();
            directory.delete(selected);
            loaded.remove(selected);
            settings.setItemEnabled(selected.id(), defaultEnabled, defaultEnabled);
            saveSettingsQuietly();
            refresh();
        } catch (IOException e) {
            showError(Lang.t("删除失败", "Delete failed"), e.getMessage());
        }
    }

    /**
     * 打开实体目录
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
     * 释放列表展示实体
     * 逐个关闭本次加载的实体
     */
    private void closeLoaded() {
        for (LoadedEntity item : loaded) {
            item.close();
        }
        loaded.clear();
    }

    /**
     * 窗口隐藏清理
     * 释放列表展示实体并清空列表，避免窗口保留已释放对象的引用
     */
    private void cleanup() {
        closeLoaded();
        itemList.getItems().clear();
    }

    /**
     * 静默保存设置
     * 用于非关键路径的保存，失败时只输出到控制台
     */
    private void saveSettingsQuietly() {
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            System.err.println("[screenwolf] 保存物品设置失败：" + e.getMessage());
        }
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
