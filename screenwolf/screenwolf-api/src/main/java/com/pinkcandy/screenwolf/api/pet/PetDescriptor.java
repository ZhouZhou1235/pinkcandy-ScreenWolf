package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.animation.AnimationClip;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 一只宠物的元数据，由宠物 jar 内的 {@code pet.properties} 与
 * {@code assets/animations/} 目录共同描述。
 *
 * @param apiVersion      宠物要求的 API 版本（对应 {@code schema}）
 * @param id              稳定标识，只允许字母、数字、下划线、点和横线
 * @param name            显示名
 * @param version         宠物版本
 * @param author          作者
 * @param description     简介
 * @param mainClass       入口类；为空时使用内置 {@code BasicPet}
 * @param defaultScale    建议的初始像素缩放倍数
 * @param defaultAnimation 默认/待机动画名
 * @param animations      动画表，按声明顺序
 * @param source          宠物 jar 路径；内置宠物为 {@code null}
 */
public record PetDescriptor(
    int apiVersion,
    String id,
    String name,
    String version,
    String author,
    String description,
    String mainClass,
    int defaultScale,
    String defaultAnimation,
    Map<String, AnimationClip> animations,
    Path source
) {
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");

    public PetDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("宠物 id 只能包含字母、数字、下划线、点和横线: " + id);
        }
        if (apiVersion <= 0) {
            throw new IllegalArgumentException("宠物 API 版本必须大于 0: " + id);
        }
        Map<String, AnimationClip> copy = new LinkedHashMap<>(animations == null ? Map.of() : animations);
        animations = Collections.unmodifiableMap(copy);
        if (defaultAnimation == null || defaultAnimation.isBlank()) {
            defaultAnimation = copy.keySet().stream().findFirst().orElse("default");
        }
        version = version == null || version.isBlank() ? "0.0.0" : version;
        author = author == null ? "" : author;
        description = description == null ? "" : description;
        defaultScale = defaultScale <= 0 ? 1 : defaultScale;
    }

    /** 动画名 -> 片段；不存在返回 {@code null}。 */
    public AnimationClip animation(String name) {
        return animations.get(name);
    }

    public boolean hasAnimation(String name) {
        return name != null && animations.containsKey(name);
    }

    /** 动画数量，供宠物列表展示。 */
    public int animationCount() {
        return animations.size();
    }
}
