package dev.kizuna.meridian.combo.client;

import static org.apache.commons.lang3.Validate.isTrue;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.meridian.combat.core.CombatInput;
import dev.kizuna.meridian.combat.fabric.client.CombatPresses;
import dev.kizuna.meridian.combat.fabric.client.CombatSlotAccess;
import dev.kizuna.meridian.combat.fabric.client.CombatStanceEvents;
import dev.kizuna.meridian.human.fabric.HumanDebugHost;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.DebugQi;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.DebugQiMode;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.FailureCode;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.fabric.client.TechniqueCastStatusClient;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.CastStatus;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.TechniqueFailure;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.GameType;
import org.lwjgl.glfw.GLFW;

/**
 * 真客户端验收连招：所有操作从 GLFW 回调进来（按 R 进架势、按 K 开左键连招、点和按住左键、按数字键 3）。
 * 断言看的是服务端确认起手后下发给本人的施放状态：左键一下出一式、按住接着出、数字键一按出完整条。
 * 过程按每两 tick 截一张图，供拼审片 mp4。目标用尸壳：僵尸正午会着火，火焰把整个画面挡住。
 */
public final class ComboClientTest implements FabricClientGameTest {
    private static final String CRUSHING = "meridian_villager:crushing_fist";
    private static final String INCH = "meridian_villager:inch_power";
    private static final int COMBO_KEY = 3;
    private static final double STAND_Y = 65;
    private static final double TARGET_DISTANCE = 1.8;
    private static final int SETTLE_TICKS = 10;
    private static final int FRAME_TICKS = 2;
    /** 每一式能接下一式后再多拍一会儿收势；要短于两秒的空闲重置，免得第二下回到第一式。 */
    private static final int FOLLOW_TICKS = 16;
    /** 一式从起手到收势最长四秒，再留余量。 */
    private static final int STEP_TICKS = 120;
    /** 等两拳的冷却都过去（寸劲冷却四秒）。 */
    private static final int COOLDOWN_TICKS = 110;
    private static final int TRIGGER_TICKS = 260;
    /** 出手前拍几 tick 站定的样子。 */
    private static final int LEAD_IN_TICKS = 6;
    /**
     * 按住段临时把攻击键改绑到这个键盘键：战斗界面判断按住要查真实按键状态，测试框架只替键盘查询作答，
     * 鼠标查询直通 GLFW，模拟的按住鼠标读不到。真机鼠标走同一段判断，不受影响。
     */
    private static final int HOLD_STAND_IN_KEY = GLFW.GLFW_KEY_KP_5;
    private static final int FULL_FOOD = 20;
    /** 施放状态在客户端线程记，测试线程读，用同步列表。 */
    private final List<String> started = Collections.synchronizedList(new ArrayList<>());
    private final List<String> rejected = Collections.synchronizedList(new ArrayList<>());
    private CombatInput.State stance = CombatInput.State.OUTSIDE;
    private int frame;
    /** 布置完场景后置位，测试用机位 mixin 据此换成侧前方机位。 */
    private static volatile boolean recording;

    @Override
    public void runTest(ClientGameTestContext context) {
        // 一个世界里依次验收左键点按、按住和数字键整条。
        TechniqueCastStatusClient.addListener(new Recorder());
        CombatStanceEvents.CHANGED.register(state -> stance = state);
        try (var world = context.worldBuilder().create()) {
            prepare(context, world);
            buildCombo(context);
            enterStance(context);
            leftClickSteps(context);
            holdContinues(context);
            triggerWholeCombo(context);
        } finally {
            recording = false;
        }
    }

    private void prepare(ClientGameTestContext context, TestSingleplayerContext world) {
        // 平地、正午、满饱食；开脉补元后学两拳；正前方放一只不动的尸壳。
        world.getConnection().waitForChunksRender();
        var server = world.getServer();
        server.runCommand("fill -8 64 -8 8 70 8 air");
        server.runCommand("fill -8 63 -8 8 63 8 stone");
        server.runCommand("time set noon");
        server.runCommand("weather clear");
        server.runCommand("gamerule spawn_mobs false");
        server.runCommand("meridian opening complete @a all");
        server.runOnServer(ComboClientTest::trainAndStage);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        context.getInput().lookAt(0, 0);
        context.waitFor(client -> knows(CRUSHING) && knows(INCH));
        context.waitTicks(SETTLE_TICKS);
    }

    private static void trainAndStage(MinecraftServer server) {
        // 服务端：补满真元、学会两拳、放好尸壳。
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(0.5, STAND_Y, 0.5);
        player.setYRot(0);
        player.getFoodData().setFoodLevel(FULL_FOOD);
        var fill = DebugQi.newBuilder().setMode(DebugQiMode.FILL_LUMENS).build();
        isTrue(HumanDebugHost.debugQi(player, fill) == FailureCode.FAILURE_CODE_UNSPECIFIED, "补真元失败");
        TechniqueFabric.service().learn(player.getUUID(), CRUSHING);
        TechniqueFabric.service().learn(player.getUUID(), INCH);
        Husk husk = EntityTypes.HUSK.create(player.level(), EntitySpawnReason.COMMAND);
        husk.snapTo(0.5, STAND_Y, 0.5 + TARGET_DISTANCE, 180, 0);
        husk.setNoAi(true /* aiDisabled */);
        husk.setPersistenceRequired();
        player.level().addFreshEntity(husk);
    }

    private static boolean knows(String technique) {
        // 战斗界面收到的已学列表里有这一式。
        return CombatSlotAccess.snapshot().known().getTechniquesList().stream()
                .anyMatch(entry -> entry.getId().equals(technique));
    }

    private static void buildCombo(ClientGameTestContext context) {
        // 用客户端 /combo 命令建一条「碎石接寸劲」，设为左键连招并绑到 3 键。
        for (String command : List.of("combo new 碎石寸劲", "combo add 1 " + CRUSHING, "combo add 1 " + INCH,
                "combo left set 1", "combo key set " + COMBO_KEY + " 1")) {
            context.runOnClient(client -> client.player.connection.sendCommand(command));
            context.waitTick();
        }
        context.runOnClient(client -> {
            var book = ComboClient.instance().book().orElseThrow();
            var combo = book.find(book.leftClick()).orElseThrow(() -> new AssertionError("左键连招没设上"));
            isTrue(combo.steps().equals(List.of(CRUSHING, INCH)), "连招步骤不对：" + combo);
            isTrue(book.key(COMBO_KEY) == combo.id(), "3 键没绑上连招");
        });
        tidyScreen(context);
    }

    public static boolean recording() {
        // 给测试机位 mixin 读：场景布置好以后才换机位。
        return recording;
    }

    private static void tidyScreen(ClientGameTestContext context) {
        // 清掉开脉进度弹窗、入门提示和「连招已保存」，免得挡住画面里的战斗条。
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false /* clearSentHistory */);
            client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            client.gui.toastManager().clear();
        });
        recording = true;
    }

    private void enterStance(ClientGameTestContext context) {
        // 按 R 进架势，按 K 开左键连招。
        context.getInput().pressKey(GLFW.GLFW_KEY_R);
        context.waitFor(client -> stance == CombatInput.State.ACTIVE);
        context.getInput().pressKey(GLFW.GLFW_KEY_K);
        context.waitFor(client -> ComboClient.instance().leftClickOn());
        tidyScreen(context);
        film(context, "left", SETTLE_TICKS, client -> false);
    }

    private void leftClickSteps(ClientGameTestContext context) {
        // 左键一下出第一式；这一式走完后再点一下出第二式，不多出。
        started.clear();
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        film(context, "left", STEP_TICKS, client -> started.size() == 1);
        isTrue(started.equals(List.of(CRUSHING)), "左键第一下应出碎石拳：" + started + " 拒绝：" + rejected);
        film(context, "left", STEP_TICKS, client -> idle());
        film(context, "left", FOLLOW_TICKS, client -> false);
        context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
        film(context, "left", STEP_TICKS, client -> started.size() == 2);
        isTrue(started.equals(List.of(CRUSHING, INCH)), "左键第二下应出寸劲：" + started + " 拒绝：" + rejected);
        film(context, "left", STEP_TICKS, client -> idle());
        film(context, "left", FOLLOW_TICKS, client -> false);
    }

    private void holdContinues(ClientGameTestContext context) {
        // 等冷却过去（不拍），按住左键不放：第一式收招后不用再点就接着出第二式，两式都起手后才松开。
        waitCooldowns(context, "hold");
        started.clear();
        bindAttack(context, InputConstants.Type.KEYSYM.getOrCreate(HOLD_STAND_IN_KEY));
        context.getInput().holdKey(options -> options.keyAttack);
        film(context, "hold", STEP_TICKS * 2, client -> started.size() == 2);
        context.getInput().releaseKey(options -> options.keyAttack);
        bindAttack(context, InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT));
        isTrue(started.equals(List.of(CRUSHING, INCH)), "按住左键应一式接一式：" + started + " 拒绝：" + rejected);
        film(context, "hold", STEP_TICKS, client -> idle());
        film(context, "hold", FOLLOW_TICKS, client -> false);
    }

    private static void bindAttack(ClientGameTestContext context, InputConstants.Key key) {
        // 改攻击键绑定并刷新按键表，和玩家在控制设置里改键一样。
        context.runOnClient(client -> {
            client.options.keyAttack.setKey(key);
            KeyMapping.resetMapping();
        });
    }

    private void triggerWholeCombo(ClientGameTestContext context) {
        // 关掉左键连招、等冷却，再按一下 3：一键出完整条，中间不再有任何输入。
        context.getInput().pressKey(GLFW.GLFW_KEY_K);
        context.waitFor(client -> !ComboClient.instance().leftClickOn());
        waitCooldowns(context, "trigger");
        started.clear();
        context.getInput().pressKey(GLFW.GLFW_KEY_3);
        film(context, "trigger", TRIGGER_TICKS, client -> started.size() == 2);
        isTrue(started.equals(List.of(CRUSHING, INCH)), "数字键一按应出完整条：" + started + " 拒绝：" + rejected);
        film(context, "trigger", STEP_TICKS, client -> idle());
    }

    private void waitCooldowns(ClientGameTestContext context, String scene) {
        // 冷却期间人站着不动，不拍；只在出手前拍一小段站定，片子里看得到起手前后。
        context.waitTicks(COOLDOWN_TICKS);
        film(context, scene, LEAD_IN_TICKS, client -> false);
    }

    private static boolean idle() {
        // 本人放的这一式已经到了收招段，可以接下一式。
        return !CombatPresses.occupied();
    }

    private void film(ClientGameTestContext context, String scene, int maxTicks, Predicate<Minecraft> done) {
        // 每两 tick 截一张，直到条件成立或到时；到时不算失败，断言由调用方做。
        for (int waited = 0; waited < maxTicks; waited += FRAME_TICKS) {
            if (context.computeOnClient(done::test)) {
                return;
            }
            context.waitTicks(FRAME_TICKS);
            context.runOnClient(client -> client.gui.toastManager().clear());
            String name = String.format("combo-%s-%05d", scene, frame++);
            context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
        }
    }

    /** 记下服务端确认起手的式和没放出来的式。 */
    private final class Recorder implements TechniqueCastStatusClient.Listener {
        @Override
        public void started(CastStatus status) {
            // 按起手顺序记。
            started.add(status.getTechniqueId());
        }

        @Override
        public void rejected(String technique, TechniqueFailure failure) {
            // 失败原因写进断言信息。
            rejected.add(technique + ":" + failure);
        }
    }
}
