package dev.kizuna.meridian.combo.client;

import dev.kizuna.meridian.combat.fabric.client.CombatHudAddons;
import dev.kizuna.meridian.combo.ComboBook;
import dev.kizuna.meridian.combo.ComboRunner;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** 十槽 HUD 上的连招部分：状态行写左键连招开没开、现在第几式；绑了连招的数字键槽里写连招短名。 */
final class ComboHud {
    private static final int TEXT_COLOR = 0xffe8d27a;
    private static final int NAME_COLUMNS = 2;
    private static final int HALF = 2;
    private static final int LINE_HEIGHT_HALF = 4;

    private ComboHud() {
        // 只有静态绘制入口。
    }

    static Optional<Component> status(ComboClient owner) {
        // 有进度时写「连招：名字 2/5」，左键开关开着时前面加开关字样；两样都没有就不写。
        Optional<ComboRunner.Progress> progress = owner.runner().progress();
        boolean on = owner.leftClickOn();
        if (progress.isEmpty() && !on) {
            return Optional.empty();
        }
        var line = Component.empty();
        if (on) {
            line.append(Component.translatable("hud.meridian_combo.left_on"));
        }
        progress.ifPresent(value -> {
            if (on) {
                line.append(" ");
            }
            line.append(Component.translatable("hud.meridian_combo.progress", value.combo().name(),
                    value.step(), value.combo().steps().size()));
        });
        return Optional.of(line);
    }

    /** 数字键绑了连招时，槽里不画功法图标，改写连招名字的头两个字。 */
    static final class KeyOverlay implements CombatHudAddons.SlotOverlay {
        private final ComboClient owner;

        KeyOverlay(ComboClient owner) {
            this.owner = owner;
        }

        @Override
        public boolean covers(int number) {
            // 当前分档里这个键绑了连招。
            return owner.book().map(book -> book.key(number) != ComboBook.NONE).orElse(false);
        }

        @Override
        public void draw(GuiGraphicsExtractor context, int number, int x, int y, int size) {
            // 名字头两个字居中；图标由美术出图后替换。
            var client = Minecraft.getInstance();
            String name = owner.book().flatMap(book -> book.find(book.key(number)))
                    .map(combo -> combo.name().substring(0, Math.min(NAME_COLUMNS, combo.name().length())))
                    .orElse("");
            context.centeredText(client.font, name, x + size / HALF, y + size / HALF - LINE_HEIGHT_HALF, TEXT_COLOR);
        }
    }
}
