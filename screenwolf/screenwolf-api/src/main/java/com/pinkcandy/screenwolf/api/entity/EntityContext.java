package com.pinkcandy.screenwolf.api.entity;

import com.pinkcandy.screenwolf.api.config.PetConfig;
import com.pinkcandy.screenwolf.api.input.InputSnapshot;
import com.pinkcandy.screenwolf.api.signal.SignalBus;
import com.pinkcandy.screenwolf.api.storage.PetStorage;
import com.pinkcandy.screenwolf.api.view.EntityView;

/**
 * 实体运行上下文
 *
 * 汇总视图、输入、存档、配置、日志、气泡与信号总线等公共能力，
 * 宠物上下文与物品上下文都继承本接口并收窄描述符与视图类型。
 */
public interface EntityContext {

    /**
     * 获取实体标识
     * 当前实体的唯一标识
     */
    String id();

    /**
     * 获取实体描述
     * 当前实体的描述信息，包含动画表与来源路径
     */
    EntityDescriptor descriptor();

    /**
     * 获取视图
     * 实体窗口视图，用于控制动画与窗口外观
     */
    EntityView view();

    /**
     * 获取输入快照
     * 最新的全局输入快照
     */
    InputSnapshot input();

    /**
     * 获取存档
     * 该实体的存档读写接口
     */
    PetStorage storage();

    /**
     * 获取配置
     * 该实体的只读配置
     */
    PetConfig config();

    /**
     * 输出日志
     * 宿主会在日志前加上实体标识
     */
    void log(String message);

    /**
     * 显示气泡
     * 在实体窗口上方显示文字，millis 为显示时长（毫秒）
     */
    void showBubble(String text, long millis);

    /**
     * 获取信号总线
     * 用来与其他宠物、物品交换信号；来源 id 由宿主自动填写
     */
    SignalBus signals();
}
