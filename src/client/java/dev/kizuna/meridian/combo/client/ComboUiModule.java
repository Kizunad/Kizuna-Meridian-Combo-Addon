package dev.kizuna.meridian.combo.client;

import dev.kizuna.inventoryui.client.ClientBindings;
import dev.kizuna.inventoryui.client.ClientModule;
import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.registry.FrameworkCatalog;
import dev.kizuna.inventoryui.window.UiWindowDefinition;
import dev.kizuna.meridian.combo.client.api.ComboWindowPage;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 在 Inventory UI 工作台「修炼」下、功法配置旁边登记「连招」窗口。窗口第一页编辑本地连招池，不施放。 */
public final class ComboUiModule implements ClientModule {
    public static final String FEATURE = "meridian_combo:combos";
    private static final String WINDOW = "meridian_combo:combo_window";
    private static final int MIN_WIDTH = 360;
    private static final int MIN_HEIGHT = 240;
    private static final int PREFERRED_WIDTH = 600;
    private static final int PREFERRED_HEIGHT = 390;
    /** 新版 E 背包入口列里排在功法配置（70）之后。 */
    private static final int ENTRY_ORDER = 71;
    private static final Identifier ENTRY_ICON = Identifier.fromNamespaceAndPath("meridian_combo", "combo");

    @Override
    public FrameworkCatalog.Module definition() {
        // 窗口尺寸和功法配置一致，三栏并排。
        var window = new UiWindowDefinition(WINDOW, FEATURE, MIN_WIDTH, MIN_HEIGHT,
                PREFERRED_WIDTH, PREFERRED_HEIGHT, Set.of(UiWindowDefinition.Capability.WINDOW));
        return FrameworkCatalog.Module.of(FEATURE, Set.of("kiui:core"),
                new FrameworkCatalog.Window(window),
                new FrameworkCatalog.Feature(FEATURE, "连招", "修炼", "meridian_combo:combo", WINDOW));
    }

    @Override
    public void register(ClientBindings bindings) {
        // 每个窗口一棵组件树，关窗时释放订阅。
        bindings.window(WINDOW, (runtime, state) -> {
            var content = new ComboWindow(runtime, pages());
            state.scope().addCleanup(content::close);
            return content;
        });
        bindings.entry(FEATURE, ENTRY_ORDER, ENTRY_ICON);
    }

    private static List<ComboWindowPage> pages() {
        // 连招编辑页在前，别的模组经入口加的页跟在后面。
        var pages = new ArrayList<ComboWindowPage>();
        pages.add(new EditPage());
        pages.addAll(FabricLoader.getInstance().getEntrypoints(ComboWindowPage.ENTRYPOINT, ComboWindowPage.class));
        return pages;
    }

    /** 窗口的第一页：连招编辑。 */
    private static final class EditPage implements ComboWindowPage {
        @Override
        public Component title() {
            // 页签名和窗口名相同。
            return Component.translatable("meridian_combo.ui.feature");
        }

        @Override
        public Content create(ClientRuntime runtime) {
            // 每次切回来重新读一遍连招池。
            return new ComboPanel(runtime, ComboClient.instance());
        }
    }
}
