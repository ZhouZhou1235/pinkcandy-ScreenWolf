package com.pinkcandy.screenwolf.api.item;

/**
 * 纯数据物品
 *
 * 只依赖 item.properties 与 jar 内的动画资源，不包含业务代码。
 * <p>
 * 物品 jar 没有声明 main 入口类时，加载器会自动使用该实现。
 */
public class BasicItem extends AbstractItem {
}
