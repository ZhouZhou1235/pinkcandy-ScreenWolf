package com.pinkcandy.screenwolf;

import javafx.scene.image.Image;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * 宠物目录
 */
final class PetRepository {
    private final Path petsDirectory;

    PetRepository(Path petsDirectory) throws IOException {
        this.petsDirectory = petsDirectory;
        Files.createDirectories(petsDirectory);
    }

    Path petsDirectory() {
        return petsDirectory;
    }

    List<PetDefinition> loadAll() {
        try (Stream<Path> stream = Files.list(petsDirectory)) {
            return stream
                .filter(Files::isDirectory)
                .sorted()
                .map(this::load)
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(PetDefinition::name))
                .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private PetDefinition load(Path directory) {
        Path propertiesFile = directory.resolve("pet.properties");
        if (!Files.isRegularFile(propertiesFile)) {
            return null;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(propertiesFile, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException e) {
            return null;
        }

        String id = directory.getFileName().toString();
        String name = properties.getProperty("name", id);
        int fps = parseInt(properties.getProperty("fps"), 8);
        String framesDirectoryName = properties.getProperty("frames", "frames");
        Path framesDirectory = directory.resolve(framesDirectoryName);
        if (!Files.isDirectory(framesDirectory)) {
            return null;
        }

        List<Path> files;
        try (Stream<Path> stream = Files.list(framesDirectory)) {
            files = stream
                .filter(Files::isRegularFile)
                .filter(PetRepository::isImage)
                .sorted((left, right) -> naturalCompare(
                    left.getFileName().toString(),
                    right.getFileName().toString()
                ))
                .toList();
        } catch (IOException e) {
            return null;
        }

        List<Image> frames = new ArrayList<>();
        for (Path file : files) {
            Image image = new Image(file.toUri().toString());
            if (!image.isError() && image.getWidth() > 1) {
                frames.add(image);
            }
        }
        if (frames.isEmpty()) {
            return null;
        }
        double width = frames.get(0).getWidth();
        double height = frames.get(0).getHeight();
        frames.removeIf(image -> image.getWidth() != width || image.getHeight() != height);
        if (frames.isEmpty()) {
            return null;
        }
        Image icon = loadIcon(directory);
        return new PetDefinition(
            directory,
            id,
            name,
            Math.max(1, Math.min(60, fps)),
            frames,
            icon
        );
    }

    private static Image loadIcon(Path directory) {
        for (String name : new String[]{"icon.png", "icon.jpg", "icon.jpeg", "icon.gif"}) {
            Path file = directory.resolve(name);
            if (!Files.isRegularFile(file)) {
                continue;
            }
            Image image = new Image(file.toUri().toString());
            if (!image.isError() && image.getWidth() > 1) {
                return image;
            }
        }
        return null;
    }

    void add(Path sourceDirectory) throws IOException {
        if (!Files.isDirectory(sourceDirectory)) {
            throw new IOException("请选择一个宠物文件夹");
        }
        Path normalizedSource = sourceDirectory.toAbsolutePath().normalize();
        if (normalizedSource.startsWith(petsDirectory.toAbsolutePath().normalize())) {
            throw new IOException("不能添加宠物目录内部的文件夹");
        }
        PetDefinition definition = load(sourceDirectory);
        if (definition == null) {
            throw new IOException("文件夹缺少 pet.properties，或 frames 中没有可用的图片");
        }
        Path target = petsDirectory.resolve(sourceDirectory.getFileName().toString());
        if (Files.exists(target)) {
            throw new IOException("已存在同名宠物：" + target.getFileName());
        }
        try {
            copyTree(sourceDirectory, target);
        } catch (IOException e) {
            deleteTree(target);
            throw e;
        }
    }

    void delete(PetDefinition definition) throws IOException {
        Path directory = definition.directory().toAbsolutePath().normalize();
        Path root = petsDirectory.toAbsolutePath().normalize();
        if (!directory.startsWith(root) || directory.equals(root)) {
            throw new IOException("非法宠物目录");
        }
        deleteTree(directory);
    }

    private static void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
                Files.createDirectories(target.resolve(source.relativize(directory)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.copy(
                    file,
                    target.resolve(source.relativize(file)),
                    StandardCopyOption.REPLACE_EXISTING
                );
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path path : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static boolean isImage(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".gif");
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 让 frame_2 排在 frame_10 前面。 */
    private static int naturalCompare(String left, String right) {
        int i = 0;
        int j = 0;
        while (i < left.length() && j < right.length()) {
            char a = left.charAt(i);
            char b = right.charAt(j);
            if (Character.isDigit(a) && Character.isDigit(b)) {
                int startA = i;
                int startB = j;
                while (i < left.length() && Character.isDigit(left.charAt(i))) {
                    i++;
                }
                while (j < right.length() && Character.isDigit(right.charAt(j))) {
                    j++;
                }
                String numberA = stripLeadingZeros(left.substring(startA, i));
                String numberB = stripLeadingZeros(right.substring(startB, j));
                int lengthCompare = Integer.compare(numberA.length(), numberB.length());
                if (lengthCompare != 0) {
                    return lengthCompare;
                }
                int digitCompare = numberA.compareTo(numberB);
                if (digitCompare != 0) {
                    return digitCompare;
                }
            } else {
                if (a != b) {
                    return Character.compare(a, b);
                }
                i++;
                j++;
            }
        }
        return Integer.compare(left.length(), right.length());
    }

    private static String stripLeadingZeros(String number) {
        int index = 0;
        while (index < number.length() - 1 && number.charAt(index) == '0') {
            index++;
        }
        return number.substring(index);
    }
}
