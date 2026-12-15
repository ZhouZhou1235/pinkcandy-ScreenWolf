package com.pinkcandy.screenwolf;

import javafx.application.Application;

import javax.imageio.ImageIO;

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
        ImageIO.setUseCache(false);
        Application.launch(ScreenWolfApp.class, args);
    }
}
