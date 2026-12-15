package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.entity.EntityDescriptor;
import com.pinkcandy.screenwolf.api.entity.EntityKind;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 宠物描述
 *
 * <p>pet.properties 解析得到的宠物元数据。</p>
 */
public record PetDescriptor(
    String id,
    String name,
    String version,
    String author,
    String description,
    String mainClass,
    int defaultScale,
    double defaultSpeed,
    boolean defaultEnabled,
    String defaultAnimation,
    Map<String, AnimationClip> animations,
    Path source
) implements EntityDescriptor {
    // 宠物 id 的合法字符模板，只允许字母、数字、下划线、点和横线
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");

    /**
     * 校验并补全
     * 紧凑构造方法，检查必填字段与 id 格式，把动画表复制为只读映射并为缺省字段补上默认值
     */
    public PetDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("宠物 id 只能包含字母、数字、下划线、点和横线: " + id);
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
        defaultSpeed = defaultSpeed <= 0 ? 1.0 : defaultSpeed;
    }

    /**
     * 获取实体类型
     * 宠物固定返回 PET
     */
    @Override
    public EntityKind kind() {
        return EntityKind.PET;
    }

    /**
     * 获取动画
     * 指定名称的动画，不存在时返回 null
     */
    @Override
    public AnimationClip animation(String name) {
        return animations.get(name);
    }

    /**
     * 判断动画是否存在
     * name 为 null 时返回 false
     */
    @Override
    public boolean hasAnimation(String name) {
        return name != null && animations.containsKey(name);
    }

    /**
     * 获取动画数量
     * 已声明的动画数量
     */
    @Override
    public int animationCount() {
        return animations.size();
    }
}
