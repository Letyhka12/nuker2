package com.spinnuker;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

public class SpinNuker implements ClientModInitializer {
    /** Скорость вращения, градусов за тик: 26 = оборот примерно за 0,7 с. */
    private static final float TURN_SPEED = 26f;
    /** true: не копать блоки ниже ног, чтобы не провалиться. */
    private static final boolean KEEP_FLOOR = true;
    /** Сколько мгновенных блоков (снег хорошей лопатой) ломать максимум за тик. */
    private static final int MAX_PER_TICK = 3;

    public static float serverYaw;
    public static float serverPitch;

    private static boolean enabled;
    private static boolean snowOnly = false;
    private static Target target;
    private static boolean breaking;
    private static long tick;
    private static final Map<BlockPos, Long> cooldown = new HashMap<>();

    private record Target(BlockPos pos, Direction side, float yaw, float pitch) {}

    public static boolean isRotating() { return enabled; }
    public static boolean isBreaking() { return enabled && breaking; }

    @Override
    public void onInitializeClient() {
        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("spinnuker", "main"));
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.spinnuker.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, category));
        KeyBinding mode = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.spinnuker.mode", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, category));

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            while (toggle.wasPressed()) {
                enabled = !enabled;
                stop(client);
                if (client.player != null) {
                    serverYaw = client.player.getYaw();
                    serverPitch = client.player.getPitch();
                    say(client, enabled ? "Нюкер v3 ВКЛ (по кругу)" : "Нюкер ВЫКЛ");
                }
            }
            while (mode.wasPressed()) {
                snowOnly = !snowOnly;
                stop(client);
                say(client, snowOnly ? "Копаю только снег" : "Копаю всё");
            }
            tick(client);
        });

        // поворот модели, чтобы было видно у себя по F5 (камера не двигается)
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (enabled && client.player != null && client.currentScreen == null) {
                client.player.setHeadYaw(serverYaw);
                client.player.setBodyYaw(serverYaw);
            }
        });
    }

    private static void say(MinecraftClient client, String message) {
        if (client.player != null) client.player.sendMessage(Text.literal(message), true);
    }

    private static void stop(MinecraftClient client) {
        if (breaking && client.interactionManager != null) client.interactionManager.cancelBlockBreaking();
        breaking = false;
        target = null;
    }

    private static void tick(MinecraftClient client) {
        tick++;
        ClientPlayerEntity player = client.player;
        if (!enabled) return;
        if (player == null || client.world == null || client.interactionManager == null) {
            enabled = false;
            stop(client);
            return;
        }
        if (client.currentScreen != null) {
            stop(client);
            return;
        }
        cooldown.values().removeIf(until -> until < tick);

        // Вращение: всегда в одну сторону и без остановок
        serverYaw = MathHelper.wrapDegrees(serverYaw + TURN_SPEED);
        float pitch = 25f * MathHelper.sin(tick * 0.35f);

        if (target != null) {
            // долгий блок: докапываем его, не прекращая крутиться
            Target updated = aim(client, target.pos());
            if (updated == null) {
                stop(client);
            } else {
                target = updated;
                if (client.interactionManager.updateBlockBreakingProgress(target.pos(), target.side())) {
                    player.swingHand(Hand.MAIN_HAND);
                }
                if (Math.abs(MathHelper.wrapDegrees(target.yaw() - serverYaw)) < TURN_SPEED) {
                    pitch = target.pitch();
                }
                if (client.world.getBlockState(target.pos()).isAir()) {
                    cooldown.put(target.pos(), tick + 20);
                    stop(client);
                }
            }
        } else {
            pitch = breakInFront(client, pitch);
        }
        serverPitch = pitch;
    }

    /** Ломает то, что сейчас перед лицом. Возвращает наклон головы. */
    private static float breakInFront(MinecraftClient client, float pitch) {
        ClientPlayerEntity player = client.player;
        int r = (int) Math.ceil(player.getBlockInteractionRange());
        BlockPos center = BlockPos.ofFloored(player.getEyePos());
        int broken = 0;
        Target slow = null;

        for (BlockPos p : BlockPos.iterate(center.add(-r, -r, -r), center.add(r, r, r))) {
            if (cooldown.containsKey(p)) continue;
            Target t = aim(client, p.toImmutable());
            if (t == null) continue;
            // только сектор, через который сейчас проходит взгляд
            if (Math.abs(MathHelper.wrapDegrees(t.yaw() - serverYaw)) > TURN_SPEED * 0.75f) continue;

            BlockState state = client.world.getBlockState(t.pos());
            if (state.calcBlockBreakingDelta(player, client.world, t.pos()) >= 1f) {
                client.interactionManager.attackBlock(t.pos(), t.side());
                player.swingHand(Hand.MAIN_HAND);
                cooldown.put(t.pos(), tick + 20);
                pitch = t.pitch();
                if (++broken >= MAX_PER_TICK) break;
            } else if (slow == null) {
                slow = t;
            }
        }

        if (broken == 0 && slow != null) {
            target = slow;
            breaking = true;
            client.interactionManager.updateBlockBreakingProgress(slow.pos(), slow.side());
            player.swingHand(Hand.MAIN_HAND);
            pitch = slow.pitch();
        }
        return pitch;
    }

    /** Возвращает точку наводки, только если блок подходит, виден и до него можно дотянуться. */
    private static Target aim(MinecraftClient client, BlockPos pos) {
        ClientPlayerEntity player = client.player;
        BlockState state = client.world.getBlockState(pos);
        if (state.isAir() || state.getHardness(client.world, pos) < 0) return null;
        if (snowOnly && !state.isOf(Blocks.SNOW_BLOCK) && !state.isOf(Blocks.SNOW)
                && !state.isOf(Blocks.POWDER_SNOW)) return null;
        if (KEEP_FLOOR && pos.getY() < player.getBlockY()) return null;

        VoxelShape shape = state.getOutlineShape(client.world, pos);
        if (shape.isEmpty()) return null;

        Vec3d eye = player.getEyePos();
        double range = player.getBlockInteractionRange();
        Vec3d middle = shape.getBoundingBox().getCenter().add(pos.getX(), pos.getY(), pos.getZ());

        // центр блока, потом точки у каждой грани
        for (int i = -1; i < 6; i++) {
            Vec3d point = middle;
            if (i >= 0) {
                Direction d = Direction.values()[i];
                point = middle.add(d.getOffsetX() * 0.4, d.getOffsetY() * 0.4, d.getOffsetZ() * 0.4);
            }
            Vec3d end = point.add(point.subtract(eye).normalize().multiply(0.6));
            BlockHitResult hit = client.world.raycast(new RaycastContext(eye, end,
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) continue;
            if (hit.getPos().distanceTo(eye) > range) continue;

            Vec3d v = hit.getPos().subtract(eye);
            float yaw = (float) Math.toDegrees(Math.atan2(v.z, v.x)) - 90f;
            float pitch = (float) -Math.toDegrees(Math.atan2(v.y, Math.sqrt(v.x * v.x + v.z * v.z)));
            return new Target(pos, hit.getSide(), yaw, pitch);
        }
        return null;
    }
}
