package dev.kizuna.meridian.combo.client;

import static org.apache.commons.lang3.Validate.isTrue;

import dev.kizuna.inventoryui.client.ComboWindowProbe;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import dev.kizuna.meridian.combo.ComboLimits;
import dev.kizuna.meridian.combo.client.api.PageWidgets;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.core.UIComponent;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.player.ChatVisiblity;
import org.lwjgl.glfw.GLFW;

/**
 * 连招编辑页的客户端验收：从按 E 打开背包、点入口开始，用鼠标键盘走一遍新建、加式、调顺序、去掉、绑数字键、
 * 设为左键连招、改名、加满、建满、删除，每一步核对连招池并截图；再看旧版界面、浅色主题和英文。
 */
public final class ComboPanelClientTest implements FabricClientGameTest {
    private static final String CRUSHING = "meridian_villager:crushing_fist";
    private static final String INCH = "meridian_villager:inch_power";
    private static final String KICK = "meridian_peddler:mule_kick";
    private static final String SWEEP = "meridian_peddler:roundhouse";
    private static final List<String> VOLUMES = List.of("road", "ambush", "journey");
    private static final int LEARNED = 12;
    private static final int KEY = 3;
    private static final int SETTLE_TICKS = 20;
    private static final int NAME_LENGTH = Combo.MAX_NAME_LENGTH;
    private static final int RELOAD_TICKS = 1200;
    private PanelDriver mouse;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 一个世界里走完整套编辑。
        mouse = new PanelDriver(context);
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamerule spawn_mobs false");
            world.getServer().runCommand("meridian opening complete @a all");
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst().getUUID();
                TechniqueFabric.service().learn(player, CRUSHING);
                TechniqueFabric.service().learn(player, INCH);
                VOLUMES.forEach(volume -> TechniqueFabric.service().learn(player, "meridian_peddler:" + volume));
            });
            context.waitFor(client -> CombatSlotAccess.snapshot().known().getTechniquesCount() >= LEARNED);
            context.runOnClient(client -> {
                client.gui.hud.getChat().clearMessages(false /* clearSentHistory */);
                client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            });
            clearPool(context);
            try {
                openWindow(context);
                buildOne(context);
                bindAndRename(context);
                limits(context);
                otherLooks(context);
            } finally {
                mouse.write();
            }
        }
    }

    private static void clearPool(ClientGameTestContext context) {
        // 新世界会复制上一档的连招（前一个测试留下的），先删干净。
        context.runOnClient(client -> ComboClient.instance().edit((book, limits) ->
                book.combos().forEach(combo -> book.delete(combo.id()))));
    }

    private void openWindow(ClientGameTestContext context) {
        // 按 E 打开背包，点左侧入口列里的「连招」。
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitFor(client -> ComboWindowProbe.entry(ComboUiModule.FEATURE).isPresent());
        context.waitTicks(SETTLE_TICKS);
        var cell = context.computeOnClient(client -> ComboWindowProbe.entry(ComboUiModule.FEATURE).orElseThrow());
        mouse.move(new PanelDriver.Point(cell.x() + cell.width() / 2.0, cell.y() + cell.height() / 2.0));
        mouse.shot("按 E 打开背包，点左侧入口列的「连招」");
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        context.waitFor(client -> PanelDriver.present("combo-new"));
        context.waitTicks(SETTLE_TICKS);
        mouse.shot("刚打开：左边已学功法，连招列表是空的");
        wholeRows(context);
        for (String id : List.of("combo-new", "combo-rename", "combo-delete", "combo-left", "combo-key-5",
                "combo-key-10")) {
            inside(context, id);
        }
        isTrue(book(context).combos().isEmpty(), "开头应是空的连招池");
        mouse.click("combo-learned-" + CRUSHING, "还没有连招时点功法：底部提示先新建");
        isTrue(!status(context).isEmpty(), "没有连招时点功法应有提示");
    }

    private void buildOne(ClientGameTestContext context) {
        // 新建、加四式、调顺序、去掉一式。
        mouse.click("combo-new", "点「新建」：建好一条连招并选中");
        isTrue(book(context).combos().size() == 1, "没建出连招");
        for (String technique : List.of(CRUSHING, INCH, KICK, SWEEP)) {
            mouse.click("combo-learned-" + technique, "点左边的功法，依次加到连招最后");
        }
        steps(context, List.of(CRUSHING, INCH, KICK, SWEEP));
        mouse.click("combo-up-3", "点 ↑ 把第三式提前一位");
        steps(context, List.of(CRUSHING, KICK, INCH, SWEEP));
        mouse.click("combo-down-1", "点 ↓ 把第一式推后一位");
        steps(context, List.of(KICK, CRUSHING, INCH, SWEEP));
        mouse.click("combo-remove-4", "点 × 去掉第四式");
        steps(context, List.of(KICK, CRUSHING, INCH));
    }

    private void bindAndRename(ClientGameTestContext context) {
        // 绑 3 键、设为左键连招、改名；设为左键后同一个按钮可以取消。
        mouse.click("combo-key-" + KEY, "点数字键 3：绑上选中的连招，列表右端标出 [3]");
        isTrue(book(context).key(KEY) == selected(context).id(), "3 键没绑上");
        mouse.click("combo-left", "点「设为左键连招」：列表右端标出 [左键]");
        isTrue(book(context).leftClick() == selected(context).id(), "左键连招没设上");
        mouse.press("combo-left");
        isTrue(book(context).leftClick() == ComboBook.NONE, "再点一次应取消左键连招");
        mouse.press("combo-left");
        type(context, "踢腿接拳");
        mouse.shot("在名称框里输入新名字");
        mouse.click("combo-rename", "点「重命名」");
        isTrue(selected(context).name().equals("踢腿接拳"), "没改上名字：" + selected(context));
        type(context, "拳".repeat(NAME_LENGTH));
        mouse.click("combo-rename", "名字最长 " + NAME_LENGTH + " 个字：列表里截短，悬停看全名");
        isTrue(selected(context).name().length() == NAME_LENGTH, "长名字没改上");
        type(context, "踢腿接拳");
        mouse.press("combo-rename");
    }

    private void limits(ClientGameTestContext context) {
        // 加满六式、建满八条，再多一次都被拒绝并说明；最后删除一条。
        for (String technique : List.of(SWEEP, KICK, INCH)) {
            mouse.press("combo-learned-" + technique);
        }
        mouse.click("combo-learned-" + CRUSHING, "加满六式后再加：底部提示已达上限");
        isTrue(selected(context).steps().size() == limitsOf(context).maxSteps(), "没加满或超了");
        isTrue(!status(context).isEmpty(), "加满后再加应有提示");
        for (int number = 2; number <= limitsOf(context).maxCombos(); number++) {
            mouse.press("combo-new");
        }
        mouse.click("combo-new", "建满八条后再新建：底部提示已达上限");
        isTrue(book(context).combos().size() == limitsOf(context).maxCombos(), "没建满或超了");
        isTrue(!status(context).isEmpty(), "建满后再建应有提示");
        inside(context, "combo-entry-" + book(context).combos().getLast().id());
        mouse.click("combo-delete", "点「删除」：去掉选中的连招");
        isTrue(book(context).combos().size() == limitsOf(context).maxCombos() - 1, "没删掉");
        mouse.click("combo-entry-" + book(context).combos().getFirst().id(), "点列表里的连招切换");
        isTrue(status(context).isEmpty(), "换一条看以后提示应清掉");
    }

    private void otherLooks(ClientGameTestContext context) {
        // 新版大一点的界面；旧版工作台的墨玉和浅色宣纸；英文。
        context.runOnClient(client -> {
            client.options.guiScale().set(2);
            client.resizeGui();
        });
        context.waitTicks(SETTLE_TICKS);
        mouse.move(new PanelDriver.Point(1, 1));
        mouse.shot("新版界面，界面尺寸 2");
        context.runOnClient(client -> {
            client.options.guiScale().set(0);
            client.resizeGui();
            client.gui.setScreen(null);
            var runtime = InventoryUiClient.runtime();
            runtime.uiVersion(UiVersion.CLASSIC);
            runtime.openWorkspace();
            runtime.open(ComboUiModule.FEATURE, null);
        });
        context.waitFor(client -> PanelDriver.present("combo-new"));
        context.waitTicks(SETTLE_TICKS);
        wholeRows(context);
        mouse.shot("旧版界面（墨玉主题）");
        reopen(context, "kiui:xuan_paper");
        mouse.shot("旧版界面（宣纸主题）");
        reopen(context, "kiui:ink_jade");
        context.runOnClient(client -> {
            client.gui.setScreen(null);
            InventoryUiClient.runtime().uiVersion(UiVersion.MODERN);
        });
        language(context, "en_us");
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitTicks(SETTLE_TICKS);
        context.runOnClient(client -> InventoryUiClient.runtime().open(ComboUiModule.FEATURE, null));
        context.waitFor(client -> PanelDriver.present("combo-new"));
        context.waitTicks(SETTLE_TICKS);
        mouse.shot("英文界面");
        context.runOnClient(client -> client.gui.setScreen(null));
        language(context, "zh_cn");
    }

    private static void reopen(ClientGameTestContext context, String theme) {
        // 换主题后关窗重开，按新主题取一遍文字颜色。
        context.runOnClient(client -> {
            var runtime = InventoryUiClient.runtime();
            runtime.theme(theme);
            for (var state : List.copyOf(runtime.workspace().windowBar())) {
                runtime.workspace().windows().close(state.key());
            }
            runtime.open(ComboUiModule.FEATURE, null);
        });
        context.waitFor(client -> PanelDriver.present("combo-new"));
        context.waitTicks(SETTLE_TICKS);
    }

    private static void language(ClientGameTestContext context, String code) {
        // 换语言要重新加载资源包，等加载遮罩退掉。
        context.runOnClient(client -> {
            client.getLanguageManager().setSelected(code);
            client.options.languageCode = code;
            client.reloadResourcePacks();
        });
        context.waitTick();
        context.waitFor(client -> client.gui.overlay() == null, RELOAD_TICKS);
        context.waitTicks(SETTLE_TICKS);
    }

    private void type(ClientGameTestContext context, String text) {
        // 点名称框，删掉原来的字，再逐字输入。
        mouse.press("combo-name");
        context.getInput().pressKey(GLFW.GLFW_KEY_END);
        for (int index = 0; index < NAME_LENGTH; index++) {
            context.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
        }
        context.getInput().typeChars(text);
        context.waitTicks(2);
    }

    private static void steps(ClientGameTestContext context, List<String> expected) {
        // 选中连招现在的式。
        isTrue(selected(context).steps().equals(expected), "步骤不对：" + selected(context));
    }

    private static Combo selected(ClientGameTestContext context) {
        // 测试里第一条就是正在编辑的那条。
        return book(context).combos().getFirst();
    }

    private static ComboBook book(ClientGameTestContext context) {
        // 当前世界的连招池。
        return context.computeOnClient(client -> ComboClient.instance().book().orElseThrow().copy());
    }

    private static ComboLimits limitsOf(ClientGameTestContext context) {
        // 上限。
        return context.computeOnClient(client -> ComboClient.instance().limits());
    }

    private static void wholeRows(ClientGameTestContext context) {
        // 已学列表露出来的是整行：高度加一个行距正好是行高加行距的整数倍。
        int height = context.computeOnClient(client ->
                PanelDriver.find("combo-learned-" + CRUSHING).parent().parent().height());
        isTrue((height + PageWidgets.ROW_GAP) % (PageWidgets.ROW_HEIGHT + PageWidgets.ROW_GAP) == 0,
                "列表截出了半行，高 " + height);
    }

    private static void inside(ClientGameTestContext context, String id) {
        // 组件整个露在外面：不超出任何一层容器，也没有被列表滚出去。
        String fault = context.computeOnClient(client -> {
            UIComponent target = PanelDriver.find(id);
            for (var parent = target.parent(); parent != null; parent = parent.parent()) {
                if (target.x() < parent.x() || target.y() < parent.y()
                        || target.x() + target.width() > parent.x() + parent.width()
                        || target.y() + target.height() > parent.y() + parent.height()) {
                    return id + " 超出 " + parent.getClass().getSimpleName();
                }
            }
            return "";
        });
        isTrue(fault.isEmpty(), fault);
    }

    private static String status(ClientGameTestContext context) {
        // 底部那一行现在写什么。
        return context.computeOnClient(client -> {
            UIComponent line = PanelDriver.find("combo-status");
            return ((LabelComponent) line).text().getString();
        });
    }
}
