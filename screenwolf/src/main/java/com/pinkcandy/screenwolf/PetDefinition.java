package com.pinkcandy.screenwolf;

import javafx.scene.image.Image;

import java.nio.file.Path;
import java.util.List;

/**
 * 已加载的宠物
 */
record PetDefinition(Path directory, String id, String name, int fps, List<Image> frames, Image icon) {
    PetDefinition {
        if (frames == null || frames.isEmpty()) {
            throw new IllegalArgumentException("宠物没有可用帧: " + directory);
        }
        if (fps <= 0) {
            throw new IllegalArgumentException("宠物帧率必须大于 0: " + directory);
        }
        frames = List.copyOf(frames);
        icon = icon == null ? frames.get(0) : icon;
    }

    double baseWidth() {
        return frames.get(0).getWidth();
    }

    double baseHeight() {
        return frames.get(0).getHeight();
    }
}
