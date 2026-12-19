package com.lembanss.rollinghills.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class RollingHillsConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static RollingHillsConfig INSTANCE = load();

    public enum SlopeStyle {
        SMOOTH_RAMP,
        STEPPED_VOXEL
    }

    // 1. Terrain Slopes
    public boolean enabled = true;
    public SlopeStyle slopeStyle = SlopeStyle.SMOOTH_RAMP;
    public int viewRadiusBlocks = 40;
    public boolean includeGrassAndDirt = true;
    public boolean includeSandAndGravel = true;
    public boolean includeSnowAndIce = true;
    public boolean includeStoneAndMountain = true;
    public boolean cornerBlending = true;

    // 2. Sliding & Movement Physics
    public boolean enableSliding = true;
    public boolean autoSlideSteep = true;
    public float slideSpeed = 1.15f;
    public float snowSpeedBoost = 1.45f;
    public boolean smoothWalkUp = true;

    // 3. Particles & Sound Immersion
    public boolean enableSlideParticles = true;
    public float particleAmount = 1.00f;
    public float slideSoundVolume = 0.35f;

    public static RollingHillsConfig get() {
        if (INSTANCE == null) INSTANCE = load();
        return INSTANCE;
    }

    public RollingHillsConfig copy() {
        return GSON.fromJson(GSON.toJson(this), RollingHillsConfig.class);
    }

    public void copyFrom(RollingHillsConfig o) {
        this.enabled = o.enabled;
        this.slopeStyle = o.slopeStyle;
        this.viewRadiusBlocks = o.viewRadiusBlocks;
        this.includeGrassAndDirt = o.includeGrassAndDirt;
        this.includeSandAndGravel = o.includeSandAndGravel;
        this.includeSnowAndIce = o.includeSnowAndIce;
        this.includeStoneAndMountain = o.includeStoneAndMountain;
        this.cornerBlending = o.cornerBlending;
        this.enableSliding = o.enableSliding;
        this.autoSlideSteep = o.autoSlideSteep;
        this.slideSpeed = o.slideSpeed;
        this.snowSpeedBoost = o.snowSpeedBoost;
        this.smoothWalkUp = o.smoothWalkUp;
        this.enableSlideParticles = o.enableSlideParticles;
        this.particleAmount = o.particleAmount;
        this.slideSoundVolume = o.slideSoundVolume;
    }

    public static RollingHillsConfig load() {
        try {
            File file = FabricLoader.getInstance().getConfigDir().resolve("rollinghills.json").toFile();
            if (file.exists() && file.length() > 5) {
                String json = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                RollingHillsConfig cfg = GSON.fromJson(json, RollingHillsConfig.class);
                if (cfg != null) {
                    if (cfg.slopeStyle == null) cfg.slopeStyle = SlopeStyle.SMOOTH_RAMP;
                    return cfg;
                }
            }
        } catch (Throwable ignored) {}
        return new RollingHillsConfig();
    }

    public void save() {
        try {
            File file = FabricLoader.getInstance().getConfigDir().resolve("rollinghills.json").toFile();
            if (file.getParentFile() != null) file.getParentFile().mkdirs();
            Files.writeString(file.toPath(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }
}
