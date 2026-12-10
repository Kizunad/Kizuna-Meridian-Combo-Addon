package dev.kizuna.meridian.combo.client;

import dev.kizuna.meridian.combat.core.CombatHud;
import dev.kizuna.meridian.combat.core.CombatIds;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combat.protocol.pb.CombatMessages.KnownTechnique;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/** 命令列表和编辑页共用的连招文字：式名取已学列表，没学会的写 ID 并标失效。 */
final class ComboText {
    private static final String STEP_SEPARATOR = " → ";
    private static final int TENTH_KEY = 10;

    private ComboText() {
        // 只有静态方法。
    }

    static Component line(Combo combo, ComboBook book) {
        // 「#编号 名字：式 → 式」，后面写绑的数字键和左键。
        MutableComponent line = Component.translatable("message.meridian_combo.list_head", combo.id(), combo.name());
        for (int index = 0; index < combo.steps().size(); index++) {
            if (index > 0) {
                line.append(STEP_SEPARATOR);
            }
            line.append(step(combo.steps().get(index)));
        }
        for (int number = 1; number <= CombatIds.SLOT_COUNT; number++) {
            if (book.key(number) == combo.id()) {
                line.append(" ").append(Component.translatable("message.meridian_combo.list_key", keyName(number)));
            }
        }
        if (book.leftClick() == combo.id()) {
            line.append(" ").append(Component.translatable("message.meridian_combo.list_left"));
        }
        return line;
    }

    static Component step(String techniqueId) {
        // 学会了写式名；没学会写 ID 加失效字样。
        Optional<KnownTechnique> known = CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                .filter(entry -> entry.getId().equals(techniqueId) && !entry.getGuard())
                .findFirst();
        if (known.isPresent()) {
            return Component.literal(known.get().getName());
        }
        return Component.translatable("message.meridian_combo.step_invalid", techniqueId);
    }

    static Optional<Identifier> icon(String techniqueId) {
        // 学会了、而且资源包里有这张图才画；没有就只写名字。
        return CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                .filter(entry -> entry.getId().equals(techniqueId))
                .map(entry -> CombatHud.texture(entry.getIconId()))
                .filter(texture -> !texture.isEmpty())
                .map(Identifier::parse)
                .filter(texture -> Minecraft.getInstance().getResourceManager().getResource(texture).isPresent())
                .findFirst();
    }

    static String keyName(int number) {
        // 第十个键是 0。
        if (number == TENTH_KEY) {
            return "0";
        }
        return Integer.toString(number);
    }
}
