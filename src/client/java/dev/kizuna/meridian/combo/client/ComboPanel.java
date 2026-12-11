package dev.kizuna.meridian.combo.client;

import static dev.kizuna.meridian.combo.client.api.PageWidgets.FULL;
import static dev.kizuna.meridian.combo.client.api.PageWidgets.GAP;
import static dev.kizuna.meridian.combo.client.api.PageWidgets.ROW_HEIGHT;

import dev.kizuna.inventoryui.client.ClientRuntime;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import dev.kizuna.meridian.combat.core.CombatIds;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import dev.kizuna.meridian.combo.client.api.ComboWindowPage;
import dev.kizuna.meridian.combo.client.api.PageButton;
import dev.kizuna.meridian.combo.client.api.PageWidgets;
import io.wispforest.owo.ui.component.LabelComponent;
import io.wispforest.owo.ui.component.TextBoxComponent;
import io.wispforest.owo.ui.component.UIComponents;
import io.wispforest.owo.ui.container.FlowLayout;
import io.wispforest.owo.ui.container.ScrollContainer;
import io.wispforest.owo.ui.container.UIContainers;
import io.wispforest.owo.ui.core.Color;
import io.wispforest.owo.ui.core.Insets;
import io.wispforest.owo.ui.core.Sizing;
import io.wispforest.owo.ui.core.UIComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

/**
 * 连招编辑页：左栏已学功法（点一下加到选中连招末尾），中栏连招列表和新建、重命名、删除、设为左键连招，
 * 右栏选中连招的招式顺序（上移、下移、去掉）和十个数字键（点一下绑上或解开选中的连招）。所有修改经
 * {@link ComboClient#edit} 校验和保存，失败原因写在底部。三栏的框架一直不动，只换列表里的行，
 * 所以服务端推送已学列表时不会打断正在输入的名字，也不会让列表跳回开头。
 */
final class ComboPanel extends FlowLayout implements ComboWindowPage.Content {
    private static final int LEFT_COLUMN = 29;
    private static final int MIDDLE_COLUMN = 34;
    private static final int RIGHT_COLUMN = 35;
    private static final int THIRD = 32;
    private static final int SMALL_BUTTON = 14;
    private static final int STATUS_HEIGHT = 10;
    /** 名称框里字的高度和四边留白，加起来正好一行高。 */
    private static final int NAME_TEXT_HEIGHT = 8;
    private static final int NAME_INSET = (ROW_HEIGHT - NAME_TEXT_HEIGHT) / 2;
    private static final int KEYS_PER_ROW = 5;
    private static final int KEY_PERCENT = 100 / KEYS_PER_ROW;
    private static final double BOTTOM = 1;
    /** 列表右边给滚动条留的宽度。 */
    private static final int SCROLLBAR = 4;
    private static final String UP = "↑";
    private static final String DOWN = "↓";
    private static final String REMOVE = "×";
    private final ClientRuntime runtime;
    private final ComboClient owner;
    private final AutoCloseable comboSubscription;
    private final AutoCloseable slotSubscription;
    private final FlowLayout learned = list();
    private final FlowLayout combos = list();
    private final FlowLayout steps = list();
    private final FlowLayout leftAction = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
    private final FlowLayout keys = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
    private final ScrollContainer<FlowLayout> comboScroll;
    private final LabelComponent combosTitle;
    private final LabelComponent stepsTitle;
    private final TextBoxComponent nameBox;
    private final LabelComponent status;
    private List<Learned> shownLearned = List.of();
    private int selected = ComboBook.NONE;

    /** 左栏一行要用到的内容；冷却等变化不算，免得周期推送时重建。 */
    private record Learned(String id, String name, Optional<Identifier> icon) { }

    ComboPanel(ClientRuntime runtime, ComboClient owner) {
        // 先搭好三栏，再订阅连招池和已学列表的变化。
        super(Sizing.fill(FULL), Sizing.fill(FULL), Algorithm.VERTICAL);
        this.runtime = runtime;
        this.owner = owner;
        gap(GAP);
        combosTitle = PageWidgets.title(runtime, Component.empty());
        stepsTitle = PageWidgets.title(runtime, Component.empty());
        nameBox = UIComponents.textBox(Sizing.fill(FULL), "");
        nameBox.verticalSizing(Sizing.fixed(NAME_TEXT_HEIGHT));
        nameBox.setMaxLength(Combo.MAX_NAME_LENGTH);
        nameBox.setHint(Component.translatable("meridian_combo.ui.name_hint")
                .withColor(ARGB.transparent(runtime.color(ThemeTokens.MUTED_TEXT))));
        nameBox.setBordered(false);
        nameBox.setTextColor(runtime.color(ThemeTokens.TEXT));
        nameBox.setTextShadow(false);
        nameBox.id("combo-name");
        status = PageWidgets.label(runtime, Component.empty(), ThemeTokens.TEXT);
        status.id("combo-status");
        var columns = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.expand());
        columns.gap(GAP);
        comboScroll = PageWidgets.rows(runtime, combos);
        columns.child(column(LEFT_COLUMN, PageWidgets.title(runtime,
                Component.translatable("meridian_combo.ui.learned")), PageWidgets.rows(runtime, learned)));
        columns.child(column(MIDDLE_COLUMN, combosTitle, comboScroll).child(nameFrame()).child(actions()));
        columns.child(column(RIGHT_COLUMN, stepsTitle, PageWidgets.rows(runtime, steps))
                .child(PageWidgets.title(runtime, Component.translatable("meridian_combo.ui.keys"))).child(keys));
        child(columns);
        var footer = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.fixed(STATUS_HEIGHT));
        footer.child(status);
        child(footer);
        comboSubscription = owner.subscribe(this::refresh);
        slotSubscription = CombatSlotAccess.subscribe(this::refreshLearned);
        refreshLearned();
        refresh();
    }

    private UIComponent nameFrame() {
        // 原版输入框的底图是死黑的，浅色主题下扎眼：不用它的底图，外面套一层按主题画底和边的框；正在输入时边换强调色。
        var frame = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.fixed(ROW_HEIGHT));
        frame.padding(Insets.of(NAME_INSET));
        frame.surface((context, component) -> {
            int right = component.x() + component.width();
            int bottom = component.y() + component.height();
            String border = nameBox.isFocused() ? ThemeTokens.ACCENT : ThemeTokens.BORDER;
            context.fill(component.x(), component.y(), right, bottom, runtime.color(border));
            context.fill(component.x() + 1, component.y() + 1, right - 1, bottom - 1,
                    ARGB.opaque(runtime.color(ThemeTokens.PANEL)));
        });
        frame.mouseDown().subscribe((click, doubled) -> {
            // 点在框边的留白上也算点进输入框。
            var focus = frame.focusHandler();
            if (focus != null) {
                focus.focus(nameBox, UIComponent.FocusSource.MOUSE_CLICK);
            }
            return true;
        });
        return frame.child(nameBox);
    }

    private UIComponent actions() {
        // 中栏底下固定的四个操作，列表再长也在原地；设为左键连招字多，单独占一行。
        var rows = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
        rows.gap(GAP);
        var first = row();
        first.child(third("combo-new", "meridian_combo.ui.new", this::create));
        first.child(third("combo-rename", "meridian_combo.ui.rename", () -> change((book, limits) ->
                book.rename(selected, nameBox.getValue().strip()))));
        // 最后一个占剩下的宽度，按比例取整多出来的一两格不会顶出右边。
        var delete = third("combo-delete", "meridian_combo.ui.delete", () -> change((book, limits) ->
                book.delete(selected)));
        delete.horizontalSizing(Sizing.expand());
        first.child(delete);
        rows.child(first);
        rows.child(leftAction);
        return rows;
    }

    private PageButton third(String id, String key, Runnable action) {
        // 一行三个的操作按钮。
        var button = PageWidgets.button(runtime, Component.translatable(key), action).centered();
        button.horizontalSizing(Sizing.fill(THIRD));
        button.id(id);
        return button;
    }

    private void refresh() {
        // 连招池变了：选中的被删掉时改选第一条，再重排中栏和右栏。
        Optional<ComboBook> current = owner.book();
        if (current.isEmpty()) {
            combos.clearChildren();
            steps.clearChildren();
            keys.clearChildren();
            say(Component.translatable("message.meridian_combo.not_connected"), ThemeTokens.TEXT);
            return;
        }
        ComboBook book = current.get();
        if (book.find(selected).isEmpty()) {
            select(book, book.combos().stream().mapToInt(Combo::id).findFirst().orElse(ComboBook.NONE));
        }
        refreshCombos(book);
        refreshSteps(book);
        keys.clearChildren();
        keys.child(keyRow(book, 1));
        keys.child(keyRow(book, KEYS_PER_ROW + 1));
    }

    private void refreshLearned() {
        // 已学功法，守式不列；内容没变就不动。招式名也写在右栏，跟着重排。
        var next = CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                .filter(entry -> !entry.getGuard())
                .map(entry -> new Learned(entry.getId(), entry.getName(), ComboText.icon(entry.getId())))
                .toList();
        if (next.equals(shownLearned) && !learned.children().isEmpty()) {
            return;
        }
        shownLearned = next;
        learned.<FlowLayout>configure(list -> {
            list.clearChildren();
            for (Learned entry : next) {
                var button = PageWidgets.button(runtime, Component.literal(entry.name()), () -> append(entry.id()));
                button.icon(entry.icon());
                button.id("combo-learned-" + entry.id());
                list.child(button);
            }
            if (next.isEmpty()) {
                list.child(hint("meridian_combo.ui.no_learned"));
            }
        });
        owner.book().ifPresent(this::refreshSteps);
    }

    private void append(String techniqueId) {
        // 加到选中连招的最后。
        change((book, limits) -> book.insertStep(selected,
                book.find(selected).orElseThrow().steps().size() + 1, techniqueId, limits));
    }

    private void refreshCombos(ComboBook book) {
        // 标题写现有条数和上限；右端标出左键连招和绑着的数字键。整批换行，只排一次，滚动位置不动。
        combosTitle.text(count("meridian_combo.ui.combos", book.combos().size(), owner.limits().maxCombos()));
        combos.<FlowLayout>configure(list -> {
            list.clearChildren();
            book.combos().forEach(combo -> list.child(entry(book, combo)));
            if (book.combos().isEmpty()) {
                list.child(hint("message.meridian_combo.empty"));
            }
        });
        boolean left = selected != ComboBook.NONE && book.leftClick() == selected;
        String key = "meridian_combo.ui.left_click";
        int target = selected;
        if (left) {
            key = "meridian_combo.ui.left_click_clear";
            target = ComboBook.NONE;
        }
        int next = target;
        var button = third("combo-left", key, () -> change((now, limits) -> now.selectLeftClick(next)));
        button.horizontalSizing(Sizing.fill(FULL));
        leftAction.clearChildren();
        leftAction.child(button);
    }

    private PageButton entry(ComboBook book, Combo combo) {
        // 列表里的一条；点一下换成看它，名字框跟着换成它的名字。
        int id = combo.id();
        var button = PageWidgets.button(runtime, Component.literal(combo.name()), () -> {
            say(Component.empty(), ThemeTokens.TEXT);
            owner.book().ifPresent(now -> select(now, id));
            refresh();
        });
        button.selected(id == selected).tag(uses(book, id));
        button.id("combo-entry-" + id);
        return button;
    }

    private static Component uses(ComboBook book, int id) {
        // 「[左键] [3]」：这条连招现在由哪些键放出来。
        var parts = new ArrayList<String>();
        if (book.leftClick() == id) {
            parts.add(Component.translatable("message.meridian_combo.list_left").getString());
        }
        for (int key = 1; key <= CombatIds.SLOT_COUNT; key++) {
            if (book.key(key) == id) {
                parts.add("[" + ComboText.keyName(key) + "]");
            }
        }
        return Component.literal(String.join(" ", parts));
    }

    private void refreshSteps(ComboBook book) {
        // 选中连招的各式；标题写现有几式和上限。
        Optional<Combo> combo = book.find(selected);
        int size = combo.map(entry -> entry.steps().size()).orElse(0);
        stepsTitle.text(count("meridian_combo.ui.steps", size, owner.limits().maxSteps()));
        steps.<FlowLayout>configure(list -> {
            list.clearChildren();
            if (combo.isEmpty()) {
                list.child(hint("meridian_combo.ui.no_combo"));
            } else if (size == 0) {
                list.child(hint("meridian_combo.ui.empty_steps"));
            }
            for (int position = 1; position <= size; position++) {
                list.child(stepRow(position, size, combo.get().steps().get(position - 1)));
            }
        });
    }

    private UIComponent stepRow(int position, int size, String techniqueId) {
        // 「1. 式名」后面跟上移、下移和去掉；头尾没法再移的灰掉，三个按钮始终对齐。
        var row = row();
        row.gap(1);
        var name = PageWidgets.button(runtime, Component.literal(position + ". ").append(ComboText.step(techniqueId)),
                () -> { }).plain();
        name.icon(ComboText.icon(techniqueId));
        name.horizontalSizing(Sizing.expand());
        name.id("combo-step-" + position);
        row.child(name);
        row.child(small("combo-up-" + position, UP, position > 1,
                () -> change((book, limits) -> book.moveStep(selected, position, position - 1))));
        row.child(small("combo-down-" + position, DOWN, position < size,
                () -> change((book, limits) -> book.moveStep(selected, position, position + 1))));
        row.child(small("combo-remove-" + position, REMOVE, true,
                () -> change((book, limits) -> book.removeStep(selected, position))));
        return row;
    }

    private UIComponent keyRow(ComboBook book, int first) {
        // 五个数字键一行：绑着连招的底边有一条线，绑的是选中的那条就标成选中，悬停看是哪一条；点一下绑上，再点解开。
        // 最后一个占剩下的宽度，按比例取整多出来的一两格不会顶出右边。
        var row = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.content());
        for (int number = first; number < first + KEYS_PER_ROW && number <= CombatIds.SLOT_COUNT; number++) {
            int key = number;
            Optional<Combo> bound = book.find(book.key(key));
            var label = Component.literal(ComboText.keyName(key));
            var button = PageWidgets.button(runtime, label, () -> change((now, limits) -> {
                int next = selected;
                if (now.key(key) == selected) {
                    next = ComboBook.NONE;
                }
                now.bindKey(key, next);
            }));
            boolean mine = selected != ComboBook.NONE && book.key(key) == selected;
            String note = "meridian_combo.ui.key_bind";
            if (mine) {
                note = "meridian_combo.ui.key_clear";
            }
            var action = Component.translatable(note);
            button.centered().selected(mine).marked(bound.isPresent()).note(action);
            bound.ifPresent(combo -> button.note(Component.literal(combo.name()), action));
            button.horizontalSizing(Sizing.fill(KEY_PERCENT));
            if (number == first + KEYS_PER_ROW - 1) {
                button.horizontalSizing(Sizing.expand());
            }
            button.id("combo-key-" + key);
            row.child(button);
        }
        return row;
    }

    private void create() {
        // 名字框里改过名字就用它；没改（还是选中那条的名字）或空着时按编号起一个没用过的。新建后选中它。
        Optional<ComboBook> current = owner.book();
        if (current.isEmpty()) {
            return;
        }
        ComboBook book = current.get();
        String typed = nameBox.getValue().strip();
        boolean untouched = book.find(selected).map(combo -> combo.name().equals(typed)).orElse(false);
        String name = typed;
        if (typed.isEmpty() || untouched) {
            name = defaultName(book);
        }
        String chosen = name;
        int[] created = new int[1];
        var result = owner.edit((now, limits) -> created[0] = now.create(chosen, limits));
        if (result.status() != ComboClient.Result.Status.REJECTED) {
            owner.book().ifPresent(now -> select(now, created[0]));
            refresh();
            // 新的一条在最后，滚到看得见。
            comboScroll.scrollTo(BOTTOM);
        }
        report(result);
    }

    private static String defaultName(ComboBook book) {
        // 「连招 1」起，跳过已经用掉的。
        int number = 1;
        while (true) {
            String name = Component.translatable("meridian_combo.ui.default_name", number).getString();
            if (book.combos().stream().noneMatch(combo -> combo.name().equals(name))) {
                return name;
            }
            number++;
        }
    }

    private void change(ComboClient.Edit edit) {
        // 对选中连招的修改；一条都没有时提示先新建。
        if (selected == ComboBook.NONE) {
            say(Component.translatable("meridian_combo.ui.no_combo"), ThemeTokens.WARNING);
            return;
        }
        report(owner.edit(edit));
    }

    private void select(ComboBook book, int id) {
        // 选中一条，名字框显示它的名字。
        selected = id;
        nameBox.text(book.find(id).map(Combo::name).orElse(""));
    }

    private void report(ComboClient.Result result) {
        // 成功不写字；被拒写原因，只在本会话生效的也写清楚。
        String token = ThemeTokens.WARNING;
        if (result.status() == ComboClient.Result.Status.SAVED) {
            token = ThemeTokens.TEXT;
        }
        say(result.message(), token);
    }

    private void say(Component message, String token) {
        // 底部那一行。
        status.text(message);
        status.color(Color.ofArgb(runtime.color(token)));
    }

    private static Component count(String key, int size, int limit) {
        // 「连招列表 3/8」。
        return Component.translatable(key).append(" " + size + "/" + limit);
    }

    private LabelComponent hint(String key) {
        // 列表空着时的说明。
        return PageWidgets.label(runtime, Component.translatable(key), ThemeTokens.MUTED_TEXT);
    }

    private static FlowLayout list() {
        // 一栏里的行，右边给滚动条留空。
        var list = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.content());
        list.padding(Insets.right(SCROLLBAR));
        return list;
    }

    private static FlowLayout row() {
        // 一行按钮。
        var row = UIContainers.horizontalFlow(Sizing.fill(FULL), Sizing.content());
        row.gap(GAP);
        return row;
    }

    private static FlowLayout column(int percent, UIComponent title, UIComponent list) {
        // 一栏：标题，下面的列表占满剩下的高度；列表自己收成整行，零头留在它下面。
        var column = UIContainers.verticalFlow(Sizing.fill(percent), Sizing.fill(FULL));
        column.gap(GAP);
        column.child(title);
        var space = UIContainers.verticalFlow(Sizing.fill(FULL), Sizing.expand());
        space.child(list);
        column.child(space);
        return column;
    }

    private PageButton small(String id, String symbol, boolean enabled, Runnable action) {
        // 行尾的小方按钮。
        var button = PageWidgets.button(runtime, Component.literal(symbol), action).centered().enabled(enabled);
        button.horizontalSizing(Sizing.fixed(SMALL_BUTTON));
        button.id(id);
        return button;
    }

    @Override
    public UIComponent component() {
        // 整页就是这个组件。
        return this;
    }

    @Override
    public void close() {
        // 切页或关窗释放两个订阅。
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
