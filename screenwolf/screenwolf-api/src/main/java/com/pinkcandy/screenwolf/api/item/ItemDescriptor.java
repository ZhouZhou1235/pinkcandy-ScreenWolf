package com.pinkcandy.screenwolf.api.item;

import com.pinkcandy.screenwolf.api.animation.AnimationClip;
import com.pinkcandy.screenwolf.api.entity.EntityDescriptor;
import com.pinkcandy.screenwolf.api.entity.EntityKind;
import com.pinkcandy.screenwolf.api.entity.EntityLayer;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 物品描述
 *
 * <p>item.properties 解析得到的物品元数据，包含层级与交互开关。</p>
 */
public record ItemDescriptor(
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
    Path source,
    EntityLayer layer,
    boolean interactive
) implements EntityDescriptor {

    // 实体 id 的合法字符模板，只允许字母、数字、下划线、点和横线
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");

    /**
     * 校验并补全
     * 检查必填字段、id 格式与层级，把动画表复制为只读映射并为缺省字段补上默认值
     */
    public ItemDescriptor {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("实体 id 只能包含字母、数字、下划线、点和横线: " + id);
        }
        if (layer == null || layer == EntityLayer.PET) {
            throw new IllegalArgumentException("物品层级只能是 BACKGROUND 或 OVERLAY: " + id);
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
     * 物品固定返回 ITEM
     */
    @Override
    public EntityKind kind() {
        return EntityKind.ITEM;
    }
}
