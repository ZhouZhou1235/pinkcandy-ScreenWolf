package com.pinkcandy.screenwolf;

import com.pinkcandy.screenwolf.data.DataDirectory;

import javafx.application.Application;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.util.List;

/**
 * 程序入口
 *
 * 负责把启动参数转交给主类 ScreenWolfApp，并在启动前做单实例检查：
 * 已有实例运行时只通知它显示管理窗口，然后当前进程退出。
 */
public final class Launcher {
    /**
     * 启动应用
     * 把命令行参数原样传给 JavaFX 应用
     */
    public static void main(String[] args) {
        ImageIO.setUseCache(false);
        try {
            Path dataDirectory = DataDirectory.resolve(List.of(args));
            if (dataDirectory != null && !SingleInstance.acquire(dataDirectory, List.of(args))) {
                return;
            }
        } catch (RuntimeException error) {
            System.err.println("[screenwolf] 单实例检查失败，继续正常启动：" + error);
        }
        Application.launch(ScreenWolfApp.class, args);
    }
}
