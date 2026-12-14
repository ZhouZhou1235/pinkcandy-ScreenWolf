package com.pinkcandy.screenwolf.loader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 宠物目录
 *
 * 负责扫描 pets 目录、汇总内置与 jar 宠物、导入和删除宠物 jar。内置宠物先注册并占用各自的 id，
 * jar 宠物与已有 id 冲突时会被关闭，jar 之间的冲突还会记录错误。报告中的宠物由调用方负责关闭。
 */
public final class PetDirectory {
    /**
     * 加载报告
     *
     * 一次加载的结果，包含成功加载的宠物与失败原因。pets 与 errors 都不可修改，errors 逐条对应
     * 加载失败的原因，可直接展示给用户。
     */
    public record LoadReport(List<LoadedPet> pets, List<String> errors) {
        /**
         * 判断空结果
         * 是否没有加载到任何宠物
         */
        public boolean isEmpty() {
            return pets.isEmpty();
        }
    }

    // 宠物目录的绝对路径
    private final Path directory;
    // 复用的 jar 宠物加载器，自身无状态
    private final PetJarLoader loader = new PetJarLoader();

    /**
     * 创建实例
     * 规范化目录路径并确保目录存在
     */
    public PetDirectory(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
    }

    /**
     * 获取目录
     * 返回宠物目录的绝对路径
     */
    public Path directory() {
        return directory;
    }

    /**
     * 加载全部宠物
     * 先注册内置宠物再加载目录中的 jar，按名称排序返回报告。单个宠物失败只记录错误并继续，
     * 目录扫描失败时直接返回已有结果。
     */
    public LoadReport loadAll() {
        List<LoadedPet> pets = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, LoadedPet> byId = new HashMap<>();

        // 内置宠物优先注册，先占用各自的 id
        try {
            for (LoadedPet builtin : BuiltinPets.loadAll()) {
                LoadedPet previous = byId.putIfAbsent(builtin.id(), builtin);
                if (previous != null) {
                    builtin.close();
                } else {
                    pets.add(builtin);
                }
            }
        } catch (PetLoadException e) {
            errors.add(e.getMessage());
        }

        List<Path> jars;
        try {
            jars = listJars();
        } catch (IOException e) {
            errors.add("无法扫描宠物目录：" + e.getMessage());
            return new LoadReport(List.copyOf(pets), List.copyOf(errors));
        }
        for (Path jar : jars) {
            try {
                LoadedPet loaded = loader.load(jar);
                LoadedPet previous = byId.putIfAbsent(loaded.id(), loaded);
                if (previous != null) {
                    // id 重复时关闭新实例，内置宠物优先占用 id
                    loaded.close();
                    if (!previous.isBuiltin()) {
                        errors.add(jar.getFileName() + "：宠物 id 重复（" + loaded.id() + "）");
                    }
                    continue;
                }
                pets.add(loaded);
            } catch (PetLoadException e) {
                errors.add(e.getMessage());
            }
        }
        pets.sort(Comparator.comparing(LoadedPet::name, String.CASE_INSENSITIVE_ORDER));
        return new LoadReport(List.copyOf(pets), List.copyOf(errors));
    }

    /**
     * 列出 jar 文件
     * 扫描目录及一级子目录，跳过隐藏文件并按路径排序
     */
    public List<Path> listJars() throws IOException {
        try (Stream<Path> stream = Files.walk(directory, 2)) {
            return stream
                .filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .filter(path -> !path.getFileName().toString().startsWith("."))
                .sorted()
                .toList();
        }
    }

    /**
     * 导入宠物 jar
     * 校验并复制外部 jar 到宠物目录，返回加载好的宠物。复制前先完整加载一次，避免坏 jar 落盘；
     * 与内置 id 冲突或同名文件已存在时拒绝导入，复制后加载失败会删除副本。
     */
    public LoadedPet importJar(Path source) throws IOException {
        Path file = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new IOException("请选择一个宠物 jar 文件");
        }
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("宠物必须是 .jar 文件");
        }

        // 先完整加载校验，避免把损坏的 jar 复制进目录
        LoadedPet validated;
        try {
            validated = loader.load(file);
        } catch (PetLoadException e) {
            throw new IOException(e.getMessage(), e);
        }
        try {
            if (BuiltinPets.isBuiltinId(validated.id())) {
                throw new IOException("该宠物与内置宠物 id 重复：" + validated.id());
            }
        } finally {
            validated.close();
        }
        Path target = directory.resolve(file.getFileName().toString());
        if (target.equals(file)) {
            throw new IOException("这个 jar 已经在宠物目录中了");
        }
        if (Files.exists(target)) {
            throw new IOException("已存在同名宠物 jar：" + target.getFileName());
        }
        try {
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IOException("复制宠物 jar 失败：" + e.getMessage(), e);
        }
        try {
            return loader.load(target);
        } catch (PetLoadException e) {
            Files.deleteIfExists(target);
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * 删除宠物
     * 删除宠物 jar，仅允许删除目录内的非内置宠物
     */
    public void delete(LoadedPet pet) throws IOException {
        if (pet.isBuiltin()) {
            throw new IOException("内置宠物不能删除");
        }
        Path jar = pet.jar();
        if (jar == null) {
            throw new IOException("宠物没有对应的 jar 文件");
        }
        Path normalized = jar.toAbsolutePath().normalize();
        if (!normalized.startsWith(directory)) {
            throw new IOException("只能删除 pets 目录中的宠物");
        }
        pet.close();
        Files.deleteIfExists(normalized);
    }
}
