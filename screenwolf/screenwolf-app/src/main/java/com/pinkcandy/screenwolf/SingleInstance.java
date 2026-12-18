package com.pinkcandy.screenwolf;

import javafx.application.Platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * 单实例控制
 *
 * <p>通过数据目录下的文件锁保证只有一个主程序实例，后续启动的进程通过本地回环端口通知已运行的实例
 * 显示管理窗口（带 --autostart 时同时开始游戏）。在系统托盘不可用（例如没有安装 AppIndicator 扩展的 GNOME）
 * 时，用户重新启动程序即可重新唤出隐藏的管理窗口。</p>
 */
final class SingleInstance {
    // 当前进程持有的实例，未取得锁时为 null
    private static volatile SingleInstance instance;

    // 文件锁所在的通道
    private final FileChannel channel;
    // 文件锁
    private final FileLock lock;
    // 接收后续启动请求的本地服务
    private final ServerSocket server;
    // 记录监听端口的文件
    private final Path portFile;
    // 激活回调，显示管理窗口
    private volatile Runnable showHandler;
    // 激活回调，显示管理窗口并开始游戏
    private volatile Runnable autostartHandler;
    // 回调尚未设置时暂存的请求
    private boolean pendingShow;
    private boolean pendingAutostart;

    private SingleInstance(FileChannel channel, FileLock lock, ServerSocket server, Path portFile) {
        this.channel = channel;
        this.lock = lock;
        this.server = server;
        this.portFile = portFile;
    }

    /**
     * 获取单实例锁
     * 取得成功时启动本地监听并返回 true；已有实例运行时通知它并返回 false；
     * 数据目录不可用时放弃单实例控制并返回 true，保证程序仍能正常启动
     */
    static boolean acquire(Path dataDirectory, List<String> args) {
        try {
            Files.createDirectories(dataDirectory);
            Path lockFile = dataDirectory.resolve("screenwolf.lock");
            FileChannel channel = FileChannel.open(
                lockFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            );
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException error) {
                lock = null;
            }
            if (lock == null) {
                channel.close();
                notifyExisting(dataDirectory, args);
                return false;
            }
            ServerSocket server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            Path portFile = dataDirectory.resolve("screenwolf.port");
            Files.writeString(
                portFile,
                Integer.toString(server.getLocalPort()),
                StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING
            );
            SingleInstance control = new SingleInstance(channel, lock, server, portFile);
            instance = control;
            control.startListening();
            return true;
        } catch (IOException | RuntimeException error) {
            System.err.println("[screenwolf] 单实例控制不可用：" + error);
            return true;
        }
    }

    /**
     * 通知已运行的实例
     * 读取端口文件并发送显示窗口或开始游戏请求，短暂重试以覆盖启动过程中的竞态
     */
    private static void notifyExisting(Path dataDirectory, List<String> args) {
        boolean autostart = args != null && args.contains("--autostart");
        String message = autostart ? "AUTOSTART\n" : "SHOW\n";
        Path portFile = dataDirectory.resolve("screenwolf.port");
        for (int attempt = 0; attempt < 20; attempt++) {
            try {
                if (Files.exists(portFile)) {
                    String text = Files.readString(portFile, StandardCharsets.UTF_8).trim();
                    int port = Integer.parseInt(text);
                    try (Socket socket = new Socket()) {
                        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 500);
                        socket.setSoTimeout(500);
                        Writer writer = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
                        writer.write(message);
                        writer.flush();
                        return;
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // 已运行实例可能还没写完端口文件，稍后重试
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * 设置界面回调
     * 由主程序在管理窗口就绪后调用；若启动请求已提前到达则立即执行
     */
    static void setHandlers(Runnable show, Runnable autostart) {
        SingleInstance control = instance;
        if (control == null) {
            return;
        }
        boolean runShow;
        boolean runAutostart;
        synchronized (control) {
            control.showHandler = show;
            control.autostartHandler = autostart;
            runShow = control.pendingShow;
            runAutostart = control.pendingAutostart;
            control.pendingShow = false;
            control.pendingAutostart = false;
        }
        if (runAutostart) {
            Platform.runLater(autostart);
        } else if (runShow) {
            Platform.runLater(show);
        }
    }

    /**
     * 释放单实例锁
     * 关闭监听端口、删除端口文件并释放文件锁
     */
    static void release() {
        SingleInstance control = instance;
        instance = null;
        if (control == null) {
            return;
        }
        try {
            control.server.close();
        } catch (IOException ignored) {
            // 关闭失败不影响退出
        }
        try {
            Files.deleteIfExists(control.portFile);
        } catch (IOException ignored) {
            // 端口文件残留不影响下次启动
        }
        try {
            control.lock.release();
        } catch (IOException ignored) {
            // 锁释放失败时由进程退出自动释放
        }
        try {
            control.channel.close();
        } catch (IOException ignored) {
            // 关闭失败不影响退出
        }
    }

    /**
     * 启动监听线程
     * 接收后续实例发来的文本请求，并切换到界面线程执行回调
     */
    private void startListening() {
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
                    );
                    String line = reader.readLine();
                    if (line != null) {
                        dispatch(line.trim());
                    }
                } catch (IOException error) {
                    if (server.isClosed()) {
                        break;
                    }
                }
            }
        }, "screenwolf-instance-listener");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 分发启动请求
     */
    private void dispatch(String message) {
        boolean autostart = "AUTOSTART".equalsIgnoreCase(message);
        Runnable show;
        Runnable start;
        synchronized (this) {
            show = showHandler;
            start = autostartHandler;
            if (show == null) {
                if (autostart) {
                    pendingAutostart = true;
                } else {
                    pendingShow = true;
                }
                return;
            }
        }
        if (autostart) {
            if (start != null) {
                Platform.runLater(start);
            } else {
                Platform.runLater(show);
            }
        } else {
            Platform.runLater(show);
        }
    }
}
