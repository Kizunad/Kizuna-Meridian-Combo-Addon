package dev.kizuna.meridian.combo.client.mixin;

import dev.kizuna.meridian.combo.client.ComboClientTest;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 测试录像用的侧前方机位：人物和面前的目标都在画面里，看得清出拳。只在客户端测试里装。 */
@Mixin(Camera.class)
abstract class ComboRecordingCamera {
    /** 机位偏离人物正前方的角度（度），斜着看能同时看到正脸和出拳方向。 */
    private static final float SIDE_ANGLE = 70;
    private static final float HALF_TURN = 180;
    /** 取景中心在人物正前方多远，大致是人物和贴身目标的中点。 */
    private static final double FOCUS_AHEAD = 0.9;
    private static final double FOCUS_HEIGHT = 1.0;
    private static final double DISTANCE = 4.2;
    private static final double LIFT = 0.9;

    @Shadow private boolean detached;
    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPosition(Vec3 position);

    @Inject(method = "alignWithEntity", at = @At("HEAD"), cancellable = true)
    private void recordFromSide(CallbackInfo callback) {
        // 录像期间换成固定的侧前方机位；人物模型、动作都照常来自本地玩家，只改相机位置。
        var player = Minecraft.getInstance().player;
        if (!ComboClientTest.recording() || player == null) {
            return;
        }
        float yaw = player.getYRot();
        Vec3 focus = player.position()
                .add(Vec3.directionFromRotation(0, yaw).scale(FOCUS_AHEAD))
                .add(0, FOCUS_HEIGHT, 0);
        Vec3 eye = focus.add(Vec3.directionFromRotation(0, yaw + SIDE_ANGLE).scale(DISTANCE)).add(0, LIFT, 0);
        float pitch = (float) Math.toDegrees(Math.atan2(LIFT, DISTANCE));
        setRotation(yaw + SIDE_ANGLE + HALF_TURN, pitch);
        setPosition(eye);
        detached = true;
        callback.cancel();
    }
}
