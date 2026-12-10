package dev.kizuna.meridian.combo.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.meridian.combat.core.CombatInput;
import dev.kizuna.meridian.combat.core.PressTickets;
import dev.kizuna.meridian.combat.fabric.client.CombatClient;
import dev.kizuna.meridian.combat.fabric.client.CombatHudAddons;
import dev.kizuna.meridian.combat.fabric.client.CombatLeftClick;
import dev.kizuna.meridian.combat.fabric.client.CombatPresses;
import dev.kizuna.meridian.combat.fabric.client.CombatProfileAccess;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotKeys;
import dev.kizuna.meridian.combat.fabric.client.CombatStanceEvents;
import dev.kizuna.meridian.combo.Combo;
import dev.kizuna.meridian.combo.ComboBook;
import dev.kizuna.meridian.combo.ComboFile;
import dev.kizuna.meridian.combo.ComboLimits;
import dev.kizuna.meridian.combo.ComboProfiles;
import dev.kizuna.meridian.combo.ComboRejection;
import dev.kizuna.meridian.combo.ComboRunner;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 连招的客户端入口：左键连招开关、数字键绑连招、执行状态机、HUD 进度和本地文件。连招只是替玩家按键，
 * 每一式都经战斗界面的普通施放请求，能不能出、耗多少全由服务端裁定。所有方法都在客户端线程。
 */
public final class ComboClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_combo");
    /** 一个游戏 tick 折合的毫秒数，连招计时按游戏时间走。 */
    private static final long MILLIS_PER_TICK = 50;
    private static ComboClient instance;
    private final ComboFile file = new ComboFile(FabricLoader.getInstance().getConfigDir()
            .resolve("kizuna-meridian-combo.json"));
    private final List<Runnable> listeners = new ArrayList<>();
    private ComboProfiles profiles;
    private ComboRunner runner;
    private KeyMapping toggleKey;
    private CombatLeftClick.Claim claim;
    private CombatLeftClick.Scope lastScope = CombatLeftClick.Scope.INACTIVE;
    private String pendingWarning = "";
    private long gameTicks;

    @Override
    public void onInitializeClient() {
        // 读文件、登记按键和战斗界面的各个口子；文件损坏时本会话用空池，原件保留。
        load();
        runner = new ComboRunner(new Presses(), profiles.limits());
        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meridian_combo.toggle",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CombatClient.keyCategory()));
        CombatSlotKeys.observe(this::slotPressed);
        CombatSlotKeys.intercept(this::slotKey);
        CombatPresses.listen(this::pressResult);
        CombatProfileAccess.subscribe(this::profileChanged);
        CombatStanceEvents.CHANGED.register(this::stanceChanged);
        CombatHudAddons.statusLine(() -> ComboHud.status(this));
        CombatHudAddons.slotOverlay(new ComboHud.KeyOverlay(this));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                ComboCommands.register(dispatcher, this));
        instance = this;
    }

    static ComboClient instance() {
        // 编辑页和命令经它找到入口；初始化前为空。
        return instance;
    }

    private void load() {
        // 损坏或版本不认识：原件保留，本会话空池，进世界后提示一次。
        try {
            profiles = file.load();
        } catch (IOException failure) {
            profiles = new ComboProfiles(ComboLimits.DEFAULT);
            pendingWarning = Component.translatable("message.meridian_combo.file_protected").getString();
            LOGGER.warn("连招配置无法读取", failure);
        }
    }

    Optional<ComboBook> book() {
        // 当前世界的连招池；没进世界时为空。
        return profiles.book();
    }

    ComboLimits limits() {
        // 编辑和执行共用一份上限。
        return profiles.limits();
    }

    ComboRunner runner() {
        // HUD 读进度。
        return runner;
    }

    boolean leftClickOn() {
        // 左键连招开关是否开着（并且还占着左键）。
        return claim != null && claim.active();
    }

    AutoCloseable subscribe(Runnable listener) {
        // 编辑页订阅池子变化，关窗时释放。
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    Result edit(Edit edit) {
        // 命令和编辑页的所有修改都从这里过：先改内存再写盘，写不进去时说明只在本会话生效。
        Optional<ComboBook> book = profiles.book();
        if (book.isEmpty()) {
            return Result.rejected(Component.translatable("message.meridian_combo.not_connected"));
        }
        try {
            edit.apply(book.get(), profiles.limits());
        } catch (ComboRejection rejection) {
            return Result.rejected(Component.translatable(rejection.reason().key(), rejection.limit()));
        } catch (IllegalArgumentException failure) {
            return Result.rejected(Component.literal(failure.getMessage()));
        }
        runner.stop();
        List.copyOf(listeners).forEach(Runnable::run);
        return save();
    }

    private Result save() {
        // 原件受保护或写盘失败时如实说明。
        if (!file.writable()) {
            return Result.sessionOnly(Component.translatable("message.meridian_combo.session_only"));
        }
        try {
            file.save(profiles);
            return Result.saved();
        } catch (IOException failure) {
            LOGGER.warn("连招配置保存失败", failure);
            return Result.sessionOnly(Component.translatable("message.meridian_combo.save_failed"));
        }
    }

    private void tick(Minecraft client) {
        // 开关键在架势内外都能按；状态机每 tick 推一次，提示走动作栏。暂停时游戏时钟不走。
        if (!client.isPaused()) {
            gameTicks++;
        }
        while (toggleKey.consumeClick()) {
            toggle(client);
        }
        runner.tick(nowMillis());
        runner.takeNotice().ifPresent(notice -> actionbar(client, switch (notice) {
            case STOPPED_AFTER_FAILURES -> Component.translatable("message.meridian_combo.stopped");
            case NOTHING_USABLE -> Component.translatable("message.meridian_combo.nothing_usable");
        }));
        if (!pendingWarning.isEmpty() && client.player != null) {
            actionbar(client, Component.literal(pendingWarning));
            pendingWarning = "";
        }
    }

    private void toggle(Minecraft client) {
        // 打开就占用左键（自动攻击若开着会被顶掉）；关掉就归还左键并停下序列。
        if (leftClickOn()) {
            releaseLeftClick();
            actionbar(client, Component.translatable("message.meridian_combo.left_off"));
            return;
        }
        claim = CombatLeftClick.claim(new LeftClickOwner());
        lastScope = CombatLeftClick.Scope.INACTIVE;
        actionbar(client, Component.translatable("message.meridian_combo.left_on"));
    }

    private void releaseLeftClick() {
        // 归还左键，停下左键序列。
        if (claim != null) {
            claim.close();
            claim = null;
        }
        runner.stop();
    }

    private CombatSlotKeys.Decision slotKey(int number) {
        // 这个数字键绑了连招就由连招接管：按一下把整条跑一遍，正在跑同一条时再按 = 停。
        Optional<Combo> combo = book().flatMap(book -> book.find(book.key(number)));
        if (combo.isEmpty()) {
            return CombatSlotKeys.Decision.PASS;
        }
        runner.trigger(combo.get(), nowMillis());
        return CombatSlotKeys.Decision.TAKEN;
    }

    private void slotPressed(int number) {
        // 手按普通槽（没绑连招的数字键）打断正在跑的序列。
        boolean comboKey = book().map(book -> book.key(number) != ComboBook.NONE).orElse(false);
        if (!comboKey) {
            runner.interrupt();
        }
    }

    private void pressResult(PressTickets.Result result) {
        // 战斗界面的回执：起手算出了，被拒或超时算没出来。
        var outcome = ComboRunner.Outcome.FAILED;
        if (result.outcome() == PressTickets.Outcome.STARTED) {
            outcome = ComboRunner.Outcome.STARTED;
        }
        runner.result(result.ticket(), outcome, nowMillis());
    }

    private void profileChanged() {
        // 进世界换到同名分档（新档复制上一档）并写盘；断线停下序列、关掉开关。
        runner.stop();
        Optional<String> key = CombatProfileAccess.current();
        if (key.isEmpty()) {
            releaseLeftClick();
            return;
        }
        profiles.enter(key.get(), Instant.now());
        runner.limits(profiles.limits());
        save();
        List.copyOf(listeners).forEach(Runnable::run);
    }

    private void stanceChanged(CombatInput.State state) {
        // 退出架势（主动、死亡、旁观、断线）停下序列，下次从第一式起。
        if (state == CombatInput.State.OUTSIDE) {
            runner.stop();
        }
    }

    private long nowMillis() {
        // 按游戏 tick 折算的时钟：卡顿、截图拖慢时不会提前回第一式，和服务端放式的节奏一致。
        return gameTicks * MILLIS_PER_TICK;
    }

    static void actionbar(Minecraft client, Component message) {
        // 操作反馈用动作栏，和战斗界面一致。
        if (client.player != null) {
            client.player.sendOverlayMessage(message);
        }
    }

    /** 一次修改：校验失败抛 IllegalArgumentException。 */
    @FunctionalInterface
    interface Edit {
        void apply(ComboBook book, ComboLimits limits);
    }

    /** 修改结果：存上了、只在本会话生效、被拒（附原因）。 */
    record Result(Status status, Component message) {
        enum Status { SAVED, SESSION_ONLY, REJECTED }

        static Result saved() {
            return new Result(Status.SAVED, Component.empty());
        }

        static Result sessionOnly(Component message) {
            return new Result(Status.SESSION_ONLY, message);
        }

        static Result rejected(Component message) {
            return new Result(Status.REJECTED, message);
        }
    }

    /** 左键占用者：架势内按左键出左键连招。 */
    private final class LeftClickOwner implements CombatLeftClick.Owner {
        @Override
        public void tick(CombatLeftClick.Input input) {
            // 离开架势或开了界面：停下；回到架势内才接着读左键。
            var client = Minecraft.getInstance();
            if (input.scope() == CombatLeftClick.Scope.INACTIVE) {
                if (lastScope == CombatLeftClick.Scope.ACTIVE) {
                    runner.stop();
                }
                lastScope = input.scope();
                return;
            }
            lastScope = input.scope();
            Optional<Combo> combo = book().flatMap(book -> book.find(book.leftClick()));
            if (combo.isEmpty()) {
                if (input.clicks() > 0) {
                    actionbar(client, Component.translatable("message.meridian_combo.no_left_combo"));
                }
                return;
            }
            var held = ComboRunner.Hold.UP;
            if (input.held() == CombatLeftClick.Held.DOWN) {
                held = ComboRunner.Hold.DOWN;
            }
            runner.leftClick(combo.get(), input.clicks(), held, nowMillis());
        }

        @Override
        public void revoked() {
            // 被自动攻击顶掉：开关跟着关，提示玩家。
            claim = null;
            runner.stop();
            actionbar(Minecraft.getInstance(), Component.translatable("message.meridian_combo.left_taken"));
        }
    }

    /** 状态机发包、问状态的一端，全部转给战斗界面。 */
    private static final class Presses implements ComboRunner.Port {
        @Override
        public long press(String techniqueId) {
            return CombatPresses.press(techniqueId).ticket();
        }

        @Override
        public boolean occupied() {
            // 战斗界面的施放显示副本：正在放的一式还没到收招段。
            return CombatPresses.occupied();
        }

        @Override
        public boolean busy(String techniqueId) {
            return CombatPresses.busy(techniqueId);
        }

        @Override
        public boolean usable(String techniqueId) {
            // 已学列表里有、而且不是守式。
            return CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                    .anyMatch(entry -> entry.getId().equals(techniqueId) && !entry.getGuard());
        }
    }
}
