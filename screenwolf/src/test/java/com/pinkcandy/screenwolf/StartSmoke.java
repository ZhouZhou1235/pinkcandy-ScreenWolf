package com.pinkcandy.screenwolf;

import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.WindowEvent;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.List;

/**
 * 非 JUnit 的流程冒烟：启动管理窗口 → 开始游戏 → 验证按钮/宠物窗口 → 结束游戏。
 */
public final class StartSmoke extends Application {
    private ScreenWolfApp app;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage ignored) {
        app = new ScreenWolfApp();
        app.start(new Stage());
        Platform.runLater(this::verifyStarted);
    }

    private void verifyStarted() {
        Stage manager = findManager();
        if (!manager.isResizable()) {
            fail("管理窗口不可缩放");
            return;
        }
        if (manager.getIcons().isEmpty()) {
            fail("管理窗口没有程序图标");
            return;
        }
        ImageView logo = findImageView((Parent) manager.getScene().getRoot());
        if (logo == null || logo.getImage() == null) {
            fail("管理窗口没有 Logo 图片");
            return;
        }
        if (manager.getScene().getRoot().lookupAll(".button").size() != 5) {
            fail("管理窗口按钮数量不是 5");
            return;
        }
        Button start = button(manager, "开始游戏");
        if (start == null) {
            fail("找不到开始游戏按钮");
            return;
        }
        start.fire();

        PauseTransition pause = new PauseTransition(Duration.millis(400));
        pause.setOnFinished(event -> verifyRunning(manager));
        pause.play();
    }

    private void verifyRunning(Stage manager) {
        Button end = button(manager, "结束游戏");
        Button settings = button(manager, "设置");
        Button pets = button(manager, "宠物");
        Button about = button(manager, "关于");
        Button exit = button(manager, "退出");
        if (end == null || settings == null || pets == null || about == null || exit == null) {
            fail("开始后找不到按钮");
            return;
        }
        if (!settings.isDisabled() || !pets.isDisabled() || !about.isDisabled() || !exit.isDisabled()) {
            fail("开始后其它按钮没有被禁用");
            return;
        }

        Stage pet = petWindow(manager);
        if (pet == null) {
            fail("开始后没有宠物窗口");
            return;
        }
        if (pet.getOwner() == manager) {
            fail("宠物窗口仍以管理窗口为 owner（最小化/隐藏管理窗口时会跟着消失）");
            return;
        }
        if (!pet.isAlwaysOnTop()) {
            fail("宠物窗口没有置顶");
            return;
        }
        Canvas petCanvas = findCanvas((Parent) pet.getScene().getRoot());
        if (petCanvas == null || petCanvas.getGraphicsContext2D().isImageSmoothing()) {
            fail("宠物窗口没有启用像素级显示");
            return;
        }
        PetDefinition definition = petDefinition(pet.getTitle());
        if (definition == null) {
            fail("找不到宠物定义：" + pet.getTitle());
            return;
        }
        double factor = pet.getWidth() / definition.baseWidth();
        if (Math.abs(factor - Math.rint(factor)) > 0.001) {
            fail("宠物缩放不是整数倍：" + factor);
            return;
        }

        // 运行中关闭管理窗口：应该收进托盘，宠物窗口必须继续显示。
        manager.fireEvent(new WindowEvent(manager, WindowEvent.WINDOW_CLOSE_REQUEST));
        PauseTransition pause = new PauseTransition(Duration.millis(400));
        pause.setOnFinished(event -> verifyClosedToTray(manager, pet));
        pause.play();
    }

    private void verifyClosedToTray(Stage manager, Stage pet) {
        if (manager.isShowing()) {
            fail("运行中关闭管理窗口后窗口仍然显示");
            return;
        }
        if (!pet.isShowing()) {
            fail("关闭管理窗口后宠物窗口被一起隐藏了");
            return;
        }
        manager.show();
        manager.toFront();
        Button end = button(manager, "结束游戏");
        if (end == null) {
            fail("重新打开管理窗口后找不到结束游戏按钮");
            return;
        }
        end.fire();
        PauseTransition pause = new PauseTransition(Duration.millis(400));
        pause.setOnFinished(event -> verifyStopped(manager));
        pause.play();
    }

    private void verifyStopped(Stage manager) {
        if (petWindow(manager) != null) {
            fail("结束游戏后仍有宠物窗口");
            return;
        }
        Button start = button(manager, "开始游戏");
        Button settings = button(manager, "设置");
        Button pets = button(manager, "宠物");
        Button about = button(manager, "关于");
        Button exit = button(manager, "退出");
        if (start == null || settings == null || pets == null || about == null || exit == null) {
            fail("结束游戏后找不到按钮");
            return;
        }
        if (settings.isDisabled() || pets.isDisabled() || about.isDisabled() || exit.isDisabled()) {
            fail("结束游戏后按钮状态没有恢复");
            return;
        }
        System.out.println("START SMOKE OK");
        System.out.flush();
        app.quit();
    }

    private static Stage findManager() {
        return Window.getWindows().stream()
            .filter(window -> window instanceof Stage stage
                && stage.isShowing()
                && "屏幕有狼".equals(stage.getTitle()))
            .map(window -> (Stage) window)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("找不到管理窗口"));
    }

    private static Stage petWindow(Stage manager) {
        return Window.getWindows().stream()
            .filter(window -> window instanceof Stage stage
                && stage != manager
                && stage.isShowing()
                && stage.getScene() != null
                && findCanvas((Parent) stage.getScene().getRoot()) != null)
            .map(window -> (Stage) window)
            .findFirst()
            .orElse(null);
    }

    private static Button button(Stage stage, String text) {
        List<Node> nodes = stage.getScene().getRoot().lookupAll(".button").stream().toList();
        return nodes.stream()
            .filter(node -> node instanceof Button button && text.equals(button.getText()))
            .map(node -> (Button) node)
            .findFirst()
            .orElse(null);
    }

    private static ImageView findImageView(Parent root) {
        for (Node node : root.getChildrenUnmodifiable()) {
            if (node instanceof ImageView imageView) {
                return imageView;
            }
            if (node instanceof Parent parent) {
                ImageView nested = findImageView(parent);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static Canvas findCanvas(Parent root) {
        for (Node node : root.getChildrenUnmodifiable()) {
            if (node instanceof Canvas canvas) {
                return canvas;
            }
            if (node instanceof Parent parent) {
                Canvas nested = findCanvas(parent);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static PetDefinition petDefinition(String name) {
        try {
            String data = System.getProperty("screenwolf.data", "data");
            PetRepository repository = new PetRepository(Path.of(data, "pets"));
            return repository.loadAll().stream()
                .filter(definition -> definition.name().equals(name))
                .findFirst()
                .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    private static void fail(String message) {
        System.err.println("START SMOKE FAIL: " + message);
        Platform.exit();
        System.exit(1);
    }
}
