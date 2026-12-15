package com.pinkcandy.screenwolf.api.view;

import java.util.List;

/**
 * 气泡设置
 *
 * <p>气泡文字设置窗口保存后的结果，供宠物基类更新气泡内容与触发概率。</p>
 *
 * @param lines 过滤后的气泡文字，每行一条，不能为 null
 * @param probabilityPercent 触发概率百分比，0 到 100，100 表示一定触发
 */
public record BubbleSettings(List<String> lines, int probabilityPercent) {

    /**
     * 校验并补齐
     * 复制文字列表并把概率限制在 0 到 100 之间
     */
    public BubbleSettings {
        lines = lines == null ? List.of() : List.copyOf(lines);
        probabilityPercent = Math.max(0, Math.min(100, probabilityPercent));
    }
}
