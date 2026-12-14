package com.pinkcandy.screenwolf.runtime;

import com.pinkcandy.screenwolf.api.pet.PetContext;
import com.pinkcandy.screenwolf.api.pet.PetDescriptor;
import com.pinkcandy.screenwolf.api.view.PetView;
import com.pinkcandy.screenwolf.loader.LoadedEntity;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * 宠物会话
 *
 * 宠物实体的运行时会话，在通用实体会话基础上把上下文收窄为 PetContext，
 * 描述符与视图分别返回 PetDescriptor 与 PetView
 */
public final class PetSession extends EntitySession implements PetContext {

    /**
     * 创建宠物会话
     * 参数与实体会话一致，实体实例由加载器反射创建
     */
    PetSession(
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
     * 取宠物描述
     * 宠物描述，来自加载时读取的 pet.properties
     */
    @Override
    public PetDescriptor descriptor() {
        return loaded.petDescriptor();
    }

    /**
     * 取宠物视图
     * 把实体窗口作为宠物视图暴露给宠物
     */
    @Override
    public PetView view() {
        return window;
    }
}
