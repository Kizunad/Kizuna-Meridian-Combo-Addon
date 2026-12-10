package dev.kizuna.meridian.combo.client.api;

import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.component.UIComponents;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.ScrollContainer;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.Sizing;
import net.minecraft.network.chat.Component;

/** 连招窗口各页共用的中性控件：颜色都取工作区当前主题，深浅主题都看得清。 */
public final class PageWidgets {
    public static final int FULL = 100;
    public static final int GAP = 3;
    public static final int ROW_HEIGHT = 16;
    public static final int ROW_GAP = 1;
    private static final int SCROLLBAR = 2;

    private PageWidgets() {
        // 只有工厂方法。
    }

    public static LabelComponent label(ClientRuntime runtime, Component text, String token) {
        // 撑满一行、放不下就换行；不描阴影，浅色主题下不发糊。
        var label = UIComponents.label(text).color(Color.ofArgb(runtime.color(token)));
        label.shadow(false /* shadow */);
        label.horizontalSizing(Sizing.fill(FULL));
        return label;
    }

    public static LabelComponent title(ClientRuntime runtime, Component text) {
        // 一栏或一段的标题。
        return label(runtime, text, ThemeTokens.ACCENT);
    }

    public static ScrollContainer<FlowLayout> scroll(ClientRuntime runtime, FlowLayout list) {
        // 占满剩下高度、高矮不一的内容；放不下就滚动。
        return withBar(runtime, UIContainers.verticalScroll(Sizing.fill(FULL), Sizing.expand(), list));
    }

    public static ScrollContainer<FlowLayout> rows(ClientRuntime runtime, FlowLayout list) {
        // 一行一个按钮、行距 ROW_GAP 的列表：只露整行，滚动也按整行走。外面要套一层占满剩下高度的容器。
        list.gap(ROW_GAP);
        return withBar(runtime, new RowScroll(list, ROW_HEIGHT + ROW_GAP, ROW_GAP));
    }

    private static ScrollContainer<FlowLayout> withBar(ClientRuntime runtime, ScrollContainer<FlowLayout> scroll) {
        // 放不下时右边一直显示滚动条，不等鼠标移过去。
        scroll.scrollbarThiccness(SCROLLBAR);
        scroll.scrollbar((context, x, y, width, height, trackX, trackY, trackWidth, trackHeight, touched, direction,
                active) -> {
            if (active) {
                context.fill(trackX, trackY, trackX + trackWidth, trackY + trackHeight,
                        runtime.color(ThemeTokens.CONTROL));
                context.fill(x, y, x + width, y + height, runtime.color(ThemeTokens.MUTED_TEXT));
            }
        });
        return scroll;
    }

    public static PageButton button(ClientRuntime runtime, Component text, Runnable action) {
        // 撑满一行的按钮。
        return new PageButton(runtime, text, action);
    }

    public static PageButton check(ClientRuntime runtime, Component text, boolean checked, Runnable action) {
        // 左边带勾选框的一行。
        var button = new PageButton(runtime, text, action);
        button.check(checked);
        return button;
    }
}
