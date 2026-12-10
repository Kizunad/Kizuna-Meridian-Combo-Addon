package dev.kizuna.meridian.combo;

import dev.kizuna.meridian.combat.core.CombatIds;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 一个分档里的连招池：若干条连招、十个数字键各绑哪条（0 为不绑）、左键用哪条（0 为没选）。
 * 所有修改都先校验再落地，失败抛 IllegalArgumentException，原样不动。只在客户端线程用。
 */
public final class ComboBook {
    public static final int NONE = 0;
    private final List<Combo> combos = new ArrayList<>();
    private final int[] keys = new int[CombatIds.SLOT_COUNT];
    private int leftClick = NONE;
    private int nextId = 1;

    public ComboBook() {
        // 空池：没有连招，数字键和左键都没绑。
    }

    public ComboBook(List<Combo> combos, List<Integer> keys, int leftClick, ComboLimits limits) {
        // 从文件恢复：条数、步数、引用都要对得上，任何一项不对整份拒绝。
        if (combos.size() > limits.maxCombos() || keys.size() != CombatIds.SLOT_COUNT) {
            throw new IllegalArgumentException("连招条数或数字键个数不对");
        }
        for (Combo combo : combos) {
            if (combo.steps().size() > limits.maxSteps() || find(combo.id()).isPresent()) {
                throw new IllegalArgumentException("连招步数超限或编号重复");
            }
            this.combos.add(combo);
            nextId = Math.max(nextId, combo.id() + 1);
        }
        for (int index = 0; index < keys.size(); index++) {
            this.keys[index] = reference(keys.get(index));
        }
        this.leftClick = reference(leftClick);
    }

    public List<Combo> combos() {
        // 按玩家建的先后排列。
        return List.copyOf(combos);
    }

    public Optional<Combo> find(int id) {
        // 编号查连招；不存在为空。
        return combos.stream().filter(combo -> combo.id() == id).findFirst();
    }

    public int create(String name, ComboLimits limits) {
        // 新建一条空连招，返回编号；名字查重，条数到上限就拒绝。
        Combo.validateName(name);
        if (combos.size() >= limits.maxCombos()) {
            throw new ComboRejection(ComboRejection.Reason.COMBOS_FULL, limits.maxCombos());
        }
        if (combos.stream().anyMatch(combo -> combo.name().equals(name))) {
            throw new ComboRejection(ComboRejection.Reason.DUPLICATE_NAME, 0);
        }
        int id = nextId++;
        combos.add(new Combo(id, name, List.of()));
        return id;
    }

    public void rename(int id, String name) {
        // 改名同样查重，和自己同名不算重。
        Combo combo = require(id);
        if (combos.stream().anyMatch(other -> other.id() != id && other.name().equals(name))) {
            throw new ComboRejection(ComboRejection.Reason.DUPLICATE_NAME, 0);
        }
        replace(combo.withName(name));
    }

    public void delete(int id) {
        // 删掉连招同时解开绑着它的数字键和左键。
        require(id);
        combos.removeIf(combo -> combo.id() == id);
        for (int index = 0; index < keys.length; index++) {
            if (keys[index] == id) {
                keys[index] = NONE;
            }
        }
        if (leftClick == id) {
            leftClick = NONE;
        }
    }

    public void insertStep(int id, int position, String techniqueId, ComboLimits limits) {
        // position 从 1 数，等于步数加一表示接在最后；步数到上限就拒绝。
        Combo combo = require(id);
        CombatIds.validateTechnique(techniqueId);
        if (combo.steps().size() >= limits.maxSteps()) {
            throw new ComboRejection(ComboRejection.Reason.STEPS_FULL, limits.maxSteps());
        }
        if (position < 1 || position > combo.steps().size() + 1) {
            throw new IllegalArgumentException("位置超出范围");
        }
        var steps = new ArrayList<>(combo.steps());
        steps.add(position - 1, techniqueId);
        replace(combo.withSteps(steps));
    }

    public void removeStep(int id, int position) {
        // position 从 1 数。
        Combo combo = require(id);
        requirePosition(combo, position);
        var steps = new ArrayList<>(combo.steps());
        steps.remove(position - 1);
        replace(combo.withSteps(steps));
    }

    public void moveStep(int id, int from, int to) {
        // 把第 from 式挪到第 to 式的位置，其余顺次让开。
        Combo combo = require(id);
        requirePosition(combo, from);
        requirePosition(combo, to);
        var steps = new ArrayList<>(combo.steps());
        String moved = steps.remove(from - 1);
        steps.add(to - 1, moved);
        replace(combo.withSteps(steps));
    }

    public void bindKey(int number, int id) {
        // 数字键 1–10（10 即 0 键）绑一条连招；NONE 解绑。
        int index = CombatIds.slotIndex(number);
        keys[index] = reference(id);
    }

    public int key(int number) {
        // 这个数字键绑的连招编号，没绑为 NONE。
        return keys[CombatIds.slotIndex(number)];
    }

    public List<Integer> keys() {
        // 十个键依次是 1–9、0。
        return Arrays.stream(keys).boxed().toList();
    }

    public void selectLeftClick(int id) {
        // 选一条作为左键连招；NONE 表示不选。
        leftClick = reference(id);
    }

    public int leftClick() {
        // 左键连招的编号，没选为 NONE。
        return leftClick;
    }

    public ComboBook copy() {
        // 新分档首次进入时复制上一档，和十槽一样。
        var copy = new ComboBook();
        copy.combos.addAll(combos);
        System.arraycopy(keys, 0, copy.keys, 0, keys.length);
        copy.leftClick = leftClick;
        copy.nextId = nextId;
        return copy;
    }

    @Override
    public boolean equals(Object other) {
        // 内容相同即相等，编号计数器不参与。
        return other instanceof ComboBook book && combos.equals(book.combos) && Arrays.equals(keys, book.keys)
                && leftClick == book.leftClick;
    }

    @Override
    public int hashCode() {
        // 与 equals 一致。
        return Objects.hash(combos, Arrays.hashCode(keys), leftClick);
    }

    private int reference(int id) {
        // 引用只能是 NONE 或现有连招。
        if (id != NONE) {
            require(id);
        }
        return id;
    }

    private Combo require(int id) {
        // 编号不存在时给出可读原因。
        return find(id).orElseThrow(() -> new IllegalArgumentException("没有编号为 " + id + " 的连招"));
    }

    private static void requirePosition(Combo combo, int position) {
        // 第几式从 1 数。
        if (position < 1 || position > combo.steps().size()) {
            throw new IllegalArgumentException("这条连招没有第 " + position + " 式");
        }
    }

    private void replace(Combo next) {
        // 按编号原位替换，保持先后顺序。
        for (int index = 0; index < combos.size(); index++) {
            if (combos.get(index).id() == next.id()) {
                combos.set(index, next);
                return;
            }
        }
    }
}
