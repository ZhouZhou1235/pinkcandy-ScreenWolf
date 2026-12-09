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
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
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
 * 程序管理窗口。
 *
 * <p>2.x 起桌宠是独立 jar：本类只负责窗口、设置、启动/结束与把 jar 交给运行时。</p>
 */
public final class ScreenWolfApp extends Application {
    private final AnimationTimer animationTimer = new AnimationTimer() {
        private long lastNanos;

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

    private Stage manager;
    private Stage petOwner;
    private TrayService tray;
    private PetDirectory petDirectory;
    private PetRuntime runtime;
    private GlobalInput globalInput;
    private AppSettings settings;
    private Path dataDirectory;
    private PrintWriter logWriter;
    private boolean running;
    private boolean quitting;
    private boolean reloading;

    private Button startButton;
    private Button petsButton;
    private Button settingsButton;
    private Button reloadButton;
    private Button exitButton;

    @Override
    public void start(Stage primaryStage) {
        Platform.setImplicitExit(false);
        try {
            dataDirectory = DataDirectory.resolve(getParameters().getRaw());
            DataDirectory.prepare(dataDirectory);
            petDirectory = new PetDirectory(dataDirectory.resolve("pets"));
            settings = AppSettings.load(dataDirectory.resolve("settings.properties"));
            openLog();
        } catch (IOException e) {
            showAlert(Alert.AlertType.ERROR, "启动失败", "无法初始化数据目录：" + e.getMessage());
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
            tray = new TrayService(this::showManager, this::quit);
        } catch (RuntimeException e) {
            tray = null;
        }
        // 宠物窗口用这个不可见窗口做 owner：既不会出现在任务栏，也不会因为
        // 管理窗口最小化/隐藏而跟着被隐藏。
        petOwner = createPetOwner();
        manager.show();
        manager.toFront();
        animationTimer.start();
        log("ScreenWolf " + AppInfo.VERSION + " 已启动");
        // 开发/演示用：跳过点击“开始游戏”，直接加载 data/pets 下的宠物。
        if (getParameters().getRaw().contains("--autostart")) {
            Platform.runLater(this::startGame);
        }
    }

    /** 创建宠物窗口的隐藏 owner：1×1、离屏、几乎透明，仅用于归属。 */
    private Stage createPetOwner() {
        Stage owner = new Stage(StageStyle.UTILITY);
        owner.setScene(new Scene(new StackPane(), 1, 1));
        owner.setX(-10000);
        owner.setY(-10000);
        owner.setOpacity(0.01);
        owner.show();
        return owner;
    }

    private Stage buildManager(Stage stage) {
        stage.setTitle(AppInfo.NAME);
        stage.getIcons().clear();
        Assets.applyIcon(stage);

        VBox content = new VBox(20);
        content.setMaxWidth(720);
        content.setMaxHeight(Double.MAX_VALUE);
        content.setPadding(new Insets(28, 28, 22, 28));
        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        content.getChildren().addAll(createBrand(), createActions(), grow, createFooter());

        StackPane page = new StackPane(content);
        page.getStyleClass().add("page");

        Scene scene = new Scene(page, 720, 620);
        Ui.apply(scene);
        stage.setScene(scene);
        stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppKeyPress();
            }
        });
        stage.getScene().addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> {
            if (globalInput != null) {
                globalInput.recordAppMousePress();
            }
        });
        stage.setResizable(true);
        stage.setMinWidth(520);
        stage.setMinHeight(520);
        stage.centerOnScreen();
        stage.setOnCloseRequest(event -> {
            event.consume();
            // 有托盘时关闭窗口只是收进托盘：运行中的宠物继续显示，随时可以从托盘
            // “显示窗口”回来；没有托盘则直接退出程序。
            if (tray != null && tray.available()) {
                stage.hide();
            } else {
                quit();
            }
        });
        setRunning(false);
        return stage;
    }

    private Node createBrand() {
        VBox brand = new VBox(8);
        brand.setAlignment(Pos.CENTER);
        brand.setMaxWidth(720);

        Image logo = Assets.load("/images/logo.png");
        if (logo != null) {
            ImageView logoView = new ImageView(logo);
            logoView.setFitWidth(340);
            logoView.setPreserveRatio(true);
            logoView.setSmooth(true);
            brand.getChildren().add(logoView);
        } else {
            Label title = new Label(AppInfo.NAME);
            title.getStyleClass().add("app-title");
            brand.getChildren().add(title);
        }

        Label tagline = new Label(AppInfo.TAGLINE);
        tagline.getStyleClass().add("tagline");
        tagline.setAlignment(Pos.CENTER);
        tagline.setWrapText(true);
        brand.getChildren().add(tagline);
        return brand;
    }

    private Node createActions() {
        startButton = Ui.primary("开始游戏", "right", Ui.ICON_LARGE);
        startButton.getStyleClass().add("big-button");
        startButton.setPrefHeight(78);
        startButton.setMaxWidth(Double.MAX_VALUE);
        startButton.setGraphic(Assets.icon("right", Ui.ICON_LARGE, Color.WHITE));
        startButton.setOnAction(event -> toggleGame());

        petsButton = Ui.secondary("宠物", "menuGrid", Ui.ICON_LARGE);
        petsButton.getStyleClass().addAll("big-button", "pets-button");
        petsButton.setPrefHeight(78);
        petsButton.setMaxWidth(Double.MAX_VALUE);
        petsButton.setGraphic(Assets.icon("menuGrid", Ui.ICON_LARGE, Ui.ACCENT));
        petsButton.setOnAction(event -> openPets());

        HBox bigRow = new HBox(16, startButton, petsButton);
        bigRow.setMaxWidth(680);
        HBox.setHgrow(startButton, Priority.ALWAYS);
        HBox.setHgrow(petsButton, Priority.ALWAYS);

        settingsButton = Ui.ghost("设置", "gear", Ui.ICON_SMALL);
        settingsButton.getStyleClass().add("small-button");
        settingsButton.setOnAction(event -> openSettings());

        reloadButton = Ui.ghost("重载", "return", Ui.ICON_SMALL);
        reloadButton.getStyleClass().add("small-button");
        reloadButton.setOnAction(event -> reloadProgram());

        exitButton = Ui.ghost("退出", "power", Ui.ICON_SMALL);
        exitButton.getStyleClass().add("small-button");
        exitButton.setOnAction(event -> quit());

        HBox smallRow = new HBox(8, settingsButton, reloadButton, exitButton);
        smallRow.setAlignment(Pos.CENTER_LEFT);

        VBox actions = new VBox(12, bigRow, smallRow);
        actions.setMaxWidth(680);
        return actions;
    }

    private Node createFooter() {
        HBox meta = new HBox(
            16,
            Ui.meta("作者 " + AppInfo.AUTHOR),
            Ui.meta("版本 " + AppInfo.VERSION)
        );
        meta.setAlignment(Pos.CENTER_LEFT);
        return new VBox(10, Ui.divider(), meta);
    }

    private void toggleGame() {
        if (running) {
            endGame();
        } else {
            startGame();
        }
    }

    private void startGame() {
        if (petDirectory == null) {
            showAlert(Alert.AlertType.ERROR, "启动失败", "宠物目录尚未初始化");
            return;
        }
        long startedAt = System.nanoTime();
        PetDirectory.LoadReport report = petDirectory.loadAll();
        if (report.pets().isEmpty()) {
            String detail = report.errors().isEmpty()
                ? "请先打开“宠物”窗口，添加宠物 jar。宠物 jar 需要包含 pet.properties。"
                : String.join("\n", report.errors());
            showAlert(
                report.errors().isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.ERROR,
                "还没有可用的宠物",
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
                ? "请打开“宠物”窗口，勾选至少一只要游玩的宠物。"
                : String.join("\n", report.errors());
            showAlert(Alert.AlertType.INFORMATION, "没有启用任何宠物", detail);
            return;
        }

        List<String> failures = runtime.start(selectedPets, settings, petOwner != null ? petOwner : manager);
        if (runtime.count() == 0) {
            setRunning(false);
            showAlert(Alert.AlertType.ERROR, "加载失败", String.join("\n", failures));
            return;
        }
        setRunning(true);
        long millis = (System.nanoTime() - startedAt) / 1_000_000L;
        log("已启动 " + runtime.count() + " 只宠物（已启用 " + selectedPets.size() + " 只），耗时 " + millis + " ms");

        if (!failures.isEmpty() || !report.errors().isEmpty()) {
            List<String> all = new java.util.ArrayList<>(report.errors());
            all.addAll(failures);
            showAlert(Alert.AlertType.WARNING, "部分宠物加载失败", String.join("\n", all));
        }
    }

    private void endGame() {
        runtime.stop();
        setRunning(false);
        log("已结束游戏");
    }

    private void setRunning(boolean value) {
        running = value;
        startButton.setText(value ? "结束游戏" : "开始游戏");
        startButton.setGraphic(Assets.icon(value ? "stop" : "right", Ui.ICON_LARGE, Color.WHITE));
        settingsButton.setDisable(value);
        petsButton.setDisable(value);
        exitButton.setDisable(value);
    }

    private void openSettings() {
        if (settings == null) {
            return;
        }
        SettingsStage settingsStage = new SettingsStage(
            manager,
            settings,
            dataDirectory.resolve("settings.properties"),
            updated -> {
                settings = updated;
                if (runtime != null) {
                    runtime.applySettings(updated);
                }
            }
        );
        settingsStage.show();
    }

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
     * 异常复位：停止当前运行、释放宠物与系统钩子，再重新加载设置、宠物目录和窗口。
     */
    private void reloadProgram() {
        if (reloading || quitting) {
            return;
        }
        reloading = true;
        try {
            animationTimer.stop();
            if (runtime != null) {
                runtime.stop();
            }
            if (globalInput != null) {
                globalInput.close();
            }
            if (tray != null) {
                tray.dispose();
                tray = null;
            }
            closePetOwner();
            running = false;

            closeLog();
            settings = AppSettings.load(dataDirectory.resolve("settings.properties"));
            petDirectory = new PetDirectory(dataDirectory.resolve("pets"));
            openLog();

            globalInput = new GlobalInput();
            boolean nativeInput = globalInput.start();
            runtime = new PetRuntime(globalInput, dataDirectory.resolve("save"), this::log);

            manager = buildManager(manager);
            try {
                tray = new TrayService(this::showManager, this::quit);
            } catch (RuntimeException e) {
                tray = null;
            }
            petOwner = createPetOwner();
            manager.show();
            manager.toFront();
            animationTimer.start();

            log("程序已重载；系统输入监听：" + (nativeInput ? "已启用" : "不可用，退化为应用内统计"));
        } catch (IOException | RuntimeException e) {
            log("重载失败：" + e.getMessage());
            showAlert(Alert.AlertType.ERROR, "重载失败", e.getMessage());
            animationTimer.start();
        } finally {
            reloading = false;
        }
    }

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
        closePetOwner();
        if (manager != null) {
            manager.close();
        }
        log("已退出");
        closeLog();
        Platform.exit();
        System.exit(0);
    }

    private void closePetOwner() {
        if (petOwner != null) {
            petOwner.close();
            petOwner = null;
        }
    }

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
        closePetOwner();
        closeLog();
    }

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

    private void closeLog() {
        if (logWriter != null) {
            logWriter.close();
            logWriter = null;
        }
    }

    private void log(String message) {
        String line = "[" + LocalDateTime.now() + "] " + message;
        System.out.println("[screenwolf] " + message);
        if (logWriter != null) {
            logWriter.println(line);
        }
    }
}
