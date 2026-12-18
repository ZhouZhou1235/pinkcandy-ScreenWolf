package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.data.DataDirectory;
import com.pinkcandy.screenwolf.loader.EntityDirectory;
import com.pinkcandy.screenwolf.loader.LoadedEntity;
import com.pinkcandy.screenwolf.runtime.EntityRuntime;
import com.pinkcandy.screenwolf.runtime.GlobalInput;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 应用主类
 *
 * 负责初始化数据目录与日志、搭建管理窗口和托盘、挂载全局输入监听，
 * 并按开始与结束游戏切换宠物运行时。
 * <p>宠物由透明置顶的独立窗口渲染，主类本身不参与画面绘制。</p>
 */
public final class ScreenWolfApp extends Application {
    // 全局帧定时器，游戏运行时每帧推进输入快照与实体运行时
    private final AnimationTimer animationTimer = new AnimationTimer() {
        /**
         * 每帧回调
         * 跳过首帧以建立时间基准，限制单帧步长后推进输入与实体运行时
         */
        @Override
        public void handle(long now) {
            if (lastFrameNanos == 0L) {
                lastFrameNanos = now;
                return;
            }
            long deltaNanos = Math.min(now - lastFrameNanos, 100_000_000L);
            lastFrameNanos = now;
            if (globalInput != null) {
                globalInput.updatePointer(false);
            }
            if (runtime != null) {
                runtime.tick(deltaNanos, settings.animationSpeed());
            }
        }
    };
    // 上一帧的纳秒时间戳，0 表示尚未建立时间基准；停止游戏时清零
    private long lastFrameNanos;

    // 管理窗口
    private Stage manager;
    // 宠物窗口的隐形属主窗口，用来稳定窗口层叠顺序
    private Stage petOwner;
    // 系统托盘，创建失败时为 null
    private TrayService tray;
    // 调试输出窗口，按需创建
    private DebugStage debugStage;
    // 兼容说明窗口，按需创建
    private CompatibilityStage compatibilityStage;
    // 实体 jar 目录，负责扫描与加载宠物与物品
    private EntityDirectory entityDirectory;
    // 实体运行时，驱动所有已启动的宠物与物品
    private EntityRuntime runtime;
    // 全局输入监听，采集键鼠活动
    private GlobalInput globalInput;
    // 系统输入钩子是否已经尝试注册，JNativeHook 注销后无法再次注册，因此只在首次开始游戏时启动一次
    private boolean inputHookStarted;
    // 当前设置
    private AppSettings settings;
    // 数据目录，保存设置、存档与日志
    private Path dataDirectory;
    // 日志文件写入器，打开失败时为 null
    private PrintWriter logWriter;
    // 游戏是否正在运行
    private boolean running;
    // 是否正在退出，防止退出流程重入
    private boolean quitting;

    // 开始或结束游戏的按钮
    private Button startButton;
    // 打开桌面实体窗口的按钮
    private Button entitiesButton;
    // 打开设置窗口的按钮
    private Button settingsButton;
    // 调试模式下的复位按钮
    private Button resetButton;
    // 调试模式下的清除运行实体数据按钮
    private Button clearDataButton;

    /**
     * 启动应用
     * JavaFX 启动回调。初始化数据目录、设置、日志与托盘，构建管理窗口，并在带 --autostart 参数时自动开始游戏。
     */
    @Override
    public void start(Stage primaryStage) {
        Platform.setImplicitExit(false);
        ConsoleLog.install();
        try {
            dataDirectory = DataDirectory.resolve(getParameters().getRaw());
            DataDirectory.prepare(dataDirectory);
            entityDirectory = new EntityDirectory(dataDirectory.resolve(DataDirectory.ENTITIES_DIR));
            settings = AppSettings.load(dataDirectory.resolve("settings.properties"));
            Lang.set(settings.language());
            Ui.setCustomCss(settings.customCss());
            openLog();
        } catch (IOException e) {
            showAlert(Alert.AlertType.ERROR, Lang.t("启动失败", "Start failed"),
                Lang.t("无法初始化数据目录：", "Cannot initialize the data directory: ") + e.getMessage());
            Platform.exit();
            return;
        }

        // 全局输入监听在首次开始游戏时注册系统钩子，并保持到程序退出
        globalInput = new GlobalInput();
        log("数据目录：" + dataDirectory);

        runtime = new EntityRuntime(globalInput, dataDirectory.resolve("save"), this::log);

        manager = buildManager(primaryStage);
        try {
            tray = new TrayService(
                this::showManager,
                this::toggleGame,
                this::openEntitiesFromTray,
                this::openSettingsFromTray,
                this::openDebugFromTray,
                this::quit
            );
            tray.setGameRunning(false);
            tray.setDebugEnabled(settings.isDebugEnabled());
        } catch (RuntimeException e) {
            tray = null;
        }
        refreshStartButtonState();

        // 宠物窗口的属主不显示内容，只为在 Windows 上稳定窗口层叠顺序与隐藏任务栏图标；
        // Linux 下这种移出屏幕的辅助窗口会被 KDE 当成无标题空窗口显示，因此不创建
        petOwner = isWindows() ? createPetOwner() : null;
        manager.show();
        manager.toFront();
        // 后续启动的实例会通过回环端口请求显示管理窗口或开始游戏
        SingleInstance.setHandlers(this::showManager, () -> {
            showManager();
            if (!running) {
                startGame();
            }
        });
        animationTimer.start();
        log("ScreenWolf " + AppInfo.VERSION + " 已启动");

        // 带 --autostart 启动时直接开始游戏
        if (getParameters().getRaw().contains("--autostart")) {
            Platform.runLater(this::startGame);
        }
    }

    /**
     * 创建隐形属主窗口
     * 移出屏幕的极小工具窗口，作为宠物窗口的属主以避免任务栏出现多余图标
     */
    private Stage createPetOwner() {
        Stage owner = new Stage(StageStyle.UTILITY);
        owner.setScene(new Scene(new StackPane(), 1, 1));
        owner.setX(-10000);
        owner.setY(-10000);
        owner.setOpacity(0.01);
        owner.show();
        return owner;
    }

    /**
     * 创建管理窗口
     * 配置管理窗口的图标、尺寸与关闭行为，并构建首屏内容
     */
    private Stage buildManager(Stage stage) {
        stage.getIcons().clear();
        Assets.applyIcon(stage);
        stage.setResizable(true);
        stage.setMinWidth(Ui.WINDOW_MIN_WIDTH);
        stage.setMinHeight(520);
        stage.setOnCloseRequest(event -> {
            event.consume();
            // Linux 不提供托盘，关闭管理窗口直接结束程序；
            // Windows 有托盘时收进托盘，没有托盘时结束程序
            if (isLinux()) {
                quit();
            } else if (tray != null && tray.available()) {
                stage.hide();
            } else {
                quit();
            }
        });
        rebuildManagerContent(stage);
        stage.centerOnScreen();
        return stage;
    }

    /**
     * 重建管理界面
     * 重建管理窗口的场景内容，用于语言或调试开关变化后刷新界面
     */
    private void rebuildManagerContent(Stage stage) {
        stage.setTitle(AppInfo.name());

        VBox content = new VBox(20);
        content.setMaxHeight(Double.MAX_VALUE);
        content.setPadding(new Insets(28, 32, 28, 32));

        content.getChildren().addAll(
            Ui.vspacer(),
            createBrand(),
            createActions(),
            createFooter(),
            Ui.vspacer()
        );

        Scene scene = new Scene(Ui.page(content), Ui.MANAGER_WIDTH, Ui.MANAGER_HEIGHT);
        Ui.apply(scene);
        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppKeyPress();
            }
        });
        scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppMousePress();
            }
        });

        double width = stage.getWidth();
        double height = stage.getHeight();
        stage.setScene(scene);
        if (stage.isShowing() && !Double.isNaN(width) && !Double.isNaN(height)) {
            stage.setWidth(width);
            stage.setHeight(height);
        }
        setRunning(running);
    }

    /**
     * 创建品牌区
     * 优先显示 logo 图片，缺失时退化为文字标题
     */
    private Node createBrand() {
        VBox brand = new VBox(8);
        brand.setAlignment(Pos.CENTER);
        brand.setMaxWidth(Double.MAX_VALUE);

        Image logo = Assets.load("/images/logo.png");
        if (logo != null) {
            ImageView logoView = new ImageView(logo);
            logoView.setFitWidth(Ui.LOGO_WIDTH);
            logoView.setPreserveRatio(true);
            logoView.setSmooth(true);
            brand.getChildren().add(logoView);
        } else {
            Label title = new Label(AppInfo.name());
            title.getStyleClass().add("app-title");
            title.setWrapText(true);
            title.setMaxWidth(Double.MAX_VALUE);
            brand.getChildren().add(title);
        }

        if (settings == null || !settings.hideSubtitle()) {
            String subtitle = settings == null ? "" : settings.subtitle();
            Label tagline = new Label(subtitle == null || subtitle.isBlank() ? AppInfo.tagline() : subtitle);
            tagline.getStyleClass().add("tagline");
            tagline.setAlignment(Pos.CENTER);
            tagline.setWrapText(true);
            tagline.setMaxWidth(Double.MAX_VALUE);
            brand.getChildren().add(tagline);
        }
        return brand;
    }

    /**
     * 创建按钮区
     * 按调试开关决定是否加入调试按钮
     */
    private Node createActions() {
        resetButton = null;
        clearDataButton = null;
        startButton = Ui.primary(Lang.t("开始游戏", "Start game"), null, Ui.ICON_LARGE);
        startButton.getStyleClass().add("big-button");
        startButton.setPrefHeight(Ui.ICON_LARGE);
        startButton.setMaxWidth(Double.MAX_VALUE);
        startButton.setOnAction(event -> toggleGame());

        entitiesButton = Ui.secondary(Lang.t("桌面实体", "Desktop entities"), null, Ui.ICON_LARGE);
        entitiesButton.getStyleClass().addAll("big-button", "pets-button");
        entitiesButton.setPrefHeight(Ui.ICON_LARGE);
        entitiesButton.setMaxWidth(Double.MAX_VALUE);
        entitiesButton.setOnAction(event -> openEntities());

        VBox bigColumn = new VBox(12, startButton, entitiesButton);
        bigColumn.setMaxWidth(Double.MAX_VALUE);

        settingsButton = Ui.ghost(Lang.t("设置", "Settings"), "gear", Ui.ICON_BUTTON);
        settingsButton.getStyleClass().add("small-button");
        settingsButton.setOnAction(event -> openSettings());

        Button debugButton = null;
        if (settings != null && settings.isDebugEnabled()) {
            debugButton = Ui.ghost(Lang.t("日志", "Log"), "wrench", Ui.ICON_BUTTON);
            debugButton.getStyleClass().add("small-button");
            debugButton.setOnAction(event -> openDebug());

            resetButton = Ui.ghost(Lang.t("复位", "Reset"), null);
            resetButton.getStyleClass().add("small-button");
            resetButton.setDisable(!running);
            resetButton.setOnAction(event -> {
                if (runtime != null) {
                    runtime.resetEntities();
                }
            });
            clearDataButton = Ui.ghost(Lang.t("清除数据", "Clear data"), null);
            clearDataButton.getStyleClass().add("small-button");
            clearDataButton.setDisable(!running);
            clearDataButton.setOnAction(event -> {
                if (runtime != null) {
                    runtime.clearRunningStorage();
                }
            });
        }

        // 非 Windows 系统或调试模式下提供兼容说明入口
        Button compatibilityButton = null;
        if (!isWindows() || (settings != null && settings.isDebugEnabled())) {
            compatibilityButton = Ui.ghost(Lang.t("兼容说明", "Compatibility"), "information", Ui.ICON_BUTTON);
            compatibilityButton.getStyleClass().add("small-button");
            compatibilityButton.setOnAction(event -> openCompatibility());
        }

        Button exitButton = Ui.ghost(Lang.t("退出", "Exit"), "power", Ui.ICON_BUTTON);
        exitButton.getStyleClass().add("small-button");
        exitButton.setOnAction(event -> quit());

        HBox smallRow = new HBox(8);
        smallRow.getChildren().add(settingsButton);
        if (debugButton != null) {
            smallRow.getChildren().add(debugButton);
        }
        if (compatibilityButton != null) {
            smallRow.getChildren().add(compatibilityButton);
        }
        smallRow.getChildren().add(exitButton);
        smallRow.setAlignment(Pos.CENTER_LEFT);

        VBox actions = new VBox(12, bigColumn, smallRow);
        actions.setMaxWidth(Double.MAX_VALUE);
        if (resetButton != null && clearDataButton != null) {
            // 调试模式额外提供复位与清除运行实体数据按钮
            HBox debugTools = new HBox(8, resetButton, clearDataButton);
            debugTools.setAlignment(Pos.CENTER_LEFT);
            actions.getChildren().add(debugTools);
        }
        // 没有启用任何实体时开始游戏按钮不可用
        refreshStartButtonState();
        return actions;
    }

    /**
     * 创建底部信息栏
     * 显示作者与版本号
     */
    private Node createFooter() {
        HBox meta = new HBox(
            16,
            Ui.meta(Lang.t("作者：", "Author: ") + AppInfo.author()),
            Ui.meta(Lang.t("版本：", "Version: ") + AppInfo.VERSION)
        );
        meta.setAlignment(Pos.CENTER_LEFT);
        return new VBox(10, Ui.divider(), meta);
    }

    /**
     * 切换游戏状态
     * 在开始游戏与结束游戏之间切换
     */
    private void toggleGame() {
        if (running) {
            endGame();
        } else {
            startGame();
        }
    }

    /**
     * 开始游戏
     * 加载 entities 目录中的全部实体 jar，按保存的加载顺序启动已启用的宠物与物品。
     * 只要存在任意启用的实体就可以开始游戏；全部实体都未启用时提示并释放已加载实体，
     * 成功启动后按设置收起管理窗口。
     */
    private void startGame() {
        if (entityDirectory == null) {
            showAlert(Alert.AlertType.ERROR, Lang.t("启动失败", "Start failed"),
                Lang.t("实体目录尚未初始化", "Entity directory is not initialized"));
            return;
        }
        long startedAt = System.nanoTime();
        EntityDirectory.LoadReport report = entityDirectory.loadAll();
        if (!report.errors().isEmpty()) {
            log("实体加载失败：" + String.join("；", report.errors()));
        }

        runtime.stop();
        // 按用户手动调整或自动排序后的实体加载顺序启动实体
        List<LoadedEntity> ordered = EntityDirectory.orderBy(report.entities(), settings.entityOrder());
        List<LoadedEntity> selectedPets = new java.util.ArrayList<>();
        List<LoadedEntity> items = new java.util.ArrayList<>();
        for (LoadedEntity entity : ordered) {
            if (entity.isPet()) {
                if (settings.isPetEnabled(entity.id(), entity.petDescriptor().defaultEnabled())) {
                    selectedPets.add(entity);
                } else {
                    entity.close();
                }
            } else if (entity.isItem()) {
                items.add(entity);
            }
        }
        long enabledItemCount = items.stream()
            .filter(item -> settings.isItemEnabled(item.id(), item.itemDescriptor().defaultEnabled()))
            .count();
        if (selectedPets.isEmpty() && enabledItemCount == 0) {
            items.forEach(LoadedEntity::close);
            String detail = report.errors().isEmpty()
                ? Lang.t(
                    "请在“桌面实体”窗口勾选至少一个实体。",
                    "Enable at least one entity in the Desktop entities window."
                )
                : String.join("\n", report.errors());
            showAlert(Alert.AlertType.INFORMATION, Lang.t("没有启用任何实体", "No entities enabled"), detail);
            refreshStartButtonState();
            return;
        }

        // Windows 使用隐形属主窗口稳定层叠；Linux 不使用属主，避免管理窗口隐藏时桌宠被窗口管理器一并隐藏
        Window entityOwner = petOwner != null ? petOwner : (isWindows() ? manager : null);
        List<String> failures = runtime.start(selectedPets, items, settings, entityOwner);
        if (runtime.count() == 0 && runtime.itemCount() == 0) {
            runtime.stop();
            setRunning(false);
            showAlert(Alert.AlertType.ERROR, Lang.t("加载失败", "Load failed"), String.join("\n", failures));
            return;
        }
        // 系统输入钩子只注册一次并保持到程序退出；JNativeHook 注销后事件分发器已被关闭，不能重新注册
        if (globalInput != null && !inputHookStarted) {
            inputHookStarted = true;
            boolean nativeInput = globalInput.start();
            log("系统输入监听：" + (nativeInput ? "已启用" : "不可用，退化为应用内统计"));
        }
        setRunning(true);
        lastFrameNanos = 0L;
        animationTimer.start();
        long millis = (System.nanoTime() - startedAt) / 1_000_000L;
        log("已启动 " + runtime.count() + " 只宠物、" + runtime.itemCount() + " 个物品，耗时 " + millis + " ms");

        if (!failures.isEmpty() || !report.errors().isEmpty()) {
            List<String> all = new java.util.ArrayList<>(report.errors());
            all.addAll(failures);
            showAlert(Alert.AlertType.WARNING, Lang.t("部分实体加载失败", "Some entities failed to load"),
                String.join("\n", all));
        }

        // 按设置决定开始游戏后是否收起管理窗口
        if (settings.closeManagerOnStart() && manager != null && manager.isShowing()) {
            manager.hide();
        }
    }

    /**
     * 结束游戏
     * 停止宠物运行时并恢复管理窗口的按钮状态
     */
    private void endGame() {
        // 先停掉帧定时器，再关闭全部实体窗口，避免停止后主线程仍被每帧回调占用
        animationTimer.stop();
        lastFrameNanos = 0L;
        runtime.stop();
        // 不注销 JNativeHook 系统钩子：注销会终止其事件分发线程，之后重新注册会触发 RejectedExecutionException
        setRunning(false);
        log("已结束游戏");
        // 主动触发一次垃圾回收，让已关闭窗口的像素帧与类加载器内存尽快归还
        Platform.runLater(System::gc);
    }

    /**
     * 更新运行状态
     * 同步按钮文案、可用状态与托盘菜单
     */
    private void setRunning(boolean value) {
        running = value;
        if (startButton != null) {
            startButton.setText(value ? Lang.t("结束游戏", "End game") : Lang.t("开始游戏", "Start game"));
        }
        settingsButton.setDisable(value);
        // 桌面实体窗口只在游戏未运行时可用
        if (entitiesButton != null) {
            entitiesButton.setDisable(value);
        }
        // 复位与清除数据只作用于运行中的实体
        if (resetButton != null) {
            resetButton.setDisable(!value);
        }
        if (clearDataButton != null) {
            clearDataButton.setDisable(!value);
        }

        // 同步托盘菜单中的开始或结束状态
        if (tray != null) {
            tray.setGameRunning(value);
        }
        refreshStartButtonState();
    }

    /**
     * 刷新开始游戏按钮状态
     * 游戏运行期间按钮保持可用（用于结束游戏）；未运行时只有在存在启用实体时才可用。
     * 同时把是否可开始同步给托盘菜单
     */
    private void refreshStartButtonState() {
        if (startButton == null) {
            return;
        }
        boolean canStart = hasEnabledEntity();
        startButton.setDisable(!running && !canStart);
        if (tray != null) {
            tray.setCanStart(canStart);
        }
    }

    /**
     * 判断是否存在启用的实体
     * 扫描实体目录，只要有一个启用状态的宠物或物品就返回真；检查完释放本次加载的实体
     */
    private boolean hasEnabledEntity() {
        if (entityDirectory == null || settings == null) {
            return false;
        }
        EntityDirectory.LoadReport report = entityDirectory.loadAll();
        boolean enabled = false;
        try {
            for (LoadedEntity entity : report.entities()) {
                if (entity.isPet()) {
                    if (settings.isPetEnabled(entity.id(), entity.petDescriptor().defaultEnabled())) {
                        enabled = true;
                        break;
                    }
                } else if (entity.isItem()) {
                    if (settings.isItemEnabled(entity.id(), entity.itemDescriptor().defaultEnabled())) {
                        enabled = true;
                        break;
                    }
                }
            }
        } finally {
            report.entities().forEach(LoadedEntity::close);
        }
        return enabled;
    }

    /**
     * 打开设置窗口
     * 保存后把变更同步到运行时、托盘与界面
     */
    private void openSettings() {
        if (settings == null) {
            return;
        }
        SettingsStage settingsStage = new SettingsStage(
            manager,
            settings,
            dataDirectory.resolve("settings.properties"),
            updated -> {
                String previousLanguage = settings.language();
                boolean previousDebug = settings.isDebugEnabled();
                String previousSubtitle = settings.subtitle();
                boolean previousHideSubtitle = settings.hideSubtitle();
                String previousCss = settings.customCss();
                settings = updated;
                if (runtime != null) {
                    runtime.applySettings(updated);
                }

                boolean languageChanged = !previousLanguage.equals(updated.language());
                boolean debugChanged = previousDebug != updated.isDebugEnabled();
                boolean subtitleChanged = !previousSubtitle.equals(updated.subtitle())
                    || previousHideSubtitle != updated.hideSubtitle();
                boolean cssChanged = !previousCss.equals(updated.customCss());
                if (cssChanged) {
                    Ui.setCustomCss(updated.customCss());
                }
                if (languageChanged) {
                    Lang.set(updated.language());
                    closeDebugWindow();
                    if (compatibilityStage != null) {
                        compatibilityStage.applyLanguage();
                    }
                }
                if (tray != null) {
                    if (languageChanged) {
                        tray.applyLanguage();
                    }
                    if (debugChanged) {
                        tray.setDebugEnabled(updated.isDebugEnabled());
                    }
                }
                if (debugChanged && !updated.isDebugEnabled()) {
                    closeDebugWindow();
                }
                if ((languageChanged || debugChanged || subtitleChanged || cssChanged) && manager != null) {
                    rebuildManagerContent(manager);
                }
            }
        );
        settingsStage.show();
    }

    /**
     * 打开桌面实体窗口
     * 统一管理宠物与物品的启用、导入、删除与加载顺序，只在游戏未运行时可用
     */
    private void openEntities() {
        if (entityDirectory == null || settings == null || running) {
            return;
        }
        new EntityStage(
            manager,
            entityDirectory,
            settings,
            dataDirectory.resolve("settings.properties")
        ).show();
        // 实体启用状态或增删可能已变化，返回后刷新开始游戏按钮
        refreshStartButtonState();
    }

    /**
     * 从托盘打开桌面实体窗口
     * 先显示管理窗口，再打开桌面实体窗口
     */
    private void openEntitiesFromTray() {
        showManager();
        openEntities();
    }

    /**
     * 从托盘打开设置窗口
     * 先显示管理窗口，再打开设置窗口
     */
    private void openSettingsFromTray() {
        showManager();
        openSettings();
    }

    /**
     * 打开调试窗口
     * 显示调试输出窗口，退出过程中忽略该请求
     */
    private void openDebug() {
        if (quitting) {
            return;
        }
        if (debugStage == null) {
            debugStage = new DebugStage(manager);
        }
        debugStage.show();
    }

    /**
     * 从托盘打开调试窗口
     * 先显示管理窗口，再打开调试输出窗口
     */
    private void openDebugFromTray() {
        showManager();
        openDebug();
    }

    /**
     * 关闭调试窗口
     * 释放调试输出窗口
     */
    private void closeDebugWindow() {
        if (debugStage != null) {
            debugStage.close();
            debugStage = null;
        }
    }

    /**
     * 打开兼容说明窗口
     * 首次调用时创建，之后重复点击只把窗口提到最前
     */
    private void openCompatibility() {
        if (quitting) {
            return;
        }
        if (compatibilityStage == null) {
            compatibilityStage = new CompatibilityStage(manager);
        }
        compatibilityStage.show();
    }

    /**
     * 关闭兼容说明窗口
     */
    private void closeCompatibilityWindow() {
        if (compatibilityStage != null) {
            compatibilityStage.close();
            compatibilityStage = null;
        }
    }

    /**
     * 显示管理窗口
     * 最小化时先还原，再前置到最前
     */
    private void showManager() {
        if (quitting || manager == null) {
            return;
        }
        if (manager.isIconified()) {
            manager.setIconified(false);
        }
        manager.show();
        manager.toFront();
    }

    /**
     * 退出程序
     * 先启动退出看门狗，再逐项执行清理并结束 JVM。清理步骤即使抛异常或因注销系统钩子而阻塞，
     * 看门狗也会在限定时间内强制结束进程，避免任务管理器残留 OpenJDK 进程
     */
    void quit() {
        if (quitting) {
            return;
        }
        quitting = true;
        // 看门狗为非守护线程：正常退出时随进程结束，清理卡住时由它强制终止 JVM
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(1500L);
            } catch (InterruptedException ignored) {
                // 被中断也继续执行强制退出
            }
            Runtime.getRuntime().halt(0);
        }, "screenwolf-exit-watchdog");
        watchdog.setDaemon(false);
        watchdog.start();

        runQuietly(animationTimer::stop);
        runQuietly(() -> {
            if (runtime != null) {
                runtime.stop();
            }
        });
        runQuietly(() -> {
            if (globalInput != null) {
                globalInput.close();
            }
        });
        runQuietly(() -> {
            if (tray != null) {
                tray.dispose();
            }
        });
        runQuietly(this::closeDebugWindow);
        runQuietly(this::closeCompatibilityWindow);
        runQuietly(this::closePetOwner);
        runQuietly(() -> {
            if (manager != null) {
                manager.close();
            }
        });
        runQuietly(() -> log("已退出"));
        runQuietly(this::closeLog);
        runQuietly(SingleInstance::release);
        runQuietly(Platform::exit);
        System.exit(0);
    }

    /**
     * 判断当前是否为 Windows 系统
     */
    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    /**
     * 判断当前是否为 Linux 系统
     */
    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    }

    /**
     * 安全执行清理步骤
     * 捕获任意异常并输出到标准错误，避免某一步失败导致后续退出流程无法执行
     */
    private static void runQuietly(Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            System.err.println("[screenwolf] 退出清理失败：" + error);
        }
    }

    /**
     * 关闭属主窗口
     * 销毁隐形属主窗口并清空引用
     */
    private void closePetOwner() {
        if (petOwner != null) {
            petOwner.close();
            petOwner = null;
        }
    }

    /**
     * 退出清理
     * JavaFX 退出回调。在窗口关闭时释放运行时、输入监听、托盘与日志等资源，已由 quit 处理过则跳过。
     */
    @Override
    public void stop() {
        if (quitting) {
            return;
        }
        quitting = true;
        animationTimer.stop();
        if (runtime != null) {
            runtime.stop();
        }
        if (globalInput != null) {
            globalInput.close();
        }
        if (tray != null) {
            tray.dispose();
        }
        closeDebugWindow();
        closeCompatibilityWindow();
        closePetOwner();
        closeLog();
        SingleInstance.release();
    }

    /**
     * 显示提示框
     * 弹出模态提示框，管理窗口可见时以其为属主
     */
    private void showAlert(Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        if (manager != null && manager.isShowing()) {
            alert.initOwner(manager);
        }
        alert.showAndWait();
    }

    /**
     * 打开日志文件
     * 在数据目录下以追加方式写入，失败时只输出到控制台
     */
    private void openLog() {
        try {
            Path logFile = dataDirectory.resolve("logs").resolve("screenwolf.log");
            Files.createDirectories(logFile.getParent());
            logWriter = new PrintWriter(
                Files.newBufferedWriter(
                    logFile,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
                ),
                true
            );
        } catch (IOException e) {
            System.err.println("[screenwolf] 无法创建日志文件：" + e.getMessage());
        }
    }

    /**
     * 关闭日志文件
     * 释放日志文件写入器
     */
    private void closeLog() {
        if (logWriter != null) {
            logWriter.close();
            logWriter = null;
        }
    }

    /**
     * 输出日志
     * 带时间戳写入控制台与日志文件
     */
    private void log(String message) {
        String line = "[" + LocalDateTime.now() + "] " + message;
        System.out.println("[screenwolf] " + message);
        if (logWriter != null) {
            logWriter.println(line);
        }
    }
}
