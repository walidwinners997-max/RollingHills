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
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import net.minecraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class RollingHillsClient implements ClientModInitializer {

    private static final int MAX_SLOPES = 160000;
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

    private static final Set<Long> DIRTY_BLOCKS = ConcurrentHashMap.newKeySet();
    private static final Set<Long> SLOPED_BLOCKS = ConcurrentHashMap.newKeySet();

    private static int lastCenterX = Integer.MIN_VALUE;
    private static int lastCenterY = Integer.MIN_VALUE;
    private static int lastCenterZ = Integer.MIN_VALUE;
    private static int rebuildTimer = 0;
    private static long lastConfigHash = 0L;
    private static volatile boolean dirtyFlag = true;

    private static final BlockPos.Mutable MUT_POS = new BlockPos.Mutable();
    public static void markDirty() {
        dirtyFlag = true;
    }

    public static void onBlockChanged(BlockPos pos) {
        if (pos == null) return;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    DIRTY_BLOCKS.add(pos.add(dx, dy, dz).asLong());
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
            DIRTY_BLOCKS.clear();
            return;
        }

        if (!DIRTY_BLOCKS.isEmpty()) {
            processDirtyBlocks(client, cfg);
        }

        if (!client.isPaused()) {
            updateSlopePhysicsAndSliding(client, cfg);
        }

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

    private void updateSlopePhysicsAndSliding(MinecraftClient client, RollingHillsConfig cfg) {
        PlayerEntity player = client.player;
        World world = client.world;
        BlockPos feetPos = player.getBlockPos();
        BlockPos groundPos = feetPos.down();
        BlockState groundState = world.getBlockState(groundPos);
        BlockState feetState = world.getBlockState(feetPos);

        boolean onSlope = SLOPED_BLOCKS.contains(groundPos.asLong()) || SLOPED_BLOCKS.contains(feetPos.asLong());

        // 1. Smooth Walk-Up Hills (Auto-step 1.05m when on sloped terrain so walking up hills needs zero jumping)
        if (cfg.smoothWalkUp && onSlope && player.isOnGround() && !player.isSneaking()) {
            Vec3d vel = player.getVelocity();
            if (vel.horizontalLengthSquared() > 0.001) {
                BlockPos ahead = feetPos.offset(player.getHorizontalFacing());
                if (!world.getBlockState(ahead).isAir() && world.getBlockState(ahead.up()).isAir() && world.getBlockState(ahead.up(2)).isAir()) {
                    player.setVelocity(vel.x, Math.max(vel.y, 0.34), vel.z);
                }
            }
        }

        // 2. Downhill Slope Sliding (When sneaking/crouching or auto-sliding downhill on a slope)
        if (!cfg.enableSliding || !player.isOnGround()) return;

        int bestDx = 0, bestDz = 0;
        int baseH = getSurfaceY(world, feetPos.getX(), feetPos.getY(), feetPos.getZ(), cfg);
        if (baseH == Integer.MIN_VALUE) return;

        int maxDrop = 0;
        for (Direction dir : Direction.Type.HORIZONTAL) {
            int nx = feetPos.getX() + dir.getOffsetX();
            int nz = feetPos.getZ() + dir.getOffsetZ();
            int nh = getSurfaceY(world, nx, baseH, nz, cfg);
            if (nh != Integer.MIN_VALUE && (baseH - nh) >= 1) {
                if ((baseH - nh) > maxDrop) {
                    maxDrop = baseH - nh;
                    bestDx = dir.getOffsetX();
                    bestDz = dir.getOffsetZ();
                }
            }
        }

        boolean hasDownhill = (bestDx != 0 || bestDz != 0);
        boolean wantsSlide = player.isSneaking() || (cfg.autoSlideSteep && hasDownhill && player.getVelocity().horizontalLengthSquared() > 0.018);

        if (hasDownhill && wantsSlide) {
            boolean isSnowOrIce = groundState.isOf(Blocks.SNOW_BLOCK) || groundState.isOf(Blocks.SNOW)
                    || groundState.isOf(Blocks.ICE) || groundState.isOf(Blocks.PACKED_ICE) || groundState.isOf(Blocks.BLUE_ICE)
                    || feetState.isOf(Blocks.SNOW);
            boolean isSand = groundState.isOf(Blocks.SAND) || groundState.isOf(Blocks.RED_SAND) || groundState.isOf(Blocks.GRAVEL);

            float matBoost = isSnowOrIce ? cfg.snowSpeedBoost : (isSand ? 1.22f : 1.0f);
            double accel = 0.042 * cfg.slideSpeed * matBoost;

            Vec3d vel = player.getVelocity();
            double nx = MathHelper.clamp(vel.x + bestDx * accel, -0.75, 0.75);
            double nz = MathHelper.clamp(vel.z + bestDz * accel, -0.75, 0.75);
            player.setVelocity(nx, Math.min(vel.y, -0.18), nz);

            if (cfg.enableSlideParticles) {
                int pCount = Math.max(1, Math.round(3 * cfg.particleAmount));
                for (int p = 0; p < pCount; p++) {
                    double px = player.getX() + (world.random.nextDouble() - 0.5) * 0.65 - bestDx * 0.25;
                    double py = player.getY() + 0.12 + world.random.nextDouble() * 0.25;
                    double pz = player.getZ() + (world.random.nextDouble() - 0.5) * 0.65 - bestDz * 0.25;
                    double vx = -bestDx * (0.06 + world.random.nextDouble() * 0.08) + (world.random.nextDouble() - 0.5) * 0.05;
                    double vy = 0.08 + world.random.nextDouble() * 0.12;
                    double vz = -bestDz * (0.06 + world.random.nextDouble() * 0.08) + (world.random.nextDouble() - 0.5) * 0.05;

                    if (isSnowOrIce) {
                        world.addParticle(ParticleTypes.SNOWFLAKE, px, py, pz, vx, vy, vz);
                    } else {
                        BlockState pState = groundState.isAir() ? Blocks.GRASS_BLOCK.getDefaultState() : groundState;
                        world.addParticle(new BlockStateParticleEffect(ParticleTypes.FALLING_DUST, pState), px, py, pz, vx, vy, vz);
                    }
                }
            }

            if (cfg.slideSoundVolume > 0.01f && world.getTime() % 4 == 0) {
                world.playSound(player, feetPos,
                        isSnowOrIce ? SoundEvents.BLOCK_SNOW_STEP : SoundEvents.BLOCK_GRASS_STEP,
                        SoundCategory.PLAYERS,
                        cfg.slideSoundVolume,
                        0.75f + world.random.nextFloat() * 0.25f);
            }
        }
    }

    private static int getSurfaceY(World world, int x, int baseY, int z, RollingHillsConfig cfg) {
        for (int dy = 1; dy >= -2; dy--) {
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
    private void processDirtyBlocks(MinecraftClient client, RollingHillsConfig cfg) {
        Long[] changed = DIRTY_BLOCKS.toArray(new Long[0]);
        DIRTY_BLOCKS.clear();
        if (changed.length == 0 || client.world == null) return;

        int write = 0;
        for (int i = 0; i < slopeCount; i++) {
            long k = S_KEY[i];
            boolean hit = false;
            for (long ck : changed) {
                if (k == ck) { hit = true; break; }
            }
            if (!hit) {
                if (write != i) copySlope(i, write);
                write++;
            }
        }
        slopeCount = write;

        for (long ck : changed) {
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
                    if (slopeCount >= MAX_SLOPES - 8) return;
                }
            }
        }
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

        boolean upN = isValidStepUp(world, bx, by + 1, bz - 1, cfg);
        boolean upS = isValidStepUp(world, bx, by + 1, bz + 1, cfg);
        boolean upW = isValidStepUp(world, bx - 1, by + 1, bz, cfg);
        boolean upE = isValidStepUp(world, bx + 1, by + 1, bz, cfg);

        if (!upN && !upS && !upW && !upE) return;

        long key = BlockPos.asLong(bx, by, bz);
        SLOPED_BLOCKS.add(key);

        BlockState texState = hasSnowLayer ? Blocks.SNOW_BLOCK.getDefaultState() : ground;
        Sprite sprite = client.getBlockRenderManager().getModel(texState).getParticleSprite();
        float u0 = sprite.getMinU(), v0 = sprite.getMinV();
        float u1 = sprite.getMaxU(), v1 = sprite.getMaxV();

        MUT_POS.set(bx, by + 1, bz);
        int sky = world.getLightLevel(LightType.SKY, MUT_POS);
        int blk = world.getLightLevel(LightType.BLOCK, MUT_POS);
        float light = Math.max(0.22f, Math.max((sky / 15.0f) * world.getSkyBrightness(1.0f), blk / 15.0f));

        float r = light, g = light, b = light;
        if (!hasSnowLayer && (ground.isOf(Blocks.GRASS_BLOCK) || ground.isOf(Blocks.MOSS_BLOCK))) {
            MUT_POS.set(bx, by, bz);
            int col = BiomeColors.getGrassColor(world, MUT_POS);
            r *= ((col >> 16) & 0xFF) / 255.0f;
            g *= ((col >> 8) & 0xFF) / 255.0f;
            b *= (col & 0xFF) / 255.0f;
        }

        float baseY = by + (hasSnowLayer ? 1.125f : 1.002f);
        float topY = by + 2.002f;

        if (cfg.slopeStyle == SlopeStyle.STEPPED_VOXEL) {
            float midY = (baseY + topY) * 0.5f;
            if (upN) addQuad(bx, baseY, bz + 0.5f, bx + 1, baseY, bz + 0.5f, bx + 1, midY, bz + 0.5f, bx, midY, bz + 0.5f, u0, v0, u1, v1, r * 0.92f, g * 0.92f, b * 0.92f, key);
            if (upN) addQuad(bx, midY, bz, bx + 1, midY, bz, bx + 1, midY, bz + 0.5f, bx, midY, bz + 0.5f, u0, v0, u1, v1, r, g, b, key);
            if (upS) addQuad(bx, midY, bz + 0.5f, bx + 1, midY, bz + 0.5f, bx + 1, midY, bz + 1, bx, midY, bz + 1, u0, v0, u1, v1, r, g, b, key);
            if (upW) addQuad(bx, midY, bz, bx + 0.5f, midY, bz, bx + 0.5f, midY, bz + 1, bx, midY, bz + 1, u0, v0, u1, v1, r, g, b, key);
            if (upE) addQuad(bx + 0.5f, midY, bz, bx + 1, midY, bz, bx + 1, midY, bz + 1, bx + 0.5f, midY, bz + 1, u0, v0, u1, v1, r, g, b, key);
            return;
        }

        float yNW = (upN || upW || (cfg.cornerBlending && isValidStepUp(world, bx - 1, by + 1, bz - 1, cfg))) ? topY : baseY;
        float yNE = (upN || upE || (cfg.cornerBlending && isValidStepUp(world, bx + 1, by + 1, bz - 1, cfg))) ? topY : baseY;
        float ySW = (upS || upW || (cfg.cornerBlending && isValidStepUp(world, bx - 1, by + 1, bz + 1, cfg))) ? topY : baseY;
        float ySE = (upS || upE || (cfg.cornerBlending && isValidStepUp(world, bx + 1, by + 1, bz + 1, cfg))) ? topY : baseY;

        addQuad(bx, yNW, bz, bx, ySW, bz + 1, bx + 1, ySE, bz + 1, bx + 1, yNE, bz, u0, v0, u1, v1, r * 0.96f, g * 0.96f, b * 0.96f, key);

        if (yNW > baseY || yNE > baseY) {
            addQuad(bx, baseY, bz, bx, yNW, bz, bx + 1, yNE, bz, bx + 1, baseY, bz, u0, v0, u1, v1, r * 0.82f, g * 0.82f, b * 0.82f, key);
        }
        if (ySW > baseY || ySE > baseY) {
            addQuad(bx, baseY, bz + 1, bx + 1, baseY, bz + 1, bx + 1, ySE, bz + 1, bx, ySW, bz + 1, u0, v0, u1, v1, r * 0.82f, g * 0.82f, b * 0.82f, key);
        }
        if (yNW > baseY || ySW > baseY) {
            addQuad(bx, baseY, bz, bx, baseY, bz + 1, bx, ySW, bz + 1, bx, yNW, bz, u0, v0, u1, v1, r * 0.78f, g * 0.78f, b * 0.78f, key);
        }
        if (yNE > baseY || ySE > baseY) {
            addQuad(bx + 1, baseY, bz, bx + 1, yNE, bz, bx + 1, ySE, bz + 1, bx + 1, baseY, bz + 1, u0, v0, u1, v1, r * 0.78f, g * 0.78f, b * 0.78f, key);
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

    private static boolean isValidStepUp(World world, int x, int y, int z, RollingHillsConfig cfg) {
        MUT_POS.set(x, y, z);
        BlockState st = world.getBlockState(MUT_POS);
        if (!isSlopeEligible(st, cfg)) return false;
        MUT_POS.set(x, y + 1, z);
        BlockState above = world.getBlockState(MUT_POS);
        return above.isAir() || above.isOf(Blocks.SNOW) || above.isOf(Blocks.SHORT_GRASS) || above.isOf(Blocks.TALL_GRASS) || above.isOf(Blocks.PINK_PETALS);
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
        h = (h ^ (cfg.cornerBlending ? 1 : 0)) * 1099511628211L;
        return h;
    }
}
