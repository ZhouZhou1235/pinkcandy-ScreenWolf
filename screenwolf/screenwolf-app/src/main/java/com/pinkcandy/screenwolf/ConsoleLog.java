package com.pinkcandy.screenwolf;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * 控制台日志
 *
 * 把标准输出与标准错误同时转发到内存行列表，供调试窗口实时显示。
 * 列表超过上限时丢弃最早的行，界面线程未就绪时丢弃当次内容。
 */
final class ConsoleLog {
    // 内存中最多保留的日志行数
    private static final int MAX_LINES = 5000;
    // 单行在遇到换行符前允许缓存的最大字节数
    private static final int MAX_PENDING_BYTES = 64 * 1024;
    // 已收集的日志行，调试窗口直接将其作为列表数据源
    private static final ObservableList<String> LINES = FXCollections.observableArrayList();

    // 是否已经接管标准输出与标准错误
    private static boolean installed;

    /**
     * 创建实例
     * 私有构造方法，禁止实例化这个工具类
     */
    private ConsoleLog() {
    }

    /**
     * 安装输出捕获
     * 首次调用时用转发流替换 System.out 与 System.err，重复调用直接返回
     */
    static void install() {
        if (installed) {
            return;
        }
        installed = true;
        System.setOut(new PrintStream(new Tee(System.out), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new Tee(System.err), true, StandardCharsets.UTF_8));
    }

    /**
     * 获取日志行
     * 返回可观察列表，调试窗口把它绑定为列表数据源
     */
    static ObservableList<String> lines() {
        return LINES;
    }

    /**
     * 发布日志行
     * 把一行日志投递到界面线程追加，已在界面线程时立即执行
     */
    private static void publish(String line) {
        if (Platform.isFxApplicationThread()) {
            append(line);
            return;
        }
        try {
            Platform.runLater(() -> append(line));
        } catch (IllegalStateException ignored) {
            // 界面线程尚未就绪时无法投递，丢弃该行
        }
    }

    /**
     * 追加日志行
     * 写入内存列表，超过上限时移除最早的行
     */
    private static void append(String line) {
        LINES.add(line);
        while (LINES.size() > MAX_LINES) {
            LINES.remove(0);
        }
    }

    /**
     * 输出捕获流
     *
     * 把字节原样转发给原目标，同时按行解码为 UTF-8 字符串
     */
    private static final class Tee extends OutputStream {
        // 原始输出目标流，字节会原样转发给它
        private final PrintStream target;
        // 当前行尚未遇到换行符的字节缓冲
        private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

        /**
         * 创建实例
         * 记录需要同时写入的原始输出流
         */
        Tee(PrintStream target) {
            this.target = target;
        }

        /**
         * 写入单个字节
         * 覆盖父类方法，转发给原目标并按行收集
         */
        @Override
        public synchronized void write(int value) {
            target.write(value);
            accept(value);
        }

        /**
         * 写入字节数组
         * 覆盖父类方法，先转发整段字节，再逐字节按行收集
         */
        @Override
        public synchronized void write(byte[] bytes, int offset, int length) {
            target.write(bytes, offset, length);
            for (int i = 0; i < length; i++) {
                accept(bytes[offset + i] & 0xFF);
            }
        }

        /**
         * 接收字节
         * 累积行内字节，遇到换行符时发布整行，忽略回车符
         */
        private void accept(int value) {
            if (value == '\n') {
                String line = new String(pending.toByteArray(), StandardCharsets.UTF_8);
                pending.reset();
                publish(line);
            } else if (value != '\r' && pending.size() < MAX_PENDING_BYTES) {
                pending.write(value);
            }
        }

        /**
         * 刷新输出流
         * 覆盖父类方法，刷新原始目标流，尚未换行的残余内容不发布
         */
        @Override
        public void flush() {
            target.flush();
        }
    }
}
