package dev.kizuna.meridian.combo;

import dev.kizuna.meridian.combat.core.CombatIds;
import java.util.List;

/**
 * 一条连招：玩家起的名字和按顺序排好的式。id 在一个分档里唯一、不复用，改名、调顺序都不会断掉数字键和左键的引用。
 * 同一式可以出现多次；式没学会或内容被移除时这一步保留，执行时跳过。
 */
public record Combo(int id, String name, List<String> steps) {
    public static final int MAX_NAME_LENGTH = 32;

    public Combo {
        // 名字非空、不超长；每一步都得是完整的命名空间 ID。
        if (id <= 0) {
            throw new IllegalArgumentException("连招编号必须是正数");
        }
        validateName(name);
        steps = List.copyOf(steps);
        steps.forEach(CombatIds::validateTechnique);
    }

    public static void validateName(String name) {
        // 命令和编辑页共用：去掉首尾空白后不能为空，不超过上限。
        if (name == null || name.isBlank() || name.strip().length() != name.length()
                || name.length() > MAX_NAME_LENGTH) {
            throw new ComboRejection(ComboRejection.Reason.INVALID_NAME, MAX_NAME_LENGTH);
        }
    }

    public Combo withName(String next) {
        // 改名不动步骤和编号。
        return new Combo(id, next, steps);
    }

    public Combo withSteps(List<String> next) {
        // 改步骤不动名字和编号。
        return new Combo(id, name, next);
    }
}
