package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.data.DataDirectory;
import com.pinkcandy.screenwolf.loader.LoadedPet;
import com.pinkcandy.screenwolf.loader.PetDirectory;
import com.pinkcandy.screenwolf.runtime.GlobalInput;
import com.pinkcandy.screenwolf.runtime.PetRuntime;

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

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 应用主类
 *
 * 负责初始化数据目录与日志、搭建管理窗口和托盘、挂载全局输入监听，
 * 并按开始与结束游戏切换宠物运行时。
 * <p>宠物由透明置顶的独立窗口渲染，主类本身不参与画面绘制。</p>
 */
public final class ScreenWolfApp extends Application {
    // 全局帧定时器，每帧推进输入快照与宠物运行时
    private final AnimationTimer animationTimer = new AnimationTimer() {
        // 上一帧的纳秒时间戳，0 表示尚未建立时间基准
        private long lastNanos;

        /**
         * 每帧回调
         * 跳过首帧以建立时间基准，限制单帧步长后推进输入与宠物运行时
         */
        @Override
        public void handle(long now) {
            if (lastNanos == 0L) {
                lastNanos = now;
                return;
            }
            long deltaNanos = Math.min(now - lastNanos, 100_000_000L);
            lastNanos = now;
            if (globalInput != null) {
                globalInput.updatePointer(false);
            }
            if (runtime != null) {
                runtime.tick(deltaNanos, settings.animationSpeed());
            }
        }
    };

    // 管理窗口
    private Stage manager;
    // 宠物窗口的隐形属主窗口，用来稳定窗口层叠顺序
    private Stage petOwner;
    // 系统托盘，创建失败时为 null
    private TrayService tray;
    // 调试输出窗口，按需创建
    private DebugStage debugStage;
    // 宠物 jar 目录，负责扫描与加载
    private PetDirectory petDirectory;
    // 宠物运行时，驱动所有已启动的宠物
    private PetRuntime runtime;
    // 全局输入监听，采集键鼠活动
    private GlobalInput globalInput;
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
    // 打开宠物管理窗口的按钮
    private Button petsButton;
    // 打开设置窗口的按钮
    private Button settingsButton;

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
            petDirectory = new PetDirectory(dataDirectory.resolve("pets"));
            settings = AppSettings.load(dataDirectory.resolve("settings.properties"));
            Lang.set(settings.language());
            openLog();
        } catch (IOException e) {
            showAlert(Alert.AlertType.ERROR, Lang.t("启动失败", "Start failed"),
                Lang.t("无法初始化数据目录：", "Cannot initialize the data directory: ") + e.getMessage());
            Platform.exit();
            return;
        }

        globalInput = new GlobalInput();
        boolean nativeInput = globalInput.start();
        log("数据目录：" + dataDirectory);
        log("系统输入监听：" + (nativeInput ? "已启用" : "不可用，退化为应用内统计"));

        runtime = new PetRuntime(globalInput, dataDirectory.resolve("save"), this::log);

        manager = buildManager(primaryStage);
        try {
            tray = new TrayService(
                this::showManager,
                this::toggleGame,
                this::openPetsFromTray,
                this::openSettingsFromTray,
                this::openDebugFromTray,
                this::quit
            );
            tray.setGameRunning(false);
            tray.setDebugEnabled(settings.isDebugEnabled());
        } catch (RuntimeException e) {
            tray = null;
        }

        // 宠物窗口的属主不显示内容，只为稳定窗口层叠顺序
        petOwner = createPetOwner();
        manager.show();
        manager.toFront();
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
            // 有托盘时收进托盘，否则直接退出程序
            if (tray != null && tray.available()) {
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
            brand.getChildren().add(title);
        }

        Label tagline = new Label(AppInfo.tagline());
        tagline.getStyleClass().add("tagline");
        tagline.setAlignment(Pos.CENTER);
        tagline.setWrapText(true);
        brand.getChildren().add(tagline);
        return brand;
    }

    /**
     * 创建按钮区
     * 按调试开关决定是否加入调试按钮
     */
    private Node createActions() {
        startButton = Ui.primary(Lang.t("开始游戏", "Start game"), null, Ui.ICON_LARGE);
        startButton.getStyleClass().add("big-button");
        startButton.setPrefHeight(Ui.ICON_LARGE);
        startButton.setMaxWidth(Double.MAX_VALUE);
        startButton.setOnAction(event -> toggleGame());

        petsButton = Ui.secondary(Lang.t("宠物", "Pets"), null, Ui.ICON_LARGE);
        petsButton.getStyleClass().addAll("big-button", "pets-button");
        petsButton.setPrefHeight(Ui.ICON_LARGE);
        petsButton.setMaxWidth(Double.MAX_VALUE);
        petsButton.setOnAction(event -> openPets());

        VBox bigColumn = new VBox(12, startButton, petsButton);
        bigColumn.setMaxWidth(Double.MAX_VALUE);

        settingsButton = Ui.ghost(Lang.t("设置", "Settings"), "gear", Ui.ICON_BUTTON);
        settingsButton.getStyleClass().add("small-button");
        settingsButton.setOnAction(event -> openSettings());

        Button debugButton = null;
        if (settings != null && settings.isDebugEnabled()) {
            debugButton = Ui.ghost(Lang.t("调试", "Debug"), "wrench", Ui.ICON_BUTTON);
            debugButton.getStyleClass().add("small-button");
            debugButton.setOnAction(event -> openDebug());
        }

        Button exitButton = Ui.ghost(Lang.t("退出", "Exit"), "power", Ui.ICON_BUTTON);
        exitButton.getStyleClass().add("small-button");
        exitButton.setOnAction(event -> quit());

        HBox smallRow = debugButton == null
            ? new HBox(8, settingsButton, exitButton)
            : new HBox(8, settingsButton, debugButton, exitButton);
        smallRow.setAlignment(Pos.CENTER_LEFT);

        VBox actions = new VBox(12, bigColumn, smallRow);
        actions.setMaxWidth(Double.MAX_VALUE);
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
     * 加载全部宠物 jar，筛出已启用的宠物后交给运行时启动。
     * 没有可用宠物或所有宠物都加载失败时弹窗提示，成功启动后按设置收起管理窗口。
     */
    private void startGame() {
        if (petDirectory == null) {
            showAlert(Alert.AlertType.ERROR, Lang.t("启动失败", "Start failed"),
                Lang.t("宠物目录尚未初始化", "Pet directory is not initialized"));
            return;
        }
        long startedAt = System.nanoTime();
        PetDirectory.LoadReport report = petDirectory.loadAll();
        if (report.pets().isEmpty()) {
            String detail = report.errors().isEmpty()
                ? Lang.t(
                    "请先打开“宠物”窗口，添加宠物 jar。宠物 jar 需要包含 pet.properties。",
                    "Open the Pets window and add a pet jar. The jar must contain pet.properties."
                )
                : String.join("\n", report.errors());
            showAlert(
                report.errors().isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR,
                Lang.t("还没有可用的宠物", "No pets available"),
                detail
            );
            return;
        }

        runtime.stop();
        List<LoadedPet> selectedPets = new java.util.ArrayList<>();
        for (LoadedPet pet : report.pets()) {
            if (settings.isPetEnabled(pet.id())) {
                selectedPets.add(pet);
            } else {
                pet.close();
            }
        }
        if (selectedPets.isEmpty()) {
            String detail = report.errors().isEmpty()
                ? Lang.t(
                    "请打开“宠物”窗口，勾选至少一只要游玩的宠物。",
                    "Open the Pets window and enable at least one pet."
                )
                : String.join("\n", report.errors());
            showAlert(Alert.AlertType.INFORMATION, Lang.t("没有启用任何宠物", "No pets enabled"), detail);
            return;
        }

        List<String> failures = runtime.start(selectedPets, settings, petOwner != null ? petOwner : manager);
        if (runtime.count() == 0) {
            setRunning(false);
            showAlert(Alert.AlertType.ERROR, Lang.t("加载失败", "Load failed"), String.join("\n", failures));
            return;
        }
        setRunning(true);
        long millis = (System.nanoTime() - startedAt) / 1_000_000L;
        log("已启动 " + runtime.count() + " 只宠物（已启用 " + selectedPets.size() + " 只），耗时 " + millis + " ms");

        if (!failures.isEmpty() || !report.errors().isEmpty()) {
            List<String> all = new java.util.ArrayList<>(report.errors());
            all.addAll(failures);
            showAlert(Alert.AlertType.WARNING, Lang.t("部分宠物加载失败", "Some pets failed to load"),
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
        runtime.stop();
        setRunning(false);
        log("已结束游戏");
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
        petsButton.setDisable(value);

        // 同步托盘菜单中的开始或结束状态
        if (tray != null) {
            tray.setGameRunning(value);
        }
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
                settings = updated;
                if (runtime != null) {
                    runtime.applySettings(updated);
                }

                boolean languageChanged = !previousLanguage.equals(updated.language());
                boolean debugChanged = previousDebug != updated.isDebugEnabled();
                if (languageChanged) {
                    Lang.set(updated.language());
                    closeDebugWindow();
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
                if ((languageChanged || debugChanged) && manager != null) {
                    rebuildManagerContent(manager);
                }
            }
        );
        settingsStage.show();
    }

    /**
     * 打开宠物窗口
     * 用于添加、删除与启用宠物 jar
     */
    private void openPets() {
        if (petDirectory == null || settings == null) {
            return;
        }
        new PetsStage(
            manager,
            petDirectory,
            settings,
            dataDirectory.resolve("settings.properties")
        ).show();
    }

    /**
     * 从托盘打开宠物窗口
     * 先显示管理窗口，再打开宠物管理窗口
     */
    private void openPetsFromTray() {
        showManager();
        openPets();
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
     * 停止定时器与运行时，关闭输入监听、托盘、调试窗口和各窗口后结束 JVM
     */
    void quit() {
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
        closePetOwner();
        if (manager != null) {
            manager.close();
        }
        log("已退出");
        closeLog();
        Platform.exit();
        System.exit(0);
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
        closePetOwner();
        closeLog();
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
