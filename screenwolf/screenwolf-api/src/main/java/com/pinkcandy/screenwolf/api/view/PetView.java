package com.pinkcandy.screenwolf.api.view;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.storage.PetStorage;

import java.util.List;
import java.util.function.Consumer;

/**
 * 宠物视图
 *
 * 与通用实体视图能力相同，并增加宠物专属的右键菜单、气泡设置与信息窗口能力
 */
public interface PetView extends EntityView {

    /**
     * 显示宠物右键菜单
     * 由宿主按当前系统语言渲染“跟随我”“气泡文字”“信息”三项菜单并显示在宠物四周，
     * 默认空实现，不支持菜单的视图直接忽略
     */
    default void showPetMenu(PetMenuActions actions) {
    }

    /**
     * 打开气泡文字设置窗口
     * 由宿主弹出设置窗口，保存后通过 onSave 回调把结果交回宠物基类
     */
    default void openBubbleSettings(List<String> lines, int probabilityPercent, Consumer<BubbleSettings> onSave) {
    }

    /**
     * 打开宠物信息窗口
     * 由宿主弹出显示配置文件与存档信息的窗口
     */
    default void showPetInfo(PetDescriptor descriptor, PetConfig config, PetStorage storage) {
    }
}
