package com.lembanss.rollinghills;

import com.lembanss.rollinghills.config.RollingHillsConfig;
import com.lembanss.rollinghills.config.RollingHillsConfig.SlopeStyle;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.color.world.BiomeColors;
import net.minecraft.client.render.*;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class RollingHillsClient implements ClientModInitializer {

    private static final int MAX_SLOPES = 180000;
    private static final float[] S_X0 = new float[MAX_SLOPES];
    private static final float[] S_Y0 = new float[MAX_SLOPES];
    private static final float[] S_Z0 = new float[MAX_SLOPES];
    private static final float[] S_X1 = new float[MAX_SLOPES];
    private static final float[] S_Y1 = new float[MAX_SLOPES];
    private static final float[] S_Z1 = new float[MAX_SLOPES];
    private static final float[] S_X2 = new float[MAX_SLOPES];
    private static final float[] S_Y2 = new float[MAX_SLOPES];
    private static final float[] S_Z2 = new float[MAX_SLOPES];
    private static final float[] S_X3 = new float[MAX_SLOPES];
    private static final float[] S_Y3 = new float[MAX_SLOPES];
    private static final float[] S_Z3 = new float[MAX_SLOPES];

    private static final float[] S_U0 = new float[MAX_SLOPES];
    private static final float[] S_V0 = new float[MAX_SLOPES];
    private static final float[] S_U1 = new float[MAX_SLOPES];
    private static final float[] S_V1 = new float[MAX_SLOPES];

    private static final float[] S_R = new float[MAX_SLOPES];
    private static final float[] S_G = new float[MAX_SLOPES];
    private static final float[] S_B = new float[MAX_SLOPES];
    private static final long[] S_KEY = new long[MAX_SLOPES];
    private static int slopeCount = 0;

    // Delayed dirty map so light engine finishes updating before rebuilding broken blocks (fixes black block bug!)
    private static final Map<Long, Integer> PENDING_DIRTY = new ConcurrentHashMap<>();
    private static final Set<Long> SLOPED_BLOCKS = ConcurrentHashMap.newKeySet();

    private static int lastCenterX = Integer.MIN_VALUE;
    private static int lastCenterY = Integer.MIN_VALUE;
    private static int lastCenterZ = Integer.MIN_VALUE;
    private static int rebuildTimer = 0;
    private static long lastConfigHash = 0L;
    private static volatile boolean dirtyFlag = true;

    private static float targetCamYOffset = 0.0f;
    private static float smoothCamYOffset = 0.0f;
    private static float targetCamPitchOffset = 0.0f;
    private static float smoothCamPitchOffset = 0.0f;
    private static double prevFootX = 0.0, prevFootZ = 0.0;

    private static final BlockPos.Mutable MUT_POS = new BlockPos.Mutable();
    public static void markDirty() {
        dirtyFlag = true;
    }

    public static float getSmoothCameraYOffset() {
        return smoothCamYOffset;
    }

    public static float getSmoothCameraPitchOffset() {
        return smoothCamPitchOffset;
    }

    public static void onBlockChanged(BlockPos pos) {
        if (pos == null) return;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -2; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    PENDING_DIRTY.put(pos.add(dx, dy, dz).asLong(), 2);
                }
            }
        }
    }

    @Override
    public void onInitializeClient() {
        RollingHillsConfig.load();
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        WorldRenderEvents.AFTER_ENTITIES.register(this::onRenderWorld);
    }

    private void onClientTick(MinecraftClient client) {
        if (client.world == null || client.player == null) return;
        RollingHillsConfig cfg = RollingHillsConfig.get();

        if (!cfg.enabled) {
            slopeCount = 0;
            SLOPED_BLOCKS.clear();
            PENDING_DIRTY.clear();
            targetCamYOffset = 0.0f;
            smoothCamYOffset = 0.0f;
            targetCamPitchOffset = 0.0f;
            smoothCamPitchOffset = 0.0f;
            setPlayerStepHeight(client.player, 0.6f);
            return;
        }

        if (!PENDING_DIRTY.isEmpty()) {
            processPendingDirtyBlocks(client, cfg);
        }

        if (!client.isPaused()) {
            updateSlopePhysicsAndAnimations(client, cfg);
        }

        smoothCamYOffset = MathHelper.lerp(0.28f, smoothCamYOffset, targetCamYOffset);
        smoothCamPitchOffset = MathHelper.lerp(0.18f, smoothCamPitchOffset, targetCamPitchOffset);

        int px = MathHelper.floor(client.player.getX());
        int py = MathHelper.floor(client.player.getY());
        int pz = MathHelper.floor(client.player.getZ());
        long cfgHash = hashConfig(cfg);

        if (rebuildTimer > 0) rebuildTimer--;
        boolean moved = Math.abs(px - lastCenterX) >= 7 || Math.abs(py - lastCenterY) >= 5 || Math.abs(pz - lastCenterZ) >= 7;

        if (dirtyFlag || cfgHash != lastConfigHash || (rebuildTimer == 0 && moved)) {
            buildTerrainSlopes(client, px, py, pz, cfg);
            lastCenterX = px;
            lastCenterY = py;
            lastCenterZ = pz;
            lastConfigHash = cfgHash;
            dirtyFlag = false;
            rebuildTimer = 16;
        }
    }

    private static void setPlayerStepHeight(PlayerEntity player, float step) {
        EntityAttributeInstance attr = player.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT);
        if (attr != null && Math.abs(attr.getBaseValue() - step) > 0.01) {
            attr.setBaseValue(step);
        }
    }

    private void updateSlopePhysicsAndAnimations(MinecraftClient client, RollingHillsConfig cfg) {
        PlayerEntity player = client.player;
        World world = client.world;
        double px = player.getX();
        double pz = player.getZ();
        int bx = MathHelper.floor(px);
        int bz = MathHelper.floor(pz);
        int baseBy = MathHelper.floor(player.getY() - 0.2);

        int surfY = getSurfaceY(world, bx, baseBy, bz, cfg);
        boolean isSliding = false;
        float slopePitch = 0.0f;

        if (surfY != Integer.MIN_VALUE) {
            boolean nearSlope = SLOPED_BLOCKS.contains(BlockPos.asLong(bx, surfY, bz))
                    || SLOPED_BLOCKS.contains(BlockPos.asLong(bx + 1, surfY, bz))
                    || SLOPED_BLOCKS.contains(BlockPos.asLong(bx - 1, surfY, bz))
                    || SLOPED_BLOCKS.contains(BlockPos.asLong(bx, surfY, bz + 1))
                    || SLOPED_BLOCKS.contains(BlockPos.asLong(bx, surfY, bz - 1));

            // Native Minecraft smooth step-up (zero jitter/glitches!)
            setPlayerStepHeight(player, (cfg.smoothWalkUp && nearSlope) ? 1.05f : 0.6f);

            float fracX = (float) (px - bx);
            float fracZ = (float) (pz - bz);
            float hNW = getCornerHeight(world, bx, surfY, bz, cfg);
            float hNE = getCornerHeight(world, bx + 1, surfY, bz, cfg);
            float hSW = getCornerHeight(world, bx, surfY, bz + 1, cfg);
            float hSE = getCornerHeight(world, bx + 1, surfY, bz + 1, cfg);
            float exactSurfaceY = MathHelper.lerp(fracZ, MathHelper.lerp(fracX, hNW, hNE), MathHelper.lerp(fracX, hSW, hSE));

            float visualHeightDiff = MathHelper.clamp(exactSurfaceY - (float) player.getY(), -0.35f, 0.75f);
            targetCamYOffset = visualHeightDiff * 0.85f;

            Vec3d vel = player.getVelocity();
            double hSpeedSq = vel.x * vel.x + vel.z * vel.z;
            float gradX = ((hNE + hSE) - (hNW + hSW)) * 0.5f;
            float gradZ = ((hSW + hSE) - (hNW + hNE)) * 0.5f;
            float gradLen = MathHelper.sqrt(gradX * gradX + gradZ * gradZ);

            if (gradLen > 0.08f && hSpeedSq > 0.0008) {
                double hSpeed = Math.sqrt(hSpeedSq);
                double moveDirX = vel.x / hSpeed;
                double moveDirZ = vel.z / hSpeed;
                double alignment = (moveDirX * (gradX / gradLen)) + (moveDirZ * (gradZ / gradLen));

                // 1. Uphill Climb Speed, Animation & Speed-Based Hunger Drain
                if (alignment > 0.25 && cfg.smoothWalkUp && player.isOnGround() && !player.isSneaking()) {
                    float speedMult = MathHelper.clamp(cfg.climbSpeed, 0.5f, 2.0f);
                    if (Math.abs(speedMult - 1.0f) > 0.02f) {
                        double boostedX = vel.x * MathHelper.lerp(0.35f, 1.0f, speedMult);
                        double boostedZ = vel.z * MathHelper.lerp(0.35f, 1.0f, speedMult);
                        player.setVelocity(MathHelper.clamp(boostedX, -0.45, 0.45), vel.y, MathHelper.clamp(boostedZ, -0.45, 0.45));
                    }

                    slopePitch = -6.5f * cfg.animationIntensity * (float) alignment * speedMult;

                    if (cfg.climbHungerDrain && !player.isCreative() && !player.isSpectator()) {
                        float exhaustion = 0.018f * speedMult * speedMult;
                        player.getHungerManager().addExhaustion(exhaustion);
                    }
                }

                // 2. Downhill Smooth Descent & Sliding Physics + Smooth Camera Animation
                if (alignment < -0.20 && player.isOnGround()) {
                    float downX = -gradX / gradLen;
                    float downZ = -gradZ / gradLen;
                    boolean wantsSlide = cfg.enableSliding && (player.isSneaking() || (cfg.autoSlideSteep && gradLen > 0.35f && hSpeed > 0.16));

                    if (wantsSlide) {
                        isSliding = true;
                        BlockPos groundPos = new BlockPos(bx, surfY, bz);
                        BlockState groundState = world.getBlockState(groundPos);
                        BlockState aboveState = world.getBlockState(groundPos.up());
                        boolean isSnowOrIce = groundState.isOf(Blocks.SNOW_BLOCK) || aboveState.isOf(Blocks.SNOW)
                                || groundState.isOf(Blocks.ICE) || groundState.isOf(Blocks.PACKED_ICE) || groundState.isOf(Blocks.BLUE_ICE);
                        boolean isSand = groundState.isOf(Blocks.SAND) || groundState.isOf(Blocks.RED_SAND) || groundState.isOf(Blocks.GRAVEL);

                        float matBoost = isSnowOrIce ? cfg.snowSpeedBoost : (isSand ? 1.22f : 1.0f);
                        double accel = 0.044 * cfg.slideSpeed * matBoost;
                        double nx = MathHelper.clamp(vel.x + downX * accel, -0.80, 0.80);
                        double nz = MathHelper.clamp(vel.z + downZ * accel, -0.80, 0.80);
                        player.setVelocity(nx, Math.min(vel.y, -0.25), nz);

                        // Clean glitch-free camera crouch & backward slide tilt
                        targetCamYOffset -= 0.42f * cfg.animationIntensity;
                        slopePitch = 8.5f * cfg.animationIntensity;

                        if (cfg.enableSlideParticles) {
                            for (int p = 0; p < 3; p++) {
                                double ppx = px + (world.random.nextDouble() - 0.5) * 0.65 - downX * 0.25;
                                double ppy = exactSurfaceY + 0.08 + world.random.nextDouble() * 0.22;
                                double ppz = pz + (world.random.nextDouble() - 0.5) * 0.65 - downZ * 0.25;
                                double vx = -downX * (0.07 + world.random.nextDouble() * 0.08) + (world.random.nextDouble() - 0.5) * 0.05;
                                double vy = 0.09 + world.random.nextDouble() * 0.12;
                                double vz = -downZ * (0.07 + world.random.nextDouble() * 0.08) + (world.random.nextDouble() - 0.5) * 0.05;

                                if (isSnowOrIce) {
                                    world.addParticle(ParticleTypes.SNOWFLAKE, ppx, ppy, ppz, vx, vy, vz);
                                } else {
                                    world.addParticle(new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, groundState), ppx, ppy, ppz, vx, vy, vz);
                                }
                            }
                        }

                        if (cfg.slideSoundVolume > 0.01f && world.getTime() % 4 == 0) {
                            world.playSound(player, groundPos,
                                    isSnowOrIce ? SoundEvents.BLOCK_SNOW_STEP : SoundEvents.BLOCK_GRASS_STEP,
                                    SoundCategory.PLAYERS, cfg.slideSoundVolume, 0.75f + world.random.nextFloat() * 0.25f);
                        }
                    } else {
                        player.setVelocity(vel.x, Math.min(vel.y, -0.28), vel.z);
                        slopePitch = 3.5f * cfg.animationIntensity;
                    }
                }
            }

            // 3. Footstep Prints & Dust on Hills
            if (cfg.enableFootprints && player.isOnGround() && !isSliding) {
                double stepDistSq = (px - prevFootX) * (px - prevFootX) + (pz - prevFootZ) * (pz - prevFootZ);
                if (stepDistSq > 0.42) {
                    prevFootX = px;
                    prevFootZ = pz;
                    BlockPos groundPos = new BlockPos(bx, surfY, bz);
                    BlockState groundState = world.getBlockState(groundPos);
                    BlockState aboveState = world.getBlockState(groundPos.up());
                    boolean isSnow = groundState.isOf(Blocks.SNOW_BLOCK) || aboveState.isOf(Blocks.SNOW);
                    if (isSnow) {
                        world.addParticle(ParticleTypes.SNOWFLAKE, px, exactSurfaceY + 0.05, pz, 0.0, 0.03, 0.0);
                    } else {
                        world.addParticle(new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, groundState), px, exactSurfaceY + 0.05, pz, 0.0, 0.02, 0.0);
                    }
                }
            }
        } else {
            setPlayerStepHeight(player, 0.6f);
            targetCamYOffset = 0.0f;
        }

        targetCamPitchOffset = cfg.enableAnimations ? slopePitch : 0.0f;
    }
    private void processPendingDirtyBlocks(MinecraftClient client, RollingHillsConfig cfg) {
        if (client.world == null) return;
        java.util.List<Long> ready = new java.util.ArrayList<>();
        for (Map.Entry<Long, Integer> entry : PENDING_DIRTY.entrySet()) {
            int ticksLeft = entry.getValue() - 1;
            if (ticksLeft <= 0) {
                ready.add(entry.getKey());
            } else {
                entry.setValue(ticksLeft);
            }
        }
        if (ready.isEmpty()) return;

        for (long ck : ready) PENDING_DIRTY.remove(ck);

        int write = 0;
        for (int i = 0; i < slopeCount; i++) {
            long k = S_KEY[i];
            boolean hit = false;
            for (long ck : ready) {
                if (k == ck) { hit = true; break; }
            }
            if (!hit) {
                if (write != i) copySlope(i, write);
                write++;
            }
        }
        slopeCount = write;

        for (long ck : ready) {
            SLOPED_BLOCKS.remove(ck);
            int bx = BlockPos.unpackLongX(ck);
            int by = BlockPos.unpackLongY(ck);
            int bz = BlockPos.unpackLongZ(ck);
            if (!client.world.isChunkLoaded(bx >> 4, bz >> 4)) continue;
            buildBlockSlopes(client, client.world, bx, by, bz, cfg);
        }
    }

    private void copySlope(int src, int dst) {
        S_X0[dst] = S_X0[src]; S_Y0[dst] = S_Y0[src]; S_Z0[dst] = S_Z0[src];
        S_X1[dst] = S_X1[src]; S_Y1[dst] = S_Y1[src]; S_Z1[dst] = S_Z1[src];
        S_X2[dst] = S_X2[src]; S_Y2[dst] = S_Y2[src]; S_Z2[dst] = S_Z2[src];
        S_X3[dst] = S_X3[src]; S_Y3[dst] = S_Y3[src]; S_Z3[dst] = S_Z3[src];
        S_U0[dst] = S_U0[src]; S_V0[dst] = S_V0[src];
        S_U1[dst] = S_U1[src]; S_V1[dst] = S_V1[src];
        S_R[dst] = S_R[src]; S_G[dst] = S_G[src]; S_B[dst] = S_B[src];
        S_KEY[dst] = S_KEY[src];
    }

    private static void buildTerrainSlopes(MinecraftClient client, int cx, int cy, int cz, RollingHillsConfig cfg) {
        slopeCount = 0;
        SLOPED_BLOCKS.clear();
        World world = client.world;
        if (world == null) return;

        int radius = MathHelper.clamp(cfg.viewRadiusBlocks, 16, 80);
        int radSq = radius * radius;

        for (int ox = -radius; ox <= radius; ox++) {
            for (int oz = -radius; oz <= radius; oz++) {
                if (ox * ox + oz * oz > radSq) continue;
                int bx = cx + ox;
                int bz = cz + oz;
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) continue;

                for (int dy = 22; dy >= -22; dy--) {
                    int by = cy + dy;
                    buildBlockSlopes(client, world, bx, by, bz, cfg);
                    if (slopeCount >= MAX_SLOPES - 10) return;
                }
            }
        }
    }

    private static float getCornerHeight(World world, int vx, int baseBy, int vz, RollingHillsConfig cfg) {
        float sum = 0.0f;
        int valid = 0;
        int maxH = Integer.MIN_VALUE;
        int minH = Integer.MAX_VALUE;

        for (int dx = -1; dx <= 0; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                int sy = getSurfaceY(world, vx + dx, baseBy, vz + dz, cfg);
                if (sy != Integer.MIN_VALUE) {
                    MUT_POS.set(vx + dx, sy + 1, vz + dz);
                    float snowOff = world.getBlockState(MUT_POS).isOf(Blocks.SNOW) ? 0.125f : 0.0f;
                    sum += (sy + 1.002f + snowOff);
                    valid++;
                    if (sy > maxH) maxH = sy;
                    if (sy < minH) minH = sy;
                }
            }
        }
        // Only blend smooth 1-block transitions; cliffs (>1 block) stay clean without sharp spikes
        if (valid < 2 || (maxH - minH) > 1) return baseBy + 1.002f;
        return sum / valid;
    }

    private static int getSurfaceY(World world, int x, int baseY, int z, RollingHillsConfig cfg) {
        for (int dy = 1; dy >= -1; dy--) {
            int y = baseY + dy;
            MUT_POS.set(x, y, z);
            BlockState st = world.getBlockState(MUT_POS);
            if (!isSlopeEligible(st, cfg)) continue;
            MUT_POS.set(x, y + 1, z);
            BlockState above = world.getBlockState(MUT_POS);
            if (above.isAir() || above.isOf(Blocks.SNOW) || above.isOf(Blocks.SHORT_GRASS) || above.isOf(Blocks.TALL_GRASS) || above.isOf(Blocks.PINK_PETALS)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static void buildBlockSlopes(MinecraftClient client, World world, int bx, int by, int bz, RollingHillsConfig cfg) {
        MUT_POS.set(bx, by, bz);
        BlockState ground = world.getBlockState(MUT_POS);
        if (!isSlopeEligible(ground, cfg)) return;

        MUT_POS.set(bx, by + 1, bz);
        BlockState above = world.getBlockState(MUT_POS);
        boolean hasSnowLayer = above.isOf(Blocks.SNOW);
        if (!above.isAir() && !hasSnowLayer && !above.isOf(Blocks.SHORT_GRASS) && !above.isOf(Blocks.TALL_GRASS) && !above.isOf(Blocks.PINK_PETALS)) {
            return;
        }

        float baseY = by + (hasSnowLayer ? 1.127f : 1.002f);
        float yNW = getCornerHeight(world, bx, by, bz, cfg);
        float yNE = getCornerHeight(world, bx + 1, by, bz, cfg);
        float ySW = getCornerHeight(world, bx, by, bz + 1, cfg);
        float ySE = getCornerHeight(world, bx + 1, by, bz + 1, cfg);

        // Prevent isolated single-corner spikes
        int raisedCorners = (yNW > baseY + 0.02f ? 1 : 0) + (yNE > baseY + 0.02f ? 1 : 0)
                          + (ySW > baseY + 0.02f ? 1 : 0) + (ySE > baseY + 0.02f ? 1 : 0);
        if (raisedCorners == 0) return;
        if (raisedCorners == 1) {
            yNW = Math.min(yNW, baseY + 0.35f);
            yNE = Math.min(yNE, baseY + 0.35f);
            ySW = Math.min(ySW, baseY + 0.35f);
            ySE = Math.min(ySE, baseY + 0.35f);
        }

        long key = BlockPos.asLong(bx, by, bz);
        SLOPED_BLOCKS.add(key);

        BlockState texState = hasSnowLayer ? Blocks.SNOW_BLOCK.getDefaultState() : ground;
        Sprite sprite = client.getBlockRenderManager().getModel(texState).getParticleSprite();
        float u0 = sprite.getMinU(), v0 = sprite.getMinV();
        float u1 = sprite.getMaxU(), v1 = sprite.getMaxV();

        // Read highest light level across block top & raised neighbors so broken/dark spots never turn black
        int sky = 0, blk = 0;
        for (int lx = -1; lx <= 1; lx++) {
            for (int lz = -1; lz <= 1; lz++) {
                MUT_POS.set(bx + lx, by + 1, bz + lz);
                sky = Math.max(sky, world.getLightLevel(LightType.SKY, MUT_POS));
                blk = Math.max(blk, world.getLightLevel(LightType.BLOCK, MUT_POS));
            }
        }
        float skyBright = client.world != null ? client.world.getSkyBrightness(1.0f) : 1.0f;
        // Exact Vanilla Lightmap Curve matching adjacent flat blocks
        float rawLight = Math.max((sky / 15.0f) * skyBright, blk / 15.0f);
        float vanillaLight = 0.05f + 0.95f * (float) Math.pow(rawLight, 0.82);

        float r = vanillaLight, g = vanillaLight, b = vanillaLight;
        if (!hasSnowLayer && (ground.isOf(Blocks.GRASS_BLOCK) || ground.isOf(Blocks.MOSS_BLOCK))) {
            MUT_POS.set(bx, by, bz);
            int col = BiomeColors.getGrassColor(world, MUT_POS);
            r = MathHelper.clamp(r * (((col >> 16) & 0xFF) / 255.0f), 0.0f, 1.0f);
            g = MathHelper.clamp(g * (((col >> 8) & 0xFF) / 255.0f), 0.0f, 1.0f);
            b = MathHelper.clamp(b * ((col & 0xFF) / 255.0f), 0.0f, 1.0f);
        }

        if (cfg.slopeStyle == SlopeStyle.STEPPED_VOXEL) {
            float avgY = (yNW + yNE + ySW + ySE) * 0.25f;
            addQuad(bx, avgY, bz, bx, avgY, bz + 1, bx + 1, avgY, bz + 1, bx + 1, avgY, bz, u0, v0, u1, v1, r, g, b, key);
            if (avgY > baseY) {
                addQuad(bx, baseY, bz, bx, avgY, bz, bx + 1, avgY, bz, bx + 1, baseY, bz, u0, v0, u1, v1, r * 0.80f, g * 0.80f, b * 0.80f, key);
                addQuad(bx, baseY, bz + 1, bx + 1, baseY, bz + 1, bx + 1, avgY, bz + 1, bx, avgY, bz + 1, u0, v0, u1, v1, r * 0.80f, g * 0.80f, b * 0.80f, key);
                addQuad(bx, baseY, bz, bx, baseY, bz + 1, bx, avgY, bz + 1, bx, avgY, bz, u0, v0, u1, v1, r * 0.65f, g * 0.65f, b * 0.65f, key);
                addQuad(bx + 1, baseY, bz, bx + 1, avgY, bz, bx + 1, avgY, bz + 1, bx + 1, baseY, bz + 1, u0, v0, u1, v1, r * 0.65f, g * 0.65f, b * 0.65f, key);
            }
            return;
        }

        // Seamless top surface matching exact vanilla top-face brightness (1.0x)
        addQuad(bx, yNW, bz, bx, ySW, bz + 1, bx + 1, ySE, bz + 1, bx + 1, yNE, bz, u0, v0, u1, v1, r, g, b, key);

        // Clean flush side skirts starting strictly at baseY (zero z-fighting!)
        if (yNW > baseY + 0.01f || yNE > baseY + 0.01f) {
            addQuad(bx, baseY, bz, bx, yNW, bz, bx + 1, yNE, bz, bx + 1, baseY, bz, u0, v0, u1, v1, r * 0.86f, g * 0.86f, b * 0.86f, key);
        }
        if (ySW > baseY + 0.01f || ySE > baseY + 0.01f) {
            addQuad(bx, baseY, bz + 1, bx + 1, baseY, bz + 1, bx + 1, ySE, bz + 1, bx, ySW, bz + 1, u0, v0, u1, v1, r * 0.86f, g * 0.86f, b * 0.86f, key);
        }
        if (yNW > baseY + 0.01f || ySW > baseY + 0.01f) {
            addQuad(bx, baseY, bz, bx, baseY, bz + 1, bx, ySW, bz + 1, bx, yNW, bz, u0, v0, u1, v1, r * 0.76f, g * 0.76f, b * 0.76f, key);
        }
        if (yNE > baseY + 0.01f || ySE > baseY + 0.01f) {
            addQuad(bx + 1, baseY, bz, bx + 1, yNE, bz, bx + 1, ySE, bz + 1, bx + 1, baseY, bz + 1, u0, v0, u1, v1, r * 0.76f, g * 0.76f, b * 0.76f, key);
        }
    }

    private static void addQuad(float x0, float y0, float z0, float x1, float y1, float z1,
                                float x2, float y2, float z2, float x3, float y3, float z3,
                                float u0, float v0, float u1, float v1,
                                float r, float g, float b, long key) {
        if (slopeCount >= MAX_SLOPES) return;
        int i = slopeCount++;
        S_X0[i] = x0; S_Y0[i] = y0; S_Z0[i] = z0;
        S_X1[i] = x1; S_Y1[i] = y1; S_Z1[i] = z1;
        S_X2[i] = x2; S_Y2[i] = y2; S_Z2[i] = z2;
        S_X3[i] = x3; S_Y3[i] = y3; S_Z3[i] = z3;
        S_U0[i] = u0; S_V0[i] = v0;
        S_U1[i] = u1; S_V1[i] = v1;
        S_R[i] = r; S_G[i] = g; S_B[i] = b;
        S_KEY[i] = key;
    }

    private static boolean isSlopeEligible(BlockState st, RollingHillsConfig cfg) {
        Block b = st.getBlock();
        if (cfg.includeGrassAndDirt && (b == Blocks.GRASS_BLOCK || b == Blocks.DIRT || b == Blocks.COARSE_DIRT || b == Blocks.PODZOL || b == Blocks.MYCELIUM || b == Blocks.MOSS_BLOCK || b == Blocks.MUD)) return true;
        if (cfg.includeSandAndGravel && (b == Blocks.SAND || b == Blocks.RED_SAND || b == Blocks.GRAVEL || b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE)) return true;
        if (cfg.includeSnowAndIce && (b == Blocks.SNOW_BLOCK || b == Blocks.ICE || b == Blocks.PACKED_ICE || b == Blocks.BLUE_ICE || b == Blocks.POWDER_SNOW)) return true;
        if (cfg.includeStoneAndMountain && (b == Blocks.STONE || b == Blocks.ANDESITE || b == Blocks.DIORITE || b == Blocks.GRANITE || b == Blocks.TUFF || b == Blocks.CALCITE || b == Blocks.TERRACOTTA)) return true;
        return false;
    }
    private void onRenderWorld(WorldRenderContext context) {
        RollingHillsConfig cfg = RollingHillsConfig.get();
        if (!cfg.enabled || slopeCount == 0 || context.world() == null || context.camera() == null) return;

        Vec3d cam = context.camera().getPos();
        float camX = (float) cam.x, camY = (float) cam.y, camZ = (float) cam.z;
        Vector3f look = context.camera().getHorizontalPlane();
        float lookX = look.x, lookZ = look.z;

        float maxR = MathHelper.clamp(cfg.viewRadiusBlocks, 16, 80);
        float maxRSq = maxR * maxR;

        MatrixStack matrices = context.matrixStack();
        matrices.push();
        matrices.translate(-camX, -camY, -camZ);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        RenderSystem.enableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        RenderSystem.setShaderTexture(0, SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);

        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        int drawn = 0;

        for (int i = 0; i != slopeCount; i++) {
            float dx = S_X0[i] - camX;
            float dz = S_Z0[i] - camZ;
            float distSq = dx * dx + dz * dz;
            if (distSq > maxRSq) continue;
            if (distSq > 25.0f && (dx * lookX + dz * lookZ) < -2.5f) continue;

            float r = S_R[i], g = S_G[i], b = S_B[i];
            float u0 = S_U0[i], v0 = S_V0[i], u1 = S_U1[i], v1 = S_V1[i];

            buf.vertex(mat, S_X0[i], S_Y0[i], S_Z0[i]).texture(u0, v0).color(r, g, b, 1.0f);
            buf.vertex(mat, S_X1[i], S_Y1[i], S_Z1[i]).texture(u0, v1).color(r, g, b, 1.0f);
            buf.vertex(mat, S_X2[i], S_Y2[i], S_Z2[i]).texture(u1, v1).color(r, g, b, 1.0f);
            buf.vertex(mat, S_X3[i], S_Y3[i], S_Z3[i]).texture(u1, v0).color(r, g, b, 1.0f);
            drawn++;
        }

        if (drawn > 0) BufferRenderer.drawWithGlobalProgram(buf.end());
        RenderSystem.enableCull();
        matrices.pop();
    }

    private static long hashConfig(RollingHillsConfig cfg) {
        long h = 1469598103934665603L;
        h = (h ^ (cfg.enabled ? 1 : 0)) * 1099511628211L;
        h = (h ^ cfg.slopeStyle.ordinal()) * 1099511628211L;
        h = (h ^ cfg.viewRadiusBlocks) * 1099511628211L;
        h = (h ^ (cfg.includeGrassAndDirt ? 1 : 0)) * 1099511628211L;
        h = (h ^ (cfg.includeSandAndGravel ? 1 : 0)) * 1099511628211L;
        h = (h ^ (cfg.includeSnowAndIce ? 1 : 0)) * 1099511628211L;
        h = (h ^ (cfg.includeStoneAndMountain ? 1 : 0)) * 1099511628211L;
        return h;
    }
}
