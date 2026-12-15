package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.entity.EntityKind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 实体目录
 *
 * 负责扫描 entities 目录、汇总内置与 jar 实体、导入和删除实体 jar。宠物与物品都作为桌面实体管理，
 * 内置实体先注册并占用各自的 id，jar 实体与已有 id 冲突时会被关闭，jar 之间的冲突还会记录错误。
 * 报告中的实体由调用方负责关闭。
 */
public final class EntityDirectory {
    /**
     * 加载报告
     *
     * 一次加载的结果，包含成功加载的全部实体与失败原因。entities 与 errors 都不可修改，
     * errors 逐条对应加载失败的原因，可直接展示给用户。
     */
    public record LoadReport(List<LoadedEntity> entities, List<String> errors) {
        /**
         * 判断空结果
         * 是否没有加载到任何实体
         */
        public boolean isEmpty() {
            return entities.isEmpty();
        }

        /**
         * 筛选宠物
         * 返回本次加载结果中的全部宠物实体
         */
        public List<LoadedEntity> pets() {
            return entities.stream().filter(LoadedEntity::isPet).toList();
        }

        /**
         * 筛选物品
         * 返回本次加载结果中的全部物品实体
         */
        public List<LoadedEntity> items() {
            return entities.stream().filter(LoadedEntity::isItem).toList();
        }
    }

    // 实体目录的绝对路径
    private final Path directory;
    // 复用的 jar 实体加载器，自身无状态
    private final EntityJarLoader loader = new EntityJarLoader();

    /**
     * 创建实例
     * 规范化目录路径并确保目录存在
     */
    public EntityDirectory(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
    }

    /**
     * 获取目录
     * 返回实体目录的绝对路径
     */
    public Path directory() {
        return directory;
    }

    /**
     * 加载全部实体
     * 先注册内置实体再加载目录中的 jar，按名称排序返回报告。单个实体失败只记录错误并继续，
     * 目录扫描失败时直接返回已有结果。
     */
    public LoadReport loadAll() {
        List<LoadedEntity> entities = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, LoadedEntity> byId = new HashMap<>();

        // 内置实体优先注册，先占用各自的 id
        try {
            for (LoadedEntity builtin : BuiltinEntities.loadAll()) {
                LoadedEntity previous = byId.putIfAbsent(builtin.id(), builtin);
                if (previous != null) {
                    builtin.close();
                } else {
                    entities.add(builtin);
                }
            }
        } catch (EntityLoadException e) {
            errors.add(e.getMessage());
        }

        List<Path> jars;
        try {
            jars = listJars();
        } catch (IOException e) {
            errors.add("无法扫描实体目录：" + e.getMessage());
            return new LoadReport(List.copyOf(entities), List.copyOf(errors));
        }
        for (Path jar : jars) {
            try {
                LoadedEntity loaded = loader.load(jar);
                LoadedEntity previous = byId.putIfAbsent(loaded.id(), loaded);
                if (previous != null) {
                    // id 重复时关闭新实例，内置实体优先占用 id
                    loaded.close();
                    if (!previous.isBuiltin()) {
                        errors.add(jar.getFileName() + "：实体 id 重复（" + loaded.id() + "）");
                    }
                    continue;
                }
                entities.add(loaded);
            } catch (EntityLoadException e) {
                errors.add(e.getMessage());
            }
        }
        sortByName(entities);
        return new LoadReport(List.copyOf(entities), List.copyOf(errors));
    }

    /**
     * 按名称排序
     * 使用中文排序规则，按拼音字母正序排列（如“蓝狗”在“玩具骨头”前），
     * 名称相同时再按实体 id 忽略大小写排序
     */
    public static void sortByName(List<LoadedEntity> entities) {
        if (entities == null || entities.size() <= 1) {
            return;
        }
        Collator collator = Collator.getInstance(Locale.CHINA);
        entities.sort((a, b) -> {
            int result = collator.compare(a.name(), b.name());
            return result != 0 ? result : a.id().compareToIgnoreCase(b.id());
        });
    }

    /**
     * 按自定义顺序排列实体
     * order 中出现的 id 按列表顺序排在前方，未出现在 order 中的实体保持原有顺序排在后面
     */
    public static List<LoadedEntity> orderBy(List<LoadedEntity> entities, List<String> order) {
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        Map<String, Integer> index = new HashMap<>();
        if (order != null) {
            for (int i = 0; i < order.size(); i++) {
                index.putIfAbsent(order.get(i), i);
            }
        }
        List<LoadedEntity> sorted = new ArrayList<>(entities);
        sorted.sort(Comparator.comparingInt(entity -> index.getOrDefault(entity.id(), Integer.MAX_VALUE)));
        return sorted;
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
     * 导入实体 jar
     * 不做类型限制，等价于 importJar(source, null)
     */
    public LoadedEntity importJar(Path source) throws IOException {
        return importJar(source, null);
    }

    /**
     * 导入实体 jar
     * 校验并复制外部 jar 到实体目录，返回加载好的实体。复制前先完整加载一次，避免坏 jar 落盘；
     * 指定类型时只有同类型实体才允许导入，与内置 id 冲突或同名文件已存在时拒绝导入，
     * 复制后加载失败会删除副本。
     */
    public LoadedEntity importJar(Path source, EntityKind expectedKind) throws IOException {
        Path file = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            throw new IOException("请选择一个实体 jar 文件");
        }
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("实体必须是 .jar 文件");
        }

        // 先完整加载校验，避免把损坏的 jar 复制进目录
        LoadedEntity validated;
        try {
            validated = loader.load(file);
        } catch (EntityLoadException e) {
            throw new IOException(e.getMessage(), e);
        }
        try {
            if (expectedKind == EntityKind.ITEM && !validated.isItem()) {
                throw new IOException("这不是物品 jar：需要 item.properties 或 type=item");
            }
            if (expectedKind == EntityKind.PET && !validated.isPet()) {
                throw new IOException("这不是宠物 jar：需要 pet.properties 或 type=pet");
            }
            if (BuiltinEntities.isBuiltinId(validated.id())) {
                throw new IOException("该实体与内置实体 id 重复：" + validated.id());
            }
        } finally {
            validated.close();
        }
        Path target = directory.resolve(file.getFileName().toString());
        if (target.equals(file)) {
            throw new IOException("这个 jar 已经在实体目录中了");
        }
        if (Files.exists(target)) {
            throw new IOException("已存在同名实体 jar：" + target.getFileName());
        }
        try {
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IOException("复制实体 jar 失败：" + e.getMessage(), e);
        }
        try {
            return loader.load(target);
        } catch (EntityLoadException e) {
            Files.deleteIfExists(target);
            throw new IOException(e.getMessage(), e);
        }
    }

    /**
     * 删除实体
     * 删除实体 jar，仅允许删除目录内的非内置实体
     */
    public void delete(LoadedEntity entity) throws IOException {
        if (entity.isBuiltin()) {
            throw new IOException("内置实体不能删除");
        }
        Path jar = entity.jar();
        if (jar == null) {
            throw new IOException("实体没有对应的 jar 文件");
        }
        Path normalized = jar.toAbsolutePath().normalize();
        if (!normalized.startsWith(directory)) {
            throw new IOException("只能删除 entities 目录中的实体");
        }
        entity.close();
        Files.deleteIfExists(normalized);
    }
}
