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
 * 宠物来源管理：内置宠物 + 数据目录中 {@code pets/} 文件夹的宠物 jar。
 *
 * <p>内置宠物随主程序发布、不可删除；扫描、导入、删除用户 jar 时只操作文件，
 * jar 内部资产由 {@link PetJarLoader} 读取。</p>
 */
public final class PetDirectory {
    /** 一次扫描的结果：成功加载的宠物与失败信息。 */
    public record LoadReport(List<LoadedPet> pets, List<String> errors) {
        public boolean isEmpty() {
            return pets.isEmpty();
        }
    }

    private final Path directory;
    private final PetJarLoader loader = new PetJarLoader();

    public PetDirectory(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
    }

    public Path directory() {
        return directory;
    }

    /** 加载内置宠物以及 {@code pets/} 下所有 jar；单个来源失败不会影响其它宠物。 */
    public LoadReport loadAll() {
        List<LoadedPet> pets = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, LoadedPet> byId = new HashMap<>();

        // 内置宠物优先：旧版本放在 pets/ 下的同名示例 jar 会被忽略。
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
                    loaded.close();
                    // 与内置宠物重名的旧 jar 静默忽略，其它重复仍然是错误。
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

    /** 列出宠物 jar，支持 {@code pets/*.jar} 与 {@code pets/<目录>/*.jar}。 */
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
     * 导入一个宠物 jar：先校验，再复制到 pets 目录。
     *
     * @return 已经加载好的宠物；失败时抛出带用户可读消息的异常
     */
    public LoadedPet importJar(Path source) throws IOException {
        Path file = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new IOException("请选择一个宠物 jar 文件");
        }
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("宠物必须是 .jar 文件");
        }
        // 先校验源文件，避免把损坏的 jar 复制进来。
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

    /** 删除宠物 jar。先释放类加载器，避免 Windows 上文件被占用。内置宠物不可删除。 */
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
