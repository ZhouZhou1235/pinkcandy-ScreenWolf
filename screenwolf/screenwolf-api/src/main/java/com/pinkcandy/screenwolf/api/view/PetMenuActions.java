package com.pinkcandy.screenwolf.api.view;

/**
 * 宠物右键菜单动作
 *
 * <p>宠物基类在右键点击时把本接口交给视图，由宿主按当前系统语言渲染菜单项，
 * 点击菜单项时再回调这里的动作。菜单固定包含“跟随我”“气泡文字”“信息”三项。</p>
 */
public interface PetMenuActions {

    /**
     * 切换跟随我
     * 开启或关闭宠物的跟随我状态
     */
    void toggleFollow();

    /**
     * 打开气泡文字设置
     * 由宿主弹出气泡文字与触发概率的设置窗口
     */
    void openBubbleSettings();

    /**
     * 打开宠物信息
     * 由宿主弹出显示配置文件与存档信息的窗口
     */
    void openInfo();
}
