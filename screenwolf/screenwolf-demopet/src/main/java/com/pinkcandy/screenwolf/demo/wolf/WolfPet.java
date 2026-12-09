package com.pinkcandy.screenwolf.demo.wolf;

import com.pinkcandy.screenwolf.api.event.PetEvent;
import com.pinkcandy.screenwolf.api.pet.AbstractPet;

/**
 * 示例宠物「小灰狼」。
 *
 * <p>它没有重写内置互动，而是演示两种扩展方式：</p>
 * <ul>
 *   <li>调用内置方法：{@code playOnce}、{@code showBubble}、{@code storage}；</li>
 *   <li>重写事件钩子：键盘计数、滚轮抚摸、摇晃眩晕、卸载保存。</li>
 * </ul>
 */
public final class WolfPet extends AbstractPet {
    private static final String KEY = "input.keys";
    private static final String CLICK = "input.clicks";

    @Override
    protected void onReady() {
        long keys = storage().getLong(KEY, 0);
        long clicks = storage().getLong(CLICK, 0);
        log("小灰狼已加载；历史键盘 " + keys + " 次、鼠标 " + clicks + " 次");
        // 开场做一个短促的 focus 表情，然后回到内置状态机。
        playOnce(animationFocus(), 900);
    }

    /**
     * 内置方法会轮询全局键盘计数并回调这里。
     * 每累计 100 次按键播放一次 special，并弹出气泡。
     */
    @Override
    protected void onKeyActivity(PetEvent.KeyActivity event) {
        storage().putLong(KEY, storage().getLong(KEY, 0) + event.delta());
        if (event.total() % 100 == 0) {
            playOnce("special", 1200);
            showBubble("已经敲了 " + event.total() + " 次键盘啦");
        }
    }

    @Override
    protected void onMouseActivity(PetEvent.MouseActivity event) {
        storage().putLong(CLICK, storage().getLong(CLICK, 0) + event.delta());
    }

    @Override
    protected void onWheel(PetEvent.Wheel event) {
        super.onWheel(event);
        if (!isDizzy()) {
            showBubble("被摸了一下～", 1500);
        }
    }

    @Override
    protected void onShaken(PetEvent.Shaken event) {
        super.onShaken(event);
        if (isDizzy()) {
            showBubble("别晃啦，晕了…", 1500);
        }
    }

    @Override
    protected void onDoubleClick(PetEvent.Clicked event) {
        showBubble("双击！");
    }

    @Override
    protected void onUnloadPet() {
        storage().flush();
        log("小灰狼的存档已保存");
    }
}
