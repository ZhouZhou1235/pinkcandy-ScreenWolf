package com.pinkcandy.screenwolf.api.event;

/**
 * 桌宠收到的事件。
 *
 * <p>坐标一律使用屏幕坐标（与 JavaFX {@code getScreenX()} 一致），单位是逻辑像素。
 * 宠物代码通常不需要处理坐标换算。</p>
 */
public sealed interface PetEvent
    permits PetEvent.PointerEntered,
            PetEvent.PointerExited,
            PetEvent.PointerMoved,
            PetEvent.Pressed,
            PetEvent.Released,
            PetEvent.Dragged,
            PetEvent.Wheel,
            PetEvent.Clicked,
            PetEvent.Shaken,
            PetEvent.KeyActivity,
            PetEvent.MouseActivity,
            PetEvent.Custom {

    /** 鼠标按键。 */
    enum Button {
        PRIMARY,
        SECONDARY,
        MIDDLE,
        OTHER
    }

    /** 鼠标进入宠物窗口。 */
    record PointerEntered(double x, double y) implements PetEvent {
    }

    /** 鼠标离开宠物窗口。 */
    record PointerExited() implements PetEvent {
    }

    /** 鼠标在宠物窗口内移动。 */
    record PointerMoved(double x, double y) implements PetEvent {
    }

    /** 鼠标（或触摸）按下。{@code clickCount} 在双击时为 2。 */
    record Pressed(Button button, double x, double y, int clickCount) implements PetEvent {
    }

    /** 鼠标松开。 */
    record Released(Button button, double x, double y) implements PetEvent {
    }

    /** 拖拽中；{@code deltaX/deltaY} 是相对上一次拖拽的屏幕位移。 */
    record Dragged(double x, double y, double deltaX, double deltaY) implements PetEvent {
    }

    /** 滚轮滚动；{@code delta} 为正表示向下。 */
    record Wheel(double delta) implements PetEvent {
    }

    /** 点击完成。 */
    record Clicked(Button button, int clickCount, double x, double y) implements PetEvent {
    }

    /**
     * 检测到快速摇晃（左右反复甩动）。
     *
     * @param horizontal 是否水平摇晃
     */
    record Shaken(boolean horizontal) implements PetEvent {
    }

    /** 全局键盘按下计数发生变化。 */
    record KeyActivity(long total, long delta) implements PetEvent {
    }

    /** 全局鼠标按下计数发生变化。 */
    record MouseActivity(long total, long delta) implements PetEvent {
    }

    /**
     * 自定义事件。宠物之间或主程序与宠物之间可以用它传递任意数据。
     *
     * @param name    事件名
     * @param payload 载荷，可为 {@code null}
     */
    record Custom(String name, Object payload) implements PetEvent {
    }
}
