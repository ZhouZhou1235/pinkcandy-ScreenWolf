package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.pet.Pet;
import com.pinkcandy.screenwolf.api.pet.PetContext;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.loader.LoadedPet;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * 一只宠物的运行时：把 API 上下文、精灵窗口、存档和事件派发粘合在一起。
 */
public final class PetSession implements PetContext, AutoCloseable {
    private final LoadedPet loaded;
    private final Pet pet;
    private final PetWindow window;
    private final PropertiesPetConfig config;
    private final PropertiesPetStorage storage;
    private final InputSnapshot input;
    private final PetBubble bubble;
    private final Consumer<String> logger;
    private boolean closed;
    private long lastFlushNanos;

    PetSession(
        LoadedPet loaded,
        PetWindow window,
        GlobalInput globalInput,
        Path saveDirectory,
        Consumer<String> logger
    ) throws ReflectiveOperationException {
        this.loaded = loaded;
        this.window = window;
        this.config = new PropertiesPetConfig(loaded.properties());
        this.storage = new PropertiesPetStorage(saveDirectory, loaded.id());
        this.input = globalInput.snapshot(window::isPointerInside);
        this.bubble = new PetBubble(window.window());
        this.logger = logger;

        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loaded.classLoader());
        try {
            this.pet = loaded.newInstance();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    /** 调用宠物 onLoad；失败时抛出，由运行时清理。 */
    void load() {
        withContext(() -> pet.onLoad(this));
    }

    /** 每帧推进。 */
    void tick(long deltaNanos, double speed) {
        if (closed) {
            return;
        }
        withContext(() -> pet.onTick(deltaNanos));
        window.advance(deltaNanos, speed);
        long now = System.nanoTime();
        if (now - lastFlushNanos > 5_000_000_000L) {
            lastFlushNanos = now;
            storage.flush();
        }
    }

    /** 把窗口事件转给宠物。宠物抛出的异常不应影响主程序。 */
    void dispatch(PetEvent event) {
        if (closed) {
            return;
        }
        try {
            withContext(() -> pet.onEvent(event));
        } catch (Throwable t) {
            logError("事件处理失败 " + event.getClass().getSimpleName(), t);
        }
    }

    PetWindow window() {
        return window;
    }

    @Override
    public String id() {
        return loaded.id();
    }

    @Override
    public PetDescriptor descriptor() {
        return loaded.descriptor();
    }

    @Override
    public PetView view() {
        return window;
    }

    @Override
    public InputSnapshot input() {
        return input;
    }

    @Override
    public PetStorage storage() {
        return storage;
    }

    @Override
    public PetConfig config() {
        return config;
    }

    @Override
    public void log(String message) {
        if (logger != null) {
            logger.accept("[" + id() + "] " + message);
        }
    }

    @Override
    public void showBubble(String text, long millis) {
        bubble.show(text, window.x(), window.y(), window.width(), millis);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            withContext(pet::onUnload);
        } catch (Throwable t) {
            logError("卸载失败", t);
        }
        storage.flush();
        bubble.close();
        window.close();
        loaded.close();
    }

    private void withContext(Runnable action) {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(loaded.classLoader());
        try {
            action.run();
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private void logError(String message, Throwable error) {
        String text = "[" + id() + "] " + message + "：" + error;
        if (logger != null) {
            logger.accept(text);
        }
        error.printStackTrace(System.err);
    }
}
