package com.pinkcandy.screenwolf;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 程序管理窗口
 */
public final class ScreenWolfApp extends Application {
    private final List<PetStage> petStages = new ArrayList<>();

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
            for (PetStage pet : List.copyOf(petStages)) {
                pet.tick(deltaNanos, settings.animationSpeed());
            }
        }
    };

    private Stage manager;
    private Stage petOwner;
    private TrayService tray;
    private PetRepository repository;
    private AppSettings settings;
    private Path dataDirectory;
    private boolean running;
    private boolean quitting;

    private Button startButton;
    private Button settingsButton;
    private Button petsButton;
    private Button aboutButton;
    private Button exitButton;

    @Override
    public void start(Stage primaryStage) {
        Platform.setImplicitExit(false);
        try {
            dataDirectory = resolveDataDirectory();
            Files.createDirectories(dataDirectory);
            repository = new PetRepository(dataDirectory.resolve("pets"));
            settings = AppSettings.load(dataDirectory.resolve("settings.properties"));
        } catch (IOException e) {
            showAlert(Alert.AlertType.ERROR, "启动失败", "无法初始化数据目录：" + e.getMessage());
            Platform.exit();
            return;
        }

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
        stage.setTitle("屏幕有狼");
        Assets.applyIcon(stage);

        VBox root = new VBox(18);
        root.setAlignment(Pos.CENTER);
        root.setPadding(new Insets(24));
        root.setStyle("-fx-background-color: #f7f7fa;");
        root.getChildren().add(createHeader(root));

        startButton = new Button("开始游戏");
        settingsButton = new Button("设置");
        petsButton = new Button("宠物");
        aboutButton = new Button("关于");
        exitButton = new Button("退出");
        for (Button button : List.of(startButton, settingsButton, petsButton, aboutButton, exitButton)) {
            button.setMaxWidth(Double.MAX_VALUE);
            button.setPrefHeight(38);
        }

        startButton.setOnAction(event -> toggleGame());
        settingsButton.setOnAction(event -> openSettings());
        petsButton.setOnAction(event -> openPets());
        aboutButton.setOnAction(event -> openAbout());
        exitButton.setOnAction(event -> quit());

        VBox buttons = new VBox(10, startButton, settingsButton, petsButton, aboutButton, exitButton);
        buttons.prefWidthProperty().bind(Bindings.min(320.0, root.widthProperty().subtract(96)));
        root.getChildren().add(buttons);

        stage.setScene(new Scene(root, 560, 520));
        stage.setResizable(true);
        stage.setMinWidth(460);
        stage.setMinHeight(500);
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

    private Node createHeader(VBox root) {
        Image logo = Assets.load("/images/logo.png");
        if (logo != null) {
            ImageView logoView = new ImageView(logo);
            logoView.setPreserveRatio(true);
            logoView.setSmooth(true);
            logoView.fitWidthProperty().bind(Bindings.min(420.0, root.widthProperty().subtract(96)));
            return logoView;
        }
        Label fallback = new Label("屏幕有狼");
        fallback.setStyle("-fx-font-size: 28px; -fx-font-weight: bold;");
        return fallback;
    }

    private void toggleGame() {
        if (running) {
            endGame();
        } else {
            startGame();
        }
    }

    private void startGame() {
        List<PetDefinition> pets = repository.loadAll();
        if (pets.isEmpty()) {
            showAlert(
                Alert.AlertType.INFORMATION,
                "还没有宠物",
                "请先打开“宠物”窗口，添加一个宠物文件夹。"
            );
            return;
        }

        closePetStages();
        List<String> failures = new ArrayList<>();
        int index = 0;
        Stage owner = petOwner != null ? petOwner : manager;
        for (PetDefinition pet : pets) {
            try {
                petStages.add(new PetStage(pet, settings, index++, owner, this::onPetClosed));
            } catch (RuntimeException e) {
                failures.add(pet.name() + "：" + e.getMessage());
            }
        }
        if (petStages.isEmpty()) {
            setRunning(false);
            showAlert(Alert.AlertType.ERROR, "加载失败", String.join("\n", failures));
            return;
        }
        setRunning(true);
        if (!failures.isEmpty()) {
            showAlert(Alert.AlertType.WARNING, "部分宠物加载失败", String.join("\n", failures));
        }
    }

    private void endGame() {
        closePetStages();
        setRunning(false);
    }

    private void setRunning(boolean value) {
        running = value;
        startButton.setText(value ? "结束游戏" : "开始游戏");
        settingsButton.setDisable(value);
        petsButton.setDisable(value);
        aboutButton.setDisable(value);
        exitButton.setDisable(value);
    }

    private void onPetClosed(PetStage petStage) {
        petStages.remove(petStage);
    }

    private void closePetStages() {
        for (PetStage pet : List.copyOf(petStages)) {
            pet.close();
        }
        petStages.clear();
    }

    private void openSettings() {
        SettingsStage settingsStage = new SettingsStage(
            manager,
            settings,
            dataDirectory.resolve("settings.properties"),
            updated -> settings = updated
        );
        settingsStage.show();
    }

    private void openPets() {
        new PetsStage(manager, repository).show();
    }

    private void openAbout() {
        new AboutStage(manager).show();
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
        closePetStages();
        if (tray != null) {
            tray.dispose();
        }
        closePetOwner();
        if (manager != null) {
            manager.close();
        }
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
        closePetStages();
        if (tray != null) {
            tray.dispose();
        }
        closePetOwner();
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

    private static Path resolveDataDirectory() {
        String configured = System.getProperty("screenwolf.data", "data");
        Path path = Path.of(configured);
        if (!path.isAbsolute()) {
            path = Path.of(System.getProperty("user.dir")).resolve(path);
        }
        return path.toAbsolutePath().normalize();
    }
}
