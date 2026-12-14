package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.item.ItemContext;
import com.pinkcandy.screenwolf.api.item.ItemDescriptor;
import com.pinkcandy.screenwolf.api.view.ItemView;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * 物品会话
 *
 * 物品实体的运行时会话，在通用实体会话基础上把上下文收窄为 ItemContext，
 * 描述符与视图分别返回 ItemDescriptor 与 ItemView
 */
public final class ItemSession extends EntitySession implements ItemContext {

    /**
     * 创建物品会话
     * 参数与实体会话一致，实体实例由加载器反射创建
     */
    ItemSession(
        LoadedEntity loaded,
        EntityWindow window,
        GlobalInput globalInput,
        Path saveDirectory,
        Consumer<String> logger,
        SignalRouter router
    ) throws ReflectiveOperationException {
        super(loaded, window, globalInput, saveDirectory, logger, router);
    }

    /**
     * 取物品描述
     * 物品描述，来自加载时读取的 item.properties
     */
    @Override
    public ItemDescriptor descriptor() {
        return loaded.itemDescriptor();
    }

    /**
     * 取物品视图
     * 把实体窗口作为物品视图暴露给物品
     */
    @Override
    public ItemView view() {
        return window;
    }
}
