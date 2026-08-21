package com.caca.gauge_auto_link.mixin;

import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour;
import com.simibubi.create.content.logistics.factoryBoard.FactoryPanelConnectionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 访问 Create 私有的可连接性判定 checkForIssues。
 * 判定条件（距离/朝向/非空/容量/已连接）全部跟随 Create 实现，Create 更新后自动生效。
 * 返回 null = 可连接，非 null = 错误翻译键。
 */
@Mixin(FactoryPanelConnectionHandler.class)
public interface FactoryPanelConnectionHandlerAccessor {
    @Invoker("checkForIssues")
    static String callCheckForIssues(FactoryPanelBehaviour from, FactoryPanelBehaviour to) {
        throw new AssertionError();
    }
}
