package dev.kizuna.meridian.combo.client;

import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import dev.kizuna.meridian.combo.client.api.ComboWindowPage;
import dev.kizuna.meridian.combo.client.api.PageWidgets;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
import java.util.List;
import net.minecraft.util.ARGB;

/** 连招窗口：上面一排页签，下面是当前一页。第一页是连招编辑页，后面是别的模组经入口加的页。 */
final class ComboWindow extends FlowLayout implements AutoCloseable {
    private static final int PADDING = 5;
    private static final int TAB_WIDTH = 64;
    private static final int OPAQUE = 0xFF000000;
    private final ClientRuntime runtime;
    private final List<ComboWindowPage> pages;
    private final FlowLayout tabs = UIContainers.horizontalFlow(Sizing.fill(PageWidgets.FULL), Sizing.content());
    private final FlowLayout body = UIContainers.verticalFlow(Sizing.fill(PageWidgets.FULL), Sizing.expand());
    private ComboWindowPage.Content content;

    ComboWindow(ClientRuntime runtime, List<ComboWindowPage> pages) {
        // 打开时停在第一页。
        super(Sizing.fill(PageWidgets.FULL), Sizing.fill(PageWidgets.FULL), Algorithm.VERTICAL);
        this.runtime = runtime;
        this.pages = List.copyOf(pages);
        // 琉璃主题的窗底半透明，背后的背包会叠在字后面；这一块垫成不透明的同色底。别的主题本来就不透明，不动它的渐变。
        surface((context, component) -> {
            int panel = runtime.color(ThemeTokens.PANEL);
            if (ARGB.alpha(panel) < ARGB.alpha(OPAQUE)) {
                context.fill(component.x(), component.y(), component.x() + component.width(),
                        component.y() + component.height(), ARGB.opaque(panel));
            }
        });
        padding(Insets.of(PADDING));
        gap(PageWidgets.GAP);
        tabs.gap(PageWidgets.GAP);
        child(tabs);
        child(body);
        show(0);
    }

    private void show(int index) {
        // 切页时先清掉上一页的订阅，再建新的一页。
        close();
        tabs.clearChildren();
        for (int number = 0; number < pages.size(); number++) {
            int target = number;
            var tab = PageWidgets.button(runtime, pages.get(number).title(), () -> show(target));
            tab.centered().selected(number == index).horizontalSizing(Sizing.fixed(TAB_WIDTH));
            tab.id("combo-tab-" + number);
            tabs.child(tab);
        }
        content = pages.get(index).create(runtime);
        body.clearChildren();
        body.child(content.component());
    }

    @Override
    public void close() {
        // 关窗或切页：当前页释放自己的订阅。
        if (content != null) {
            content.close();
            content = null;
        }
    }
}
