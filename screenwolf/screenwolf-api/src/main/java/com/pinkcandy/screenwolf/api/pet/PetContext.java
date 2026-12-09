package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.PetView;

/**
 * 宠物可访问的运行时上下文：视图、输入、存储、配置和日志。
 */
public interface PetContext {
    /** 宠物 id（来自 {@code pet.properties}）。 */
    String id();

    /** 宠物元数据。 */
    PetDescriptor descriptor();

    /** 精灵与窗口控制。 */
    PetView view();

    /** 全局输入快照。 */
    InputSnapshot input();

    /** 每只宠物独立的持久化存储。 */
    PetStorage storage();

    /** 宠物 jar 内 {@code pet.properties} 的只读视图。 */
    PetConfig config();

    /** 写一条日志（主程序会加上宠物 id 前缀）。 */
    void log(String message);

    /**
     * 在宠物头顶显示消息气泡。
     *
     * @param text      文本
     * @param millis    显示时长（毫秒）
     */
    void showBubble(String text, long millis);
}
