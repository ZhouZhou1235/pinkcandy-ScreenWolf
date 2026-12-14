package com.pinkcandy.screenwolf;

import javafx.application.Application;

/**
 * 程序入口
 *
 * 负责把启动参数转交给主类 ScreenWolfApp
 */
public final class Launcher {
    /**
     * 启动应用
     * 把命令行参数原样传给 JavaFX 应用
     */
    public static void main(String[] args) {
        Application.launch(ScreenWolfApp.class, args);
    }
}
