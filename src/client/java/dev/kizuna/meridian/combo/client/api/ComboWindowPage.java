package dev.kizuna.meridian.combo.client.api;

import dev.kizuna.inventoryui.client.ClientRuntime;
import io.wispforest.owo.ui.core.UIComponent;
import net.minecraft.network.chat.Component;

/**
 * 连招窗口里多加的一页。别的模组在 fabric.mod.json 的 {@value #ENTRYPOINT} 入口里提供实现，窗口按登记顺序排在连招页后面。
 * 入口只在客户端、由连招窗口取用；提供方不必把连招写进 depends（连招只在客户端装，写了专用服务器起不来）。
 */
public interface ComboWindowPage {
    String ENTRYPOINT = "meridian_combo_page";

    /** 页签上的名字。 */
    Component title();

    /** 每次切到这一页建一份新的；切走或关窗时调 {@link Content#close()}。 */
    Content create(ClientRuntime runtime);

    /** 一页的组件和它的清理；组件撑满页签以下的区域。 */
    interface Content extends AutoCloseable {
        UIComponent component();

        /** 释放订阅。 */
        @Override
        void close();
    }
}
