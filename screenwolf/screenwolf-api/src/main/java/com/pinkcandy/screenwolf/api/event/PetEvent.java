package com.pinkcandy.screenwolf.api.event;

/**
 * 实体输入事件
 *
 * 宿主动发给桌面实体的封闭事件集合，宠物与物品共用同一套事件类型，覆盖指针、按键、滚轮、拖拽、
 * 摇晃与键鼠活动统计。
 * <p>
 * 事件中的坐标一律为屏幕坐标，与 JavaFX 的 getScreenX 一致，单位为逻辑像素。
 * sealed 与 permits 限定了全部可分发的事件类型，插件只能接收这些记录类事件，不能自行扩展新的事件类型。
 * 实体之间的业务消息请使用 {@code com.pinkcandy.screenwolf.api.signal.SignalBus}。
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

    /**
     * 鼠标按键类型
     *
     * 事件中使用的鼠标按键
     */
    enum Button {
        // 鼠标左键
        PRIMARY,
        // 鼠标右键
        SECONDARY,
        // 鼠标中键，即滚轮按键
        MIDDLE,
        // 未能归入以上三类的其他按键
        OTHER
    }

    /**
     * 指针进入事件
     *
     * 指针进入宠物窗口时产生，x、y 为进入点的屏幕坐标
     */
    record PointerEntered(double x, double y) implements PetEvent {
    }

    /**
     * 指针离开事件
     *
     * 指针离开宠物窗口时产生，不携带位置信息
     */
    record PointerExited() implements PetEvent {
    }

    /**
     * 指针移动事件
     *
     * 指针在宠物窗口内移动时产生，x、y 为当前指针的屏幕坐标
     */
    record PointerMoved(double x, double y) implements PetEvent {
    }

    /**
     * 按下事件
     *
     * 在宠物上按下鼠标按键时产生，携带按键、按下位置的屏幕坐标与连续点击次数
     */
    record Pressed(Button button, double x, double y, int clickCount) implements PetEvent {
    }

    /**
     * 松开事件
     *
     * 松开鼠标按键时产生，x、y 为松开位置的屏幕坐标
     */
    record Released(Button button, double x, double y) implements PetEvent {
    }

    /**
     * 拖拽事件
     *
     * 按住鼠标拖动宠物时产生，deltaX、deltaY 为相对上一次拖动位置的位移
     */
    record Dragged(double x, double y, double deltaX, double deltaY) implements PetEvent {
    }

    /**
     * 滚轮事件
     *
     * 在宠物上滚动滚轮时产生，delta 为滚轮的滚动量
     */
    record Wheel(double delta) implements PetEvent {
    }

    /**
     * 点击事件
     *
     * 完成一次点击时产生，x、y 为点击位置的屏幕坐标
     */
    record Clicked(Button button, int clickCount, double x, double y) implements PetEvent {
    }

    /**
     * 摇晃事件
     *
     * 检测到摇晃动作时产生，horizontal 表示摇晃是否为水平方向
     */
    record Shaken(boolean horizontal) implements PetEvent {
    }

    /**
     * 键盘活动事件
     *
     * 全局键盘按下次数发生变化时产生，total 为累计次数，delta 为本次增量
     */
    record KeyActivity(long total, long delta) implements PetEvent {
    }

    /**
     * 鼠标活动事件
     *
     * 全局鼠标按下次数发生变化时产生，total 为累计次数，delta 为本次增量
     */
    record MouseActivity(long total, long delta) implements PetEvent {
    }

    /**
     * 自定义事件
     *
     * 插件自定的通用事件，用 name 区分业务类型，payload 为附带的数据
     */
    record Custom(String name, Object payload) implements PetEvent {
    }
}
