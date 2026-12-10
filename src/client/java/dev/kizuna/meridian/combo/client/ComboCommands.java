package dev.kizuna.meridian.combo.client;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.kizuna.meridian.combat.core.CombatIds;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/**
 * {@code /combo} 客户端命令：连招只存在本地文件里，服务端不知道，所以命令在客户端解析，编号、式、数字键都能补全。
 * 不注册 {@code /meridian} 根，免得挡住服务端的同名命令。
 */
final class ComboCommands {
    private static final String COMBO = "combo";
    private static final String NAME = "name";
    private static final String TECHNIQUE = "technique";
    private static final String POSITION = "position";
    private static final String FROM = "from";
    private static final String TO = "to";
    private static final String KEY = "key";

    private ComboCommands() {
        // 只有注册入口。
    }

    static void register(CommandDispatcher<FabricClientCommandSource> dispatcher, ComboClient owner) {
        // 子命令都用固定 literal，参数全部可补全。
        dispatcher.register(literal("combo")
                .then(literal("list").executes(context -> list(context, owner)))
                .then(literal("new").then(argument(NAME, StringArgumentType.greedyString())
                        .executes(context -> run(context, owner, (book, limits) ->
                                book.create(StringArgumentType.getString(context, NAME), limits)))))
                .then(literal("rename").then(combo(owner).then(argument(NAME, StringArgumentType.greedyString())
                        .executes(context -> run(context, owner, (book, limits) ->
                                book.rename(id(context), StringArgumentType.getString(context, NAME)))))))
                .then(literal("delete").then(combo(owner)
                        .executes(context -> run(context, owner, (book, limits) -> book.delete(id(context))))))
                .then(literal("add").then(combo(owner).then(technique()
                        .executes(context -> run(context, owner, (book, limits) -> book.insertStep(id(context),
                                stepCount(book, id(context)) + 1, techniqueId(context), limits))))))
                .then(literal("insert").then(combo(owner).then(position(owner, POSITION).then(technique()
                        .executes(context -> run(context, owner, (book, limits) -> book.insertStep(id(context),
                                IntegerArgumentType.getInteger(context, POSITION), techniqueId(context), limits)))))))
                .then(literal("remove").then(combo(owner).then(position(owner, POSITION)
                        .executes(context -> run(context, owner, (book, limits) -> book.removeStep(id(context),
                                IntegerArgumentType.getInteger(context, POSITION)))))))
                .then(literal("move").then(combo(owner).then(position(owner, FROM).then(position(owner, TO)
                        .executes(context -> run(context, owner, (book, limits) -> book.moveStep(id(context),
                                IntegerArgumentType.getInteger(context, FROM),
                                IntegerArgumentType.getInteger(context, TO))))))))
                .then(literal("key")
                        .then(literal("set").then(key().then(combo(owner)
                                .executes(context -> run(context, owner, (book, limits) ->
                                        book.bindKey(IntegerArgumentType.getInteger(context, KEY), id(context)))))))
                        .then(literal("clear").then(key()
                                .executes(context -> run(context, owner, (book, limits) -> book.bindKey(
                                        IntegerArgumentType.getInteger(context, KEY), ComboBook.NONE))))))
                .then(literal("left")
                        .then(literal("set").then(combo(owner)
                                .executes(context -> run(context, owner, (book, limits) ->
                                        book.selectLeftClick(id(context))))))
                        .then(literal("clear")
                                .executes(context -> run(context, owner, (book, limits) ->
                                        book.selectLeftClick(ComboBook.NONE))))));
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, Integer> combo(ComboClient owner) {
        // 连招编号，补全当前分档里的编号，悬停显示名字。
        SuggestionProvider<FabricClientCommandSource> suggestions = (context, builder) -> {
            owner.book().ifPresent(book -> book.combos().forEach(combo -> {
                String text = Integer.toString(combo.id());
                if (text.startsWith(builder.getRemaining())) {
                    builder.suggest(combo.id(), Component.literal(combo.name()));
                }
            }));
            return builder.buildFuture();
        };
        return argument(COMBO, IntegerArgumentType.integer(1)).suggests(suggestions);
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, String> technique() {
        // 式的完整 ID 放在最后，用余串接收命名空间冒号；补全取服务端最近一次推来的已学列表，守式不列。
        SuggestionProvider<FabricClientCommandSource> suggestions = (context, builder) -> {
            CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                    .filter(entry -> !entry.getGuard())
                    .filter(entry -> entry.getId().startsWith(builder.getRemaining()))
                    .forEach(entry -> builder.suggest(entry.getId(), Component.literal(entry.getName())));
            return builder.buildFuture();
        };
        return argument(TECHNIQUE, StringArgumentType.greedyString()).suggests(suggestions);
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, Integer> position(ComboClient owner,
                                                                                        String name) {
        // 第几式，补全这条连招现有的位置（插入时多一个「接在最后」）。
        SuggestionProvider<FabricClientCommandSource> suggestions = (context, builder) -> {
            int id = IntegerArgumentType.getInteger(context, COMBO);
            int count = owner.book().flatMap(book -> book.find(id)).map(combo -> combo.steps().size()).orElse(0);
            for (int position = 1; position <= count + 1; position++) {
                if (Integer.toString(position).startsWith(builder.getRemaining())) {
                    builder.suggest(position);
                }
            }
            return builder.buildFuture();
        };
        return argument(name, IntegerArgumentType.integer(1)).suggests(suggestions);
    }

    private static RequiredArgumentBuilder<FabricClientCommandSource, Integer> key() {
        // 数字键 1–10，10 是 0 键，和十槽编号一致。
        SuggestionProvider<FabricClientCommandSource> suggestions = (context, builder) -> {
            for (int number = 1; number <= CombatIds.SLOT_COUNT; number++) {
                if (Integer.toString(number).startsWith(builder.getRemaining())) {
                    builder.suggest(number);
                }
            }
            return builder.buildFuture();
        };
        return argument(KEY, IntegerArgumentType.integer(1, CombatIds.SLOT_COUNT)).suggests(suggestions);
    }

    private static int id(CommandContext<FabricClientCommandSource> context) {
        // 连招编号参数。
        return IntegerArgumentType.getInteger(context, COMBO);
    }

    private static String techniqueId(CommandContext<FabricClientCommandSource> context) {
        // 式 ID 参数去掉首尾空白。
        return StringArgumentType.getString(context, TECHNIQUE).strip();
    }

    private static int stepCount(ComboBook book, int id) {
        // 追加用：这条连招现在几式；编号不存在时由后续校验报错。
        return book.find(id).map(combo -> combo.steps().size()).orElse(0);
    }

    private static int run(CommandContext<FabricClientCommandSource> context, ComboClient owner,
                           ComboClient.Edit edit) {
        // 改动结果写回聊天区：成功、只在本会话生效或失败原因。
        ComboClient.Result result = owner.edit(edit);
        var source = context.getSource();
        switch (result.status()) {
            case SAVED -> source.sendFeedback(Component.translatable("message.meridian_combo.saved"));
            case SESSION_ONLY -> source.sendFeedback(Component.literal(result.message()));
            case REJECTED -> source.sendError(Component.literal(result.message()));
        }
        if (result.status() == ComboClient.Result.Status.REJECTED) {
            return 0;
        }
        return 1;
    }

    private static int list(CommandContext<FabricClientCommandSource> context, ComboClient owner) {
        // 聊天区逐条列出：编号、名字、各式（失效的标出）、绑的数字键、是不是左键连招。
        var source = context.getSource();
        var book = owner.book();
        if (book.isEmpty()) {
            source.sendError(Component.translatable("message.meridian_combo.not_connected"));
            return 0;
        }
        if (book.get().combos().isEmpty()) {
            source.sendFeedback(Component.translatable("message.meridian_combo.empty"));
            return 1;
        }
        for (Combo combo : book.get().combos()) {
            source.sendFeedback(ComboText.line(combo, book.get()));
        }
        return 1;
    }
}
