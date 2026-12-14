package com.pinkcandy.screenwolf.api.animation;

/**
 * 动画片段
 *
 * 描述一段动画的资源位置与播放参数
 * <ul>
 *   <li>name：动画名，用于播放时指定动画，不能为空白</li>
 *   <li>path：jar 内的帧目录或精灵表路径，不能为空白</li>
 *   <li>fps：播放帧率，必须大于 0</li>
 *   <li>loop：是否循环播放，一次性动画由播放接口控制而不依赖该字段</li>
 * </ul>
 */
public record AnimationClip(String name, String path, int fps, boolean loop) {
    /**
     * 校验动画参数
     * 紧凑构造方法，动画名、帧目录或帧率不合法时抛出 IllegalArgumentException
     */
    public AnimationClip {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("动画名不能为空");
        }
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("动画帧目录不能为空: " + name);
        }
        if (fps <= 0) {
            throw new IllegalArgumentException("动画帧率必须大于 0: " + name);
        }
    }
}
