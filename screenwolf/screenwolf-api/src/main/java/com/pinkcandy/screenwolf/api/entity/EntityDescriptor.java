package com.pinkcandy.screenwolf.api.entity;

import com.pinkcandy.screenwolf.api.animation.AnimationClip;

import java.nio.file.Path;
import java.util.Map;

/**
 * 桌面实体描述
 *
 * 宠物描述与物品描述的公共视图，包含插件身份、入口类与动画资源。
 * 宿主按 {link #kind()} 区分实体类型，再按具体类型使用 PetDescriptor 或 ItemDescriptor 的扩展信息。
 */
public interface EntityDescriptor {

    /**
     * 获取 API 版本
     * 插件声明兼容的 API 版本
     */
    int apiVersion();

    /**
     * 获取实体标识
     * 全部实体中唯一的 id
     */
    String id();

    /**
     * 获取显示名
     * 界面与日志中展示的名称
     */
    String name();

    /**
     * 获取插件版本号
     * 留空时由实现补为 0.0.0
     */
    String version();

    /**
     * 获取作者
     * 未声明时为空字符串
     */
    String author();

    /**
     * 获取简介
     * 未声明时为空字符串
     */
    String description();

    /**
     * 获取入口类名
     * 为空时由加载器按实体类型回退到默认实现
     */
    String mainClass();

    /**
     * 获取建议缩放
     * 小于等于 0 时按 1 处理
     */
    int defaultScale();

    /**
     * 获取默认播放速度
     * 实体配置的动画播放倍率，小于等于 0 时按 1 处理
     */
    double defaultSpeed();

    /**
     * 判断默认启用
     * 实体配置中声明的默认是否启用状态，玩家未手动切换时生效
     */
    boolean defaultEnabled();

    /**
     * 获取默认动画名
     * 待机时播放的动画
     */
    String defaultAnimation();

    /**
     * 获取动画表
     * 动画名到动画片段的只读映射，保持声明顺序
     */
    Map<String, AnimationClip> animations();

    /**
     * 获取来源路径
     * 实体 jar 的路径，内置实体为 null
     */
    Path source();

    /**
     * 获取实体类型
     * 宠物或物品
     */
    EntityKind kind();

    /**
     * 获取指定动画
     * 动画不存在时返回 null
     */
    default AnimationClip animation(String name) {
        return animations().get(name);
    }

    /**
     * 判断动画是否存在
     * name 为 null 时返回 false
     */
    default boolean hasAnimation(String name) {
        return name != null && animations().containsKey(name);
    }

    /**
     * 获取动画数量
     * 已声明的动画数量
     */
    default int animationCount() {
        return animations().size();
    }
}
