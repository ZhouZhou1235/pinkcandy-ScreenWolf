package com.pinkcandy.screenwolf.loader;

import com.pinkcandy.screenwolf.api.pet.Pet;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 独立宠物 jar 的资源来源。
 */
final class JarPetSource implements PetSource {
    private final Path jarFile;
    private final String fileName;
    private final JarFile jar;
    private final URL jarUrl;

    JarPetSource(Path path) throws IOException {
        this.jarFile = path.toAbsolutePath().normalize();
        this.fileName = jarFile.getFileName().toString();
        this.jar = new JarFile(jarFile.toFile(), false);
        this.jarUrl = jarFile.toUri().toURL();
    }

    @Override
    public String name() {
        return fileName;
    }

    @Override
    public String defaultId() {
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 ? fileName : fileName.substring(0, dot);
    }

    @Override
    public Properties properties() throws IOException {
        byte[] data = read("pet.properties");
        if (data == null) {
            return null;
        }
        Properties properties = new Properties();
        try (InputStreamReader reader = new InputStreamReader(
            new ByteArrayInputStream(data),
            StandardCharsets.UTF_8
        )) {
            properties.load(reader);
        }
        return properties;
    }

    @Override
    public Map<String, List<String>> animationEntries(String root) {
        Map<String, List<String>> result = new TreeMap<>(NaturalOrder.INSTANCE);
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (entry.isDirectory()) {
                continue;
            }
            String name = entry.getName();
            if (!name.startsWith(root)) {
                continue;
            }
            String rest = name.substring(root.length());
            if (rest.isBlank() || !isImage(name)) {
                continue;
            }
            int slash = rest.indexOf('/');
            String animation = slash < 0 ? stripExtension(rest) : rest.substring(0, slash);
            if (animation.isBlank() || animation.startsWith(".")) {
                continue;
            }
            result.computeIfAbsent(animation, key -> new ArrayList<>()).add(name);
        }
        return result;
    }

    @Override
    public byte[] read(String entry) throws IOException {
        JarEntry jarEntry = jar.getJarEntry(entry);
        if (jarEntry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(jarEntry)) {
            return in.readAllBytes();
        }
    }

    @Override
    public PetClassLoader newClassLoader() {
        return new PetClassLoader(new URL[]{jarUrl}, Pet.class.getClassLoader());
    }

    @Override
    public Path path() {
        return jarFile;
    }

    @Override
    public boolean builtin() {
        return false;
    }

    @Override
    public void close() throws IOException {
        jar.close();
    }

    static boolean isImage(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png")
            || lower.endsWith(".jpg")
            || lower.endsWith(".jpeg")
            || lower.endsWith(".gif");
    }

    static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }
}
