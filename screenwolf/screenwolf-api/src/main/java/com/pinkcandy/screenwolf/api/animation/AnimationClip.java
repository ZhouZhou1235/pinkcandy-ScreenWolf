package com.pinkcandy.screenwolf.api.animation;

/**
 * 一个动画片段（序列帧目录）的元数据。
 *
 * <p>帧图片本身由运行时从宠物 jar 中读取，这里只描述播放规则。
 * {@code path} 是 jar 内的资源目录或精灵表路径，例如
 * {@code assets/animations/default} 或 {@code assets/animations/default.png}。</p>
 *
 * @param name 动画名，例如 {@code default}、{@code focus}、{@code drag}
 * @param path jar 内的帧目录或精灵表路径
 * @param fps  播放帧率
 * @param loop 是否循环播放；一次性动画由 {@code playOnce} 控制，不依赖此字段
 */
public record AnimationClip(String name, String path, int fps, boolean loop) {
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
