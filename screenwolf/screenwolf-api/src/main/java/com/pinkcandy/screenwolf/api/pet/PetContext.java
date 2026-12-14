package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.PetView;

/**
 * 宠物运行上下文
 *
 * 汇总视图、输入、存档、配置、日志与气泡等能力
 */
public interface PetContext {

    /**
     * 获取宠物标识
     * 当前宠物的唯一标识
     */
    String id();

    /**
     * 获取宠物描述
     * 当前宠物的描述信息，包含动画表与来源路径
     */
    PetDescriptor descriptor();

    /**
     * 获取视图
     * 宠物窗口视图，用于控制动画与窗口外观
     */
    PetView view();

    /**
     * 获取输入快照
     * 最新的全局输入快照
     */
    InputSnapshot input();

    /**
     * 获取存档
     * 该宠物的存档读写接口
     */
    PetStorage storage();

    /**
     * 获取配置
     * 该宠物的只读配置
     */
    PetConfig config();

    /**
     * 输出日志
     * 宿主会在日志前加上宠物标识
     */
    void log(String message);

    /**
     * 显示气泡
     * 在宠物头顶显示文字，millis 为显示时长（毫秒）
     */
    void showBubble(String text, long millis);
}
