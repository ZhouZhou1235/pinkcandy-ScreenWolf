package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 实体 jar 加载器
 *
 * 负责打开实体 jar，并把 I/O 异常整理为 EntityLoadException。jar 由
 * JarEntitySource 打开，解析完成后立即关闭，失败信息以「文件名：原因」形式给出，便于界面展示。
 */
public final class EntityJarLoader {
    /**
     * 加载实体
     * 校验 jar 存在后解析为已加载实体，读取失败时包装为带文件名的加载异常
     */
    public LoadedEntity load(Path jarPath) throws EntityLoadException {
        Path jarFile = jarPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(jarFile)) {
            throw new EntityLoadException(jarFile.getFileName() + "：文件不存在");
        }
        try (JarEntitySource source = new JarEntitySource(jarFile)) {
            return EntityLoader.load(source);
        } catch (IOException e) {
            throw new EntityLoadException(jarFile.getFileName() + "：读取失败（" + e.getMessage() + "）", e);
        }
    }
}
