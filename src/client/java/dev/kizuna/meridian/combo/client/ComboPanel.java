package dev.kizuna.meridian.combo.client;

import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.client.WindowInputHandler;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import dev.kizuna.meridian.combat.core.CombatIds;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import io.wispforest.owo.ui.component.ButtonComponent;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.component.TextBoxComponent;
import io.wispforest.owo.ui.component.UIComponents;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.UIComponent;
import java.util.Optional;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * 连招编辑页：左栏已学功法（点一下加到选中连招末尾），中栏连招列表（新建、改名、删除、设为左键连招），
 * 右栏选中连招的招式顺序（上移、去掉）和十个数字键（点一下绑上或解开选中的连招）。中性外观，所有修改经
 * {@link ComboClient#edit} 校验和保存，失败原因写在底部。
 */
final class ComboPanel extends FlowLayout implements WindowInputHandler, AutoCloseable {
    private static final int FULL = 100;
    private static final int LEFT_COLUMN = 34;
    private static final int MIDDLE_COLUMN = 30;
    private static final int RIGHT_COLUMN = 36;
    private static final int GAP = 4;
    private static final int PADDING = 6;
    private static final int ROW_HEIGHT = 16;
    private static final int SMALL_BUTTON = 16;
    private static final int KEY_BUTTON = 22;
    private static final int KEYS_PER_ROW = 5;
    private static final String SELECTED_MARK = "▶ ";
    private static final String UP = "↑";
    private static final String REMOVE = "×";
    private final ClientRuntime runtime;
    private final ComboClient owner;
    private final AutoCloseable comboSubscription;
    private final AutoCloseable slotSubscription;
    private final TextBoxComponent nameBox;
    private final LabelComponent status;
    private int selected = ComboBook.NONE;

    ComboPanel(ClientRuntime runtime, ComboClient owner) {
        // 订阅连招池和已学列表的变化，变了就整页重画。
        super(Sizing.fill(FULL), Sizing.fill(FULL), Algorithm.VERTICAL);
        this.runtime = runtime;
        this.owner = owner;
        padding(Insets.of(PADDING));
        gap(GAP);
        nameBox = UIComponents.textBox(Sizing.fill(FULL), "");
        nameBox.setMaxLength(Combo.MAX_NAME_LENGTH);
        status = label(Component.empty());
        comboSubscription = owner.subscribe(this::rebuild);
        slotSubscription = CombatSlotAccess.subscribe(this::rebuild);
        rebuild();
    }

    private void rebuild() {
        // 三栏加底部状态行；选中的连招被删掉时改选第一条。
        clearChildren();
        Optional<ComboBook> book = owner.book();
        if (book.isEmpty()) {
            child(label(Component.translatable("message.meridian_combo.not_connected")));
            return;
        }
        if (book.get().find(selected).isEmpty()) {
            selected = book.get().combos().stream().mapToInt(Combo::id).findFirst().orElse(ComboBook.NONE);
        }
        var columns = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.expand());
        columns.gap(GAP);
        columns.child(learnedColumn());
        columns.child(comboColumn(book.get()));
        columns.child(stepColumn(book.get()));
        child(columns);
        child(status);
    }

    private UIComponent learnedColumn() {
        // 已学功法，守式不列；点一下加到选中连招的最后。
        var list = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
        list.gap(1);
        for (var entry : CombatSlotAccess.snapshot().known().getTechniquesList()) {
            if (entry.getGuard()) {
                continue;
            }
            String id = entry.getId();
            list.child(button(Component.literal(entry.getName()), () -> edit((book, limits) ->
                    book.insertStep(selected, stepCount(book) + 1, id, limits))));
        }
        return column(LEFT_COLUMN, Component.translatable("meridian_combo.ui.learned"), list);
    }

    private UIComponent comboColumn(ComboBook book) {
        // 连招列表和对选中连招的操作。
        var list = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
        list.gap(1);
        for (Combo combo : book.combos()) {
            var title = Component.literal(combo.name());
            if (combo.id() == selected) {
                title = Component.literal(SELECTED_MARK + combo.name());
            }
            if (combo.id() == book.leftClick()) {
                title.append(" · ").append(Component.translatable("meridian_combo.ui.left_click_selected"));
            }
            int id = combo.id();
            list.child(button(title, () -> {
                selected = id;
                nameBox.setValue(combo.name());
                rebuild();
            }));
        }
        list.child(button(Component.translatable("meridian_combo.ui.new"), this::create));
        list.child(nameBox);
        list.child(button(Component.translatable("meridian_combo.ui.rename"),
                () -> edit((target, limits) -> target.rename(selected, nameBox.getValue().strip()))));
        list.child(button(Component.translatable("meridian_combo.ui.left_click"),
                () -> edit((target, limits) -> target.selectLeftClick(selected))));
        list.child(button(Component.translatable("meridian_combo.ui.delete"),
                () -> edit((target, limits) -> target.delete(selected))));
        return column(MIDDLE_COLUMN, Component.translatable("meridian_combo.ui.combos"), list);
    }

    private UIComponent stepColumn(ComboBook book) {
        // 选中连招的各式（上移、去掉）和十个数字键。
        var list = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
        list.gap(1);
        Optional<Combo> combo = book.find(selected);
        if (combo.isEmpty()) {
            list.child(label(Component.translatable("meridian_combo.ui.no_combo")));
        } else if (combo.get().steps().isEmpty()) {
            list.child(label(Component.translatable("meridian_combo.ui.empty_steps")));
        } else {
            for (int index = 0; index < combo.get().steps().size(); index++) {
                list.child(stepRow(index + 1, combo.get().steps().get(index)));
            }
        }
        list.child(label(Component.translatable("meridian_combo.ui.keys")));
        list.child(keyRow(book, 1));
        list.child(keyRow(book, KEYS_PER_ROW + 1));
        return column(RIGHT_COLUMN, Component.translatable("meridian_combo.ui.steps"), list);
    }

    private UIComponent stepRow(int position, String techniqueId) {
        // 「1. 式名」后面跟上移和去掉。
        var row = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.fixed(ROW_HEIGHT));
        row.gap(GAP);
        var name = UIComponents.label(Component.literal(position + ". ").append(ComboText.step(techniqueId)));
        name.color(Color.ofArgb(runtime.color(ThemeTokens.TEXT)));
        name.horizontalSizing(Sizing.expand());
        row.child(name);
        if (position > 1) {
            row.child(small(UP, () -> edit((book, limits) -> book.moveStep(selected, position, position - 1))));
        }
        row.child(small(REMOVE, () -> edit((book, limits) -> book.removeStep(selected, position))));
        return row;
    }

    private UIComponent keyRow(ComboBook book, int first) {
        // 五个数字键一行；键上写绑着的连招名字头一个字，点一下绑上选中的连招，再点解开。
        var row = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.fixed(KEY_BUTTON));
        row.gap(1);
        for (int number = first; number < first + KEYS_PER_ROW && number <= CombatIds.SLOT_COUNT; number++) {
            int key = number;
            String bound = book.find(book.key(key)).map(combo -> combo.name().substring(0, 1)).orElse("");
            var text = Component.literal(ComboText.keyName(key) + bound);
            var button = button(text, () -> edit((target, limits) -> {
                if (target.key(key) == selected) {
                    target.bindKey(key, ComboBook.NONE);
                } else {
                    target.bindKey(key, selected);
                }
            }));
            button.horizontalSizing(Sizing.fixed(KEY_BUTTON * 2));
            row.child(button);
        }
        return row;
    }

    private void create() {
        // 用名字框里的名字新建；没写时按编号起一个，新建后选中它。
        String typed = nameBox.getValue().strip();
        int next = owner.book().map(book -> book.combos().size() + 1).orElse(1);
        String name = typed;
        if (typed.isEmpty()) {
            name = Component.translatable("meridian_combo.ui.default_name", next).getString();
        }
        String chosen = name;
        int[] created = new int[1];
        var result = owner.edit((book, limits) -> created[0] = book.create(chosen, limits));
        if (result.status() != ComboClient.Result.Status.REJECTED) {
            selected = created[0];
            nameBox.setValue("");
        }
        report(result);
        rebuild();
    }

    private void edit(ComboClient.Edit edit) {
        // 修改后整页重画（订阅会触发），结果写在底部。
        report(owner.edit(edit));
    }

    private void report(ComboClient.Result result) {
        // 成功不写字，失败和只在本会话生效写原因。
        status.text(Component.literal(result.message()));
    }

    private int stepCount(ComboBook book) {
        // 选中连招现在几式。
        return book.find(selected).map(combo -> combo.steps().size()).orElse(0);
    }

    private UIComponent column(int percent, Component title, FlowLayout list) {
        // 一栏：标题加可滚动的列表。
        var column = UIContainers.verticalFlow(Sizing.fill(percent), Sizing.fill(FULL));
        column.gap(GAP);
        column.child(label(title));
        column.child(UIContainers.verticalScroll(Sizing.fill(FULL), Sizing.expand(), list));
        return column;
    }

    private LabelComponent label(Component text) {
        // 文字颜色取工作区主题。
        var label = UIComponents.label(text).color(Color.ofArgb(runtime.color(ThemeTokens.TEXT)));
        label.horizontalSizing(Sizing.fill(FULL));
        return label;
    }

    private ButtonComponent button(Component text, Runnable action) {
        // 中性主题按钮，整栏宽。
        var button = UIComponents.button(text, ignored -> action.run());
        button.renderer((graphics, component, delta) -> {
            String token = ThemeTokens.CONTROL;
            if (component.isHoveredOrFocused()) {
                token = ThemeTokens.CONTROL_HOVER;
            }
            int x = component.getX();
            int y = component.getY();
            graphics.fill(x, y, x + component.getWidth(), y + component.getHeight(), runtime.color(token));
        });
        button.horizontalSizing(Sizing.fill(FULL));
        button.verticalSizing(Sizing.fixed(ROW_HEIGHT));
        return button;
    }

    private ButtonComponent small(String symbol, Runnable action) {
        // 行尾的小方按钮。
        var button = button(Component.literal(symbol), action);
        button.horizontalSizing(Sizing.fixed(SMALL_BUTTON));
        return button;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // 名字框有焦点时由它自己处理；面板不拦别的键。
        return false;
    }

    @Override
    public void keyReleased(KeyEvent event) {
        // 没有长按状态要清。
    }

    @Override
    public void cancelInput() {
        // 没有拖动等临时交互。
    }

    @Override
    public void close() {
        // 关窗释放两个订阅。
        release(comboSubscription);
        release(slotSubscription);
    }

    private static void release(AutoCloseable subscription) {
        // 订阅句柄只是从列表里移除自己，不会真的抛出；抛了说明有错，直接报出来。
        try {
            subscription.close();
        } catch (Exception failure) {
            throw new IllegalStateException("释放订阅失败", failure);
        }
    }
}
