package com.pinkcandy.screenwolf.api.pet;

import com.pinkcandy.screenwolf.api.event.PetEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * 宠物气泡组件
 *
 * <p>管理自定义气泡文字、触发概率与存档，并按交互事件弹出气泡。</p>
 */
public final class BubbleFeature implements PetFeature {
    // 气泡文字存档键
    private static final String STORAGE_BUBBLE_LINES = "pet.bubble.lines";
    // 气泡触发概率存档键
    private static final String STORAGE_BUBBLE_PROBABILITY = "pet.bubble.probability";
    // 气泡触发冷却键
    private static final String COOLDOWN_BUBBLE = "pet.bubble.cooldown";
    // 未自定义时使用的默认气泡文字
    private static final List<String> DEFAULT_BUBBLE_LINES = List.of("你好世界","Hello World");

    // 所属宠物
    private AbstractPet pet;
    // 当前气泡文字列表
    private final List<String> bubbleLines = new ArrayList<>();
    // 气泡触发概率百分比，0 到 100，100 表示一定触发
    private int bubbleProbabilityPercent = 100;
    // 气泡显示时长，单位纳秒
    private long bubbleDurationNanos;
    // 气泡触发冷却，单位毫秒
    private long bubbleCooldownMillis;
    // 本次按下点的屏幕横坐标
    private double dragPressX;
    // 本次按下点的屏幕纵坐标
    private double dragPressY;
    // 本次拖拽是否超过移动阈值
    private boolean dragMoved;

    @Override
    public void attach(AbstractPet pet) {
        this.pet = pet;
    }

    /**
     * 读取气泡参数与存档
     */
    @Override
    public void onConfigure() {
        this.bubbleDurationNanos = (long) (
            Math.max(0.5, pet.featureConfig().getDouble("behavior.bubbleSeconds", 3.0)) * 1_000_000_000L
        );
        this.bubbleCooldownMillis = Math.max(
            0L,
            (long) (pet.featureConfig().getDouble("behavior.bubbleCooldownSeconds", 0.6) * 1000L)
        );
        loadBubbleSettings();
    }

    /**
     * 主键按下时记录拖拽起点
     */
    @Override
    public void onPressed(PetEvent.Pressed event) {
        if (event.button() == PetEvent.Button.PRIMARY) {
            dragPressX = event.x();
            dragPressY = event.y();
            dragMoved = false;
        }
    }

    /**
     * 拖拽中判断是否超过移动阈值
     */
    @Override
    public void onDragged(PetEvent.Dragged event) {
        if (pet.isDragging() && !dragMoved
            && Math.hypot(event.x() - dragPressX, event.y() - dragPressY) > 5.0) {
            dragMoved = true;
        }
    }

    /**
     * 拖拽结束后再尝试弹出气泡
     */
    @Override
    public void onReleased(PetEvent.Released event) {
        if (event.button() == PetEvent.Button.PRIMARY && dragMoved) {
            maybeShowBubble();
        }
    }

    /**
     * 滚轮滚动尝试弹出气泡
     */
    @Override
    public void onWheel(PetEvent.Wheel event) {
        maybeShowBubble();
    }

    /**
     * 非右键点击尝试弹出气泡
     */
    @Override
    public void onClicked(PetEvent.Clicked event) {
        if (event.button() != PetEvent.Button.SECONDARY) {
            maybeShowBubble();
        }
    }

    /**
     * 长按尝试弹出气泡
     */
    @Override
    public void onLongPress(PetEvent.Released event, long heldMillis) {
        maybeShowBubble();
    }

    /**
     * 物品互动完成尝试弹出气泡
     */
    @Override
    public void onItemInteracted(String itemId) {
        maybeShowBubble();
    }

    /**
     * 打开气泡文字设置窗口
     */
    public void openSettings() {
        pet.view().openBubbleSettings(List.copyOf(bubbleLines), bubbleProbabilityPercent, result -> {
            bubbleLines.clear();
            bubbleLines.addAll(result.lines());
            bubbleProbabilityPercent = result.probabilityPercent();
            saveBubbleSettings();
            pet.featureLog("气泡设置已保存");
        });
    }

    /**
     * 按当前设置尝试弹出气泡
     */
    public void maybeShowBubble() {
        if (pet.isDragging() || bubbleLines.isEmpty()) {
            return;
        }
        if (!pet.featureChance(bubbleProbabilityPercent / 100.0)) {
            return;
        }
        if (pet.featureCooldown(COOLDOWN_BUBBLE, bubbleCooldownMillis)) {
            return;
        }
        String text = bubbleLines.get(pet.featureRandomInt(0, bubbleLines.size() - 1));
        if (text != null && !text.isBlank()) {
            pet.featureShowBubble(text, Math.max(1L, bubbleDurationNanos / 1_000_000L));
        }
    }

    /**
     * 判断是否正在显示拖拽气泡
     */
    public boolean isDragMoved() {
        return dragMoved;
    }

    /**
     * 读取气泡设置
     */
    private void loadBubbleSettings() {
        List<String> parsed = parseBubbleLines(pet.featureStorage().get(STORAGE_BUBBLE_LINES, ""));
        bubbleLines.clear();
        bubbleLines.addAll(parsed.isEmpty() ? DEFAULT_BUBBLE_LINES : parsed);
        bubbleProbabilityPercent = Math.max(
            0,
            Math.min(100, pet.featureStorage().getInt(STORAGE_BUBBLE_PROBABILITY, 100))
        );
    }

    /**
     * 保存气泡设置
     */
    private void saveBubbleSettings() {
        pet.featureStorage().put(STORAGE_BUBBLE_LINES, String.join("\n", bubbleLines));
        pet.featureStorage().putInt(STORAGE_BUBBLE_PROBABILITY, bubbleProbabilityPercent);
        pet.featureStorage().flush();
    }

    /**
     * 解析气泡文字
     */
    private static List<String> parseBubbleLines(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (!line.isEmpty()) {
                result.add(line);
            }
        }
        return result;
    }
}
