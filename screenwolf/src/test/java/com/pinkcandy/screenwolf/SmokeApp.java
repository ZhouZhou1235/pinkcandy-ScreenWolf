package com.pinkcandy.screenwolf;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.List;

/**
 * 非 JUnit 的 JavaFX 冒烟测试：加载 data/pets 下的第一只宠物，显示 2 秒后关闭。
 *
 * <p>只用于本地验证透明窗口与帧动画，不参与正式启动。</p>
 */
public final class SmokeApp extends Application {
    public static void main(String[] args) {
        Application.launch(SmokeApp.class, args);
    }

    @Override
    public void start(Stage ignored) {
        try {
            PetRepository repository = new PetRepository(Path.of(System.getProperty("screenwolf.data", "data"), "pets"));
            List<PetDefinition> pets = repository.loadAll();
            if (pets.isEmpty()) {
                throw new IllegalStateException("data/pets 下没有可用宠物");
            }
            Stage owner = new Stage();
            new SettingsStage(
                owner,
                new AppSettings(),
                Path.of("data", "settings.properties"),
                updated -> {
                }
            );
            new PetsStage(owner, repository);
            new AboutStage(owner);

            PetStage pet = new PetStage(pets.get(0), new AppSettings(), 0, null, stage -> {
            });
            AnimationTimer timer = new AnimationTimer() {
                private long startedAt;

                @Override
                public void handle(long now) {
                    if (startedAt == 0L) {
                        startedAt = now;
                    }
                    pet.tick(16_000_000L, 1.0);
                    if (now - startedAt >= 2_000_000_000L) {
                        stop();
                        pet.close();
                        System.out.println("PET SMOKE OK frames=" + pets.get(0).frames().size());
                        Platform.exit();
                    }
                }
            };
            timer.start();
        } catch (Throwable error) {
            error.printStackTrace();
            Platform.exit();
            System.exit(1);
        }
    }
}
