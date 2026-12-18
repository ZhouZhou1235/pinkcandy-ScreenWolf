package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.loader.EntityDirectory;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import javafx.application.Platform;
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
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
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
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 桌面实体窗口
 *
 * 合并管理宠物与物品的统一窗口：列出实体目录中的全部宠物和物品，可启用或停用实体、
 * 导入宠物或物品 jar、删除非内置实体、打开实体目录；还支持手动上移/下移调整实体加载顺序，
 * 以及按名称自动排序。加载顺序保存在设置文件中，开始游戏时按该顺序加载实体。
 * 窗口隐藏时释放列表展示用的实体数据。
 */
final class EntityStage {
    // 桌面实体窗口
    private final Stage stage = new Stage();
    // 实体目录服务，负责扫描、导入与删除
    private final EntityDirectory directory;
    // 当前设置，用于读取并保存启用状态与实体加载顺序
    private final AppSettings settings;
    // 配置文件路径，保存设置时写回该文件
    private final Path settingsFile;
    // 实体列表视图，同时展示宠物与物品
    private final ListView<LoadedEntity> entityList = new ListView<>();
    // 状态栏标签，显示实体数量、启用数量或加载错误
    private final Label status = new Label();
    // 本次显示期间已加载的实体，窗口隐藏或刷新时统一释放
    private final List<LoadedEntity> loaded = new ArrayList<>();
    // 上次扫描目录时的加载错误
    private List<String> loadErrors = List.of();

    /**
     * 创建实例
     * 初始化窗口标题、尺寸与图标，并在窗口隐藏时释放已加载的实体
     */
    EntityStage(Window owner, EntityDirectory directory, AppSettings settings, Path settingsFile) {
        this.directory = directory;
        this.settings = settings;
        this.settingsFile = settingsFile;
        stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(Lang.t("桌面实体", "Desktop entities"));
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
     * 重新扫描实体目录后以模态方式显示并等待关闭
     */
    void show() {
        refresh();
        stage.showAndWait();
    }

    /**
     * 搭建桌面实体管理页
     * 包含标题栏与添加按钮、实体列表、状态栏和底部固定工具栏
     */
    private VBox buildContent() {
        HBox header = Ui.headerPlain("menuGrid", Lang.t("桌面实体", "Desktop entities"));
        Button add = Ui.primary(Lang.t("添加实体", "Add entity"), "plus");
        add.setOnAction(event -> addEntity());
        header.getChildren().addAll(Ui.spacer(), add);

        entityList.getStyleClass().add("pet-list");
        entityList.setPrefHeight(320);
        entityList.setMinHeight(220);
        entityList.setCellFactory(view -> new ListCell<>() {
            /**
             * 刷新列表项
             * 覆盖父类方法，按实体信息重建图标、名称、类型、来源、简介与启用开关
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
                String typeText = item.isPet() ? Lang.t("宠物", "Pet") : Lang.t("物品", "Item");
                String origin;
                if (item.isBuiltin()) {
                    origin = item.isPet() ? Lang.t("内置宠物", "Built-in pet") : Lang.t("内置物品", "Built-in item");
                } else {
                    origin = Lang.t("号码：", "ID: ") + item.id();
                }
                Label meta = new Label(
                    typeText + " " + origin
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
                enabled.setSelected(isEnabled(item));
                enabled.setOnAction(event -> toggleEntity(item, enabled));

                HBox row = new HBox(12, iconWrap, text, enabled);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("pet-row");
                row.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(text, Priority.ALWAYS);
                setText(null);
                setGraphic(row);
            }
        });
        entityList.setPlaceholder(createEmptyState());

        status.getStyleClass().add("status");
        status.setWrapText(true);
        status.setMaxWidth(Double.MAX_VALUE);

        Button moveUp = Ui.ghost(Lang.t("上移", "Up"), null);
        moveUp.disableProperty().bind(Bindings.createBooleanBinding(
            () -> entityList.getSelectionModel().getSelectedIndex() <= 0,
            entityList.getSelectionModel().selectedIndexProperty(),
            entityList.getItems()
        ));
        moveUp.setOnAction(event -> moveSelected(-1));
        Button moveDown = Ui.ghost(Lang.t("下移", "Down"), null);
        moveDown.disableProperty().bind(Bindings.createBooleanBinding(
            () -> {
                int index = entityList.getSelectionModel().getSelectedIndex();
                return index < 0 || index >= entityList.getItems().size() - 1;
            },
            entityList.getSelectionModel().selectedIndexProperty(),
            entityList.getItems()
        ));
        moveDown.setOnAction(event -> moveSelected(1));
        Button autoSort = Ui.ghost(Lang.t("自动排序", "Auto sort"), null);
        autoSort.setOnAction(event -> autoSortByName());

        Button open = Ui.secondary(Lang.t("打开目录", "Open folder"), "open");
        open.setOnAction(event -> openDirectory());
        Button delete = Ui.danger(Lang.t("删除选中", "Delete selected"), "trashcan");
        delete.disableProperty().bind(Bindings.createBooleanBinding(
            () -> {
                LoadedEntity selected = entityList.getSelectionModel().getSelectedItem();
                return selected == null || selected.isBuiltin();
            },
            entityList.getSelectionModel().selectedItemProperty()
        ));
        delete.setOnAction(event -> deleteEntity());
        Button refresh = Ui.ghost(Lang.t("刷新", "Refresh"), "return", Ui.ICON_BUTTON);
        refresh.setOnAction(event -> refresh());
        Button close = Ui.ghost(Lang.t("关闭", "Close"), null);
        close.setDefaultButton(true);
        close.setOnAction(event -> stage.close());

        // 目录与删除操作在左侧，三个排序按钮放在右侧
        HBox toolbar = new HBox(6, open, delete, refresh, Ui.spacer(), moveUp, moveDown, autoSort, close);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setMaxWidth(Ui.CONTENT_MAX_WIDTH);
        toolbar.setPadding(new Insets(12, 24, 20, 24));

        // 标题、列表与状态栏放入滚动区域，工具栏固定在底部始终显示
        VBox content = new VBox(14, header, entityList, status);
        content.setPadding(new Insets(24, 24, 12, 24));
        content.setMaxWidth(Ui.CONTENT_MAX_WIDTH);
        content.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(entityList, Priority.ALWAYS);
        ScrollPane scroll = Ui.scrollPage(content);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        StackPane actionArea = new StackPane(toolbar);
        actionArea.setAlignment(Pos.CENTER);
        actionArea.getStyleClass().add("page");
        actionArea.setMinHeight(Region.USE_PREF_SIZE);

        VBox layout = new VBox(scroll, actionArea);
        layout.getStyleClass().add("page");
        layout.setMaxHeight(Double.MAX_VALUE);
        return layout;
    }

    /**
     * 创建空状态提示
     * 生成列表为空时显示的占位区域，引导用户导入实体 jar
     */
    private static VBox createEmptyState() {
        Label title = new Label(Lang.t("还没有实体", "No entities yet"));
        title.getStyleClass().add("empty-title");
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label(Lang.t(
            "点击右上角“添加实体”，导入实体 jar",
            "Use Add entity in the top-right corner to import an entity jar"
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
     * 解码实体图标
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
     * 读取实体默认启用状态
     * 宠物与物品分别从各自描述中的默认启用项取值
     */
    private static boolean defaultEnabled(LoadedEntity item) {
        return item.isPet()
            ? item.petDescriptor().defaultEnabled()
            : item.itemDescriptor().defaultEnabled();
    }

    /**
     * 判断实体是否启用
     * 优先使用用户手动切换后的状态，没有手动切换时采用实体配置的默认启用状态
     */
    private boolean isEnabled(LoadedEntity item) {
        return item.isPet()
            ? settings.isPetEnabled(item.id(), item.petDescriptor().defaultEnabled())
            : settings.isItemEnabled(item.id(), item.itemDescriptor().defaultEnabled());
    }

    /**
     * 切换实体启用状态
     * 修改对应类型的设置并立即保存，保存失败时回滚勾选与设置
     */
    private void toggleEntity(LoadedEntity item, CheckBox enabled) {
        boolean target = enabled.isSelected();
        boolean wasEnabled = isEnabled(item);
        boolean defaultValue = defaultEnabled(item);
        if (item.isPet()) {
            settings.setPetEnabled(item.id(), target, defaultValue);
        } else {
            settings.setItemEnabled(item.id(), target, defaultValue);
        }
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            if (item.isPet()) {
                settings.setPetEnabled(item.id(), wasEnabled, defaultValue);
            } else {
                settings.setItemEnabled(item.id(), wasEnabled, defaultValue);
            }
            enabled.setSelected(wasEnabled);
            showError(Lang.t("保存失败", "Save failed"), e.getMessage());
        }
        updateStatus();
    }

    /**
     * 刷新实体列表
     * 释放旧实体后重新扫描目录，按设置中的加载顺序排列并重建列表
     */
    private void refresh() {
        closeLoaded();
        entityList.getItems().clear();
        EntityDirectory.LoadReport report = directory.loadAll();
        List<LoadedEntity> items = EntityDirectory.orderBy(report.entities(), settings.entityOrder());
        loaded.addAll(items);
        loadErrors = report.errors();
        entityList.getItems().setAll(items);
        updateStatus();
    }

    /**
     * 刷新状态栏
     * 优先显示加载错误，否则显示实体总数与启用数量
     */
    private void updateStatus() {
        status.getStyleClass().remove("status-error");
        if (!loadErrors.isEmpty()) {
            status.getStyleClass().add("status-error");
            status.setText(Lang.t("部分实体加载失败：\n", "Some entities failed to load:\n") + String.join("\n", loadErrors));
            return;
        }
        long enabledCount = loaded.stream().filter(this::isEnabled).count();
        if (Lang.isEnglish()) {
            status.setText(loaded.size() + " entities, " + enabledCount + " enabled");
        } else {
            status.setText(String.format(
                Locale.ROOT,
                Lang.zh("共 %d 个实体，已启用 %d 个"),
                loaded.size(),
                enabledCount
            ));
        }
    }

    /**
     * 导入实体
     * 弹出文件选择框选取实体 jar，根据清单自动识别宠物或物品，导入后按实体默认状态启用并刷新列表
     */
    private void addEntity() {
        File selected;
        if (AppSettings.isLinux()) {
            // Linux 下原生 GTK 文件选择框在部分桌面会卡住界面，改用纯 JavaFX 的 jar 选择窗口
            Path chosen = chooseJarWithJavaFx();
            if (chosen == null) {
                return;
            }
            selected = chosen.toFile();
        } else {
            FileChooser chooser = new FileChooser();
            chooser.setTitle(Lang.t("选择实体 jar", "Select entity jar"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                Lang.t("实体 jar (*.jar)", "Entity jar (*.jar)"),
                "*.jar"
            ));
            selected = chooser.showOpenDialog(stage);
            if (selected == null) {
                return;
            }
        }
        try {
            LoadedEntity imported = directory.importJar(selected.toPath());
            String id = imported.id();
            boolean pet = imported.isPet();
            boolean defaultValue = pet
                ? imported.petDescriptor().defaultEnabled()
                : imported.itemDescriptor().defaultEnabled();
            imported.close();
            // 新导入的实体遵循配置中的默认启用状态，清除同 id 的历史手动覆盖
            if (pet) {
                settings.setPetEnabled(id, defaultValue, defaultValue);
            } else {
                settings.setItemEnabled(id, defaultValue, defaultValue);
            }
            saveSettingsQuietly();
            refresh();
            saveOrderFromLoaded();
        } catch (IOException e) {
            showError(Lang.t("添加失败", "Add failed"), e.getMessage());
        }
    }

    /**
     * 使用纯 JavaFX 窗口选择 jar 文件
     * 列出当前目录下的子目录与 .jar 文件，支持进入目录、返回上级以及直接输入路径
     */
    private Path chooseJarWithJavaFx() {
        Path start = Path.of(System.getProperty("user.home", "."));
        if (!Files.isDirectory(start)) {
            start = Path.of(System.getProperty("user.dir", "."));
        }
        Stage dialog = new Stage();
        dialog.initOwner(stage);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(Lang.t("选择实体 jar", "Select entity jar"));
        dialog.setMinWidth(640);
        dialog.setMinHeight(480);
        Assets.applyIcon(dialog);

        Label directoryLabel = new Label();
        directoryLabel.getStyleClass().add("field-hint");
        directoryLabel.setWrapText(true);
        directoryLabel.setMaxWidth(Double.MAX_VALUE);

        TextField pathField = new TextField();
        pathField.setPromptText(Lang.t("输入目录或 jar 文件路径", "Enter a folder or jar file path"));
        HBox.setHgrow(pathField, Priority.ALWAYS);
        Button go = Ui.ghost(Lang.t("前往", "Go"), null);
        Button up = Ui.ghost(Lang.t("上一级", "Up"), null);

        ListView<Path> list = new ListView<>();
        list.setCellFactory(view -> new ListCell<>() {
            /**
             * 渲染目录或 jar 文件
             * 目录带前缀标记，文件直接显示文件名
             */
            @Override
            protected void updateItem(Path item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    return;
                }
                String name = item.getFileName() == null ? item.toString() : item.getFileName().toString();
                setText(Files.isDirectory(item) ? Lang.t("[目录] ", "[Folder] ") + name : name);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);

        Label message = new Label();
        message.getStyleClass().add("status-error");
        message.setMinHeight(18);
        message.setWrapText(true);

        Path[] selected = {null};
        Path[] current = {start};

        Runnable navigate = new Runnable() {
            /**
             * 加载指定目录
             * 把子目录与 jar 文件按名称排序后显示在列表中
             */
            @Override
            public void run() {
                Path dir = current[0];
                pathField.setText(dir.toString());
                directoryLabel.setText(Lang.t("当前目录：", "Current folder: ") + dir);
                message.setText("");
                list.getItems().clear();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                    List<Path> directories = new ArrayList<>();
                    List<Path> files = new ArrayList<>();
                    for (Path entry : stream) {
                        String name = entry.getFileName() == null ? "" : entry.getFileName().toString();
                        if (Files.isDirectory(entry)) {
                            directories.add(entry);
                        } else if (name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                            files.add(entry);
                        }
                    }
                    directories.sort((a, b) -> String.valueOf(a.getFileName()).compareToIgnoreCase(String.valueOf(b.getFileName())));
                    files.sort((a, b) -> String.valueOf(a.getFileName()).compareToIgnoreCase(String.valueOf(b.getFileName())));
                    list.getItems().addAll(directories);
                    list.getItems().addAll(files);
                    if (list.getItems().isEmpty()) {
                        message.setText(Lang.t("此目录下没有子目录或 jar 文件", "No subfolders or jar files here"));
                    }
                } catch (IOException | RuntimeException error) {
                    message.setText(error.getMessage() == null ? error.toString() : error.getMessage());
                }
            }
        };

        go.setOnAction(event -> {
            String text = pathField.getText() == null ? "" : pathField.getText().trim();
            if (text.isEmpty()) {
                return;
            }
            Path target;
            try {
                target = Path.of(expandHome(text)).toAbsolutePath().normalize();
            } catch (RuntimeException error) {
                message.setText(error.getMessage() == null ? error.toString() : error.getMessage());
                return;
            }
            if (Files.isDirectory(target)) {
                current[0] = target;
                navigate.run();
            } else if (Files.isRegularFile(target) && text.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                selected[0] = target;
                dialog.close();
            } else {
                message.setText(Lang.t("路径不是目录或 jar 文件", "Path is not a folder or jar file"));
            }
        });
        pathField.setOnAction(event -> go.fire());
        up.setOnAction(event -> {
            Path parent = current[0].getParent();
            if (parent != null) {
                current[0] = parent;
                navigate.run();
            }
        });
        list.setOnMouseClicked(event -> {
            if (event.getClickCount() != 2) {
                return;
            }
            Path item = list.getSelectionModel().getSelectedItem();
            if (item == null) {
                return;
            }
            if (Files.isDirectory(item)) {
                current[0] = item;
                navigate.run();
            } else {
                selected[0] = item;
                dialog.close();
            }
        });

        Button choose = Ui.primary(Lang.t("选择", "Select"), "checkmark");
        choose.setDefaultButton(true);
        choose.setOnAction(event -> {
            Path candidate = null;
            Path item = list.getSelectionModel().getSelectedItem();
            if (item != null && Files.isRegularFile(item)) {
                candidate = item;
            } else {
                String text = pathField.getText() == null ? "" : pathField.getText().trim();
                if (!text.isEmpty()) {
                    try {
                        Path typed = Path.of(expandHome(text)).toAbsolutePath().normalize();
                        if (Files.isRegularFile(typed) && text.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                            candidate = typed;
                        }
                    } catch (RuntimeException ignored) {
                        // 路径无法解析时按未选择处理
                    }
                }
            }
            if (candidate == null) {
                message.setText(Lang.t("请选择一个 .jar 文件", "Please select a .jar file"));
                return;
            }
            selected[0] = candidate;
            dialog.close();
        });
        Button cancel = Ui.ghost(Lang.t("取消", "Cancel"), null);
        cancel.setCancelButton(true);
        cancel.setOnAction(event -> dialog.close());

        HBox pathRow = new HBox(8, pathField, go, up);
        pathRow.setAlignment(Pos.CENTER_LEFT);
        HBox buttons = new HBox(10, Ui.spacer(), cancel, choose);
        buttons.setAlignment(Pos.CENTER_RIGHT);
        VBox root = new VBox(10, directoryLabel, pathRow, list, message, buttons);
        root.setPadding(new Insets(16));
        root.getStyleClass().add("page");
        root.getStyleClass().add("root");
        Scene scene = new Scene(root, 680, 520);
        Ui.apply(scene);
        dialog.setScene(scene);
        navigate.run();
        dialog.showAndWait();
        return selected[0];
    }

    /**
     * 展开路径开头的波浪号
     * 把 ~ 或 ~/ 替换为用户主目录
     */
    private static String expandHome(String text) {
        if (text.equals("~")) {
            return System.getProperty("user.home", text);
        }
        if (text.startsWith("~/") || text.startsWith("~\\")) {
            return System.getProperty("user.home", "~") + text.substring(1);
        }
        return text;
    }

    /**
     * 删除实体
     * 确认后删除选中的非内置实体及其 jar 文件，随后刷新列表并保存新的加载顺序
     */
    private void deleteEntity() {
        LoadedEntity selected = entityList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showError(Lang.t("删除失败", "Delete failed"), Lang.t("请先选中一个实体", "Select an entity first"));
            return;
        }
        if (selected.isBuiltin()) {
            showError(Lang.t("无法删除", "Cannot delete"), Lang.t("内置实体不能删除", "Built-in entities cannot be deleted"));
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.initOwner(stage);
        confirm.setTitle(Lang.t("删除实体", "Delete entity"));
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
            boolean defaultValue = defaultEnabled(selected);
            boolean pet = selected.isPet();
            directory.delete(selected);
            loaded.remove(selected);
            if (pet) {
                settings.setPetEnabled(selected.id(), defaultValue, defaultValue);
            } else {
                settings.setItemEnabled(selected.id(), defaultValue, defaultValue);
            }
            saveSettingsQuietly();
            refresh();
            saveOrderFromLoaded();
        } catch (IOException e) {
            showError(Lang.t("删除失败", "Delete failed"), e.getMessage());
        }
    }

    /**
     * 移动选中实体
     * delta 为 -1 上移、1 下移；交换位置后立即保存新的加载顺序并保持选中
     */
    private void moveSelected(int delta) {
        LoadedEntity selected = entityList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        int index = loaded.indexOf(selected);
        int target = index + delta;
        if (index < 0 || target < 0 || target >= loaded.size()) {
            return;
        }
        Collections.swap(loaded, index, target);
        if (!saveOrderFromLoaded()) {
            Collections.swap(loaded, index, target);
            return;
        }
        entityList.getItems().setAll(loaded);
        entityList.getSelectionModel().select(target);
        entityList.scrollTo(target);
    }

    /**
     * 按名称自动排序
     * 按中文拼音/字母正序排列实体显示名，同名时按 id 排序，
     * 保存顺序并保持选中项
     */
    private void autoSortByName() {
        if (loaded.isEmpty()) {
            return;
        }
        LoadedEntity selected = entityList.getSelectionModel().getSelectedItem();
        List<LoadedEntity> backup = new ArrayList<>(loaded);
        EntityDirectory.sortByName(loaded);
        if (!saveOrderFromLoaded()) {
            loaded.clear();
            loaded.addAll(backup);
            return;
        }
        entityList.getItems().setAll(loaded);
        if (selected != null) {
            entityList.getSelectionModel().select(selected);
            entityList.scrollTo(selected);
        }
    }

    /**
     * 保存当前加载顺序
     * 把列表中的实体 id 顺序写入设置并保存，失败时恢复原顺序并提示
     */
    private boolean saveOrderFromLoaded() {
        List<String> previous = settings.entityOrder();
        List<String> order = new ArrayList<>();
        for (LoadedEntity item : loaded) {
            order.add(item.id());
        }
        settings.setEntityOrder(order);
        try {
            settings.save(settingsFile);
            return true;
        } catch (IOException e) {
            settings.setEntityOrder(previous);
            showError(Lang.t("保存失败", "Save failed"), e.getMessage());
            return false;
        }
    }

    /**
     * 打开实体目录
     * 用系统文件管理器打开目录，系统不支持时给出提示
     */
    private void openDirectory() {
        File folder = directory.directory().toFile();
        if (AppSettings.isLinux()) {
            // Linux 下不在界面线程调用 AWT Desktop 或等待外部进程，避免文件管理器启动异常拖死界面
            Thread opener = new Thread(() -> {
                try {
                    ProcessBuilder builder = new ProcessBuilder("xdg-open", folder.getAbsolutePath());
                    builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
                    builder.redirectError(ProcessBuilder.Redirect.DISCARD);
                    builder.start();
                } catch (IOException | RuntimeException error) {
                    Platform.runLater(() -> showError(
                        Lang.t("无法打开", "Cannot open"),
                        error.getMessage() == null ? error.toString() : error.getMessage()
                    ));
                }
            }, "screenwolf-open-folder");
            opener.setDaemon(true);
            opener.start();
            return;
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(folder);
                return;
            }
        } catch (IOException | RuntimeException ignored) {
            // 桌面 API 不可用或在精简桌面环境中失败时走统一错误提示
        }
        showError(Lang.t("无法打开", "Cannot open"), Lang.t("当前系统不支持打开文件夹", "This system cannot open folders"));
    }

    /**
     * 释放列表展示实体
     * 逐个关闭本次加载的实体，不触碰运行时持有的实体
     */
    private void closeLoaded() {
        for (LoadedEntity item : loaded) {
            item.close();
        }
        loaded.clear();
    }

    /**
     * 窗口隐藏清理
     * 释放列表展示实体并清空列表
     */
    private void cleanup() {
        closeLoaded();
        entityList.getItems().clear();
    }

    /**
     * 静默保存设置
     * 用于导入、删除后的状态保存，失败时只输出到控制台
     */
    private void saveSettingsQuietly() {
        try {
            settings.save(settingsFile);
        } catch (IOException e) {
            System.err.println("[screenwolf] 保存实体设置失败：" + e.getMessage());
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
