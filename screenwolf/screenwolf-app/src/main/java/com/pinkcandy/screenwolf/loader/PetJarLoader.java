package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 宠物 jar 加载器
 *
 * 负责打开宠物 jar，并把 I/O 异常整理为 PetLoadException。jar 由
 * JarPetSource 打开，解析完成后立即关闭，失败信息以「文件名：原因」形式给出，便于界面展示。
 */
public final class PetJarLoader {
    /**
     * 加载宠物
     * 校验 jar 存在后解析为已加载宠物，读取失败时包装为带文件名的加载异常
     */
    public LoadedPet load(Path jarPath) throws PetLoadException {
        Path jarFile = jarPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(jarFile)) {
            throw new PetLoadException(jarFile.getFileName() + "：文件不存在");
        }
        try (JarPetSource source = new JarPetSource(jarFile)) {
            return PetLoader.load(source);
        } catch (IOException e) {
            throw new PetLoadException(jarFile.getFileName() + "：读取失败（" + e.getMessage() + "）", e);
        }
    }
}
