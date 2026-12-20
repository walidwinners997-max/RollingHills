package com.lembanss.rollinghills.config;

import com.lembanss.rollinghills.RollingHillsClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class RollingHillsConfigScreen extends Screen {
    private final Screen parent;
    private final RollingHillsConfig liveCfg;
    private final RollingHillsConfig backupCfg;
    private final RollingHillsConfig defCfg = new RollingHillsConfig();
    private int activeTab = 0;
    private int scrollOffset = 0;

    private static class OptionRow {
        final int tab;
        final String name;
        final Supplier<ClickableWidget> controlFactory;
        final Runnable onReset;

        OptionRow(int tab, String name, Supplier<ClickableWidget> controlFactory, Runnable onReset) {
            this.tab = tab; this.name = name; this.controlFactory = controlFactory; this.onReset = onReset;
        }
    }

    private final List<OptionRow> allRows = new ArrayList<>();

    public RollingHillsConfigScreen(Screen parent) {
        super(Text.literal("Rolling Hills v2.0 Pro"));
        this.parent = parent;
        this.liveCfg = RollingHillsConfig.get();
        this.backupCfg = liveCfg.copy();
        registerOptions();
    }

    private void triggerReload() {
        RollingHillsClient.markDirty();
    }

    private void registerOptions() {
        allRows.clear();

        // Tab 0: Terrain Slopes
        addBool(0, "Enable Rolling Hills", () -> liveCfg.enabled, v -> liveCfg.enabled = v, () -> liveCfg.enabled = defCfg.enabled);
        allRows.add(new OptionRow(0, "Hill Mesh Mode", () -> ButtonWidget.builder(Text.literal(liveCfg.slopeStyle.name()), b -> {
            RollingHillsConfig.SlopeStyle[] vals = RollingHillsConfig.SlopeStyle.values();
            liveCfg.slopeStyle = vals[(liveCfg.slopeStyle.ordinal() + 1) % vals.length];
            triggerReload(); rebuildUI();
        }).build(), () -> liveCfg.slopeStyle = defCfg.slopeStyle));
        addInt(0, "View Radius", 16, 80, "m", () -> liveCfg.viewRadiusBlocks, v -> liveCfg.viewRadiusBlocks = v, () -> liveCfg.viewRadiusBlocks = defCfg.viewRadiusBlocks);
        addBool(0, "Grass & Dirt Hills", () -> liveCfg.includeGrassAndDirt, v -> liveCfg.includeGrassAndDirt = v, () -> liveCfg.includeGrassAndDirt = defCfg.includeGrassAndDirt);
        addBool(0, "Sand & Gravel Dunes", () -> liveCfg.includeSandAndGravel, v -> liveCfg.includeSandAndGravel = v, () -> liveCfg.includeSandAndGravel = defCfg.includeSandAndGravel);
        addBool(0, "Snow & Ice Slopes", () -> liveCfg.includeSnowAndIce, v -> liveCfg.includeSnowAndIce = v, () -> liveCfg.includeSnowAndIce = defCfg.includeSnowAndIce);
        addBool(0, "Stone & Mountain", () -> liveCfg.includeStoneAndMountain, v -> liveCfg.includeStoneAndMountain = v, () -> liveCfg.includeStoneAndMountain = defCfg.includeStoneAndMountain);

        // Tab 1: Climb & Slide Physics
        addBool(1, "Smooth Walk-Up Hills", () -> liveCfg.smoothWalkUp, v -> liveCfg.smoothWalkUp = v, () -> liveCfg.smoothWalkUp = defCfg.smoothWalkUp);
        addFloat(1, "Climb Speed", 0.50f, 2.00f, "x", () -> liveCfg.climbSpeed, v -> liveCfg.climbSpeed = v, () -> liveCfg.climbSpeed = defCfg.climbSpeed);
        addBool(1, "Climb Hunger Drain", () -> liveCfg.climbHungerDrain, v -> liveCfg.climbHungerDrain = v, () -> liveCfg.climbHungerDrain = defCfg.climbHungerDrain);
        addBool(1, "Enable Slope Sliding", () -> liveCfg.enableSliding, v -> liveCfg.enableSliding = v, () -> liveCfg.enableSliding = defCfg.enableSliding);
        addBool(1, "Auto-Slide Downhill", () -> liveCfg.autoSlideSteep, v -> liveCfg.autoSlideSteep = v, () -> liveCfg.autoSlideSteep = defCfg.autoSlideSteep);
        addFloat(1, "Slide Speed", 0.40f, 2.50f, "x", () -> liveCfg.slideSpeed, v -> liveCfg.slideSpeed = v, () -> liveCfg.slideSpeed = defCfg.slideSpeed);
        addFloat(1, "Snow & Ice Boost", 1.00f, 2.50f, "x", () -> liveCfg.snowSpeedBoost, v -> liveCfg.snowSpeedBoost = v, () -> liveCfg.snowSpeedBoost = defCfg.snowSpeedBoost);

        // Tab 2: Animations & Immersion
        addBool(2, "Climb & Slide Animations", () -> liveCfg.enableAnimations, v -> liveCfg.enableAnimations = v, () -> liveCfg.enableAnimations = defCfg.enableAnimations);
        addFloat(2, "Animation Intensity", 0.25f, 2.00f, "x", () -> liveCfg.animationIntensity, v -> liveCfg.animationIntensity = v, () -> liveCfg.animationIntensity = defCfg.animationIntensity);
        addBool(2, "Footstep Dust & Prints", () -> liveCfg.enableFootprints, v -> liveCfg.enableFootprints = v, () -> liveCfg.enableFootprints = defCfg.enableFootprints);
        addBool(2, "Slide Snow & Dust", () -> liveCfg.enableSlideParticles, v -> liveCfg.enableSlideParticles = v, () -> liveCfg.enableSlideParticles = defCfg.enableSlideParticles);
        addFloat(2, "Slide Sound Volume", 0.00f, 1.00f, "%", () -> liveCfg.slideSoundVolume, v -> liveCfg.slideSoundVolume = v, () -> liveCfg.slideSoundVolume = defCfg.slideSoundVolume);
    }

    private void addBool(int tab, String name, Supplier<Boolean> get, Consumer<Boolean> set, Runnable reset) {
        allRows.add(new OptionRow(tab, name, () -> {
            boolean val = get.get();
            return ButtonWidget.builder(Text.literal(val ? "§aYes" : "§cNo"), b -> {
                set.accept(!val); triggerReload(); rebuildUI();
            }).build();
        }, reset));
    }

    private void addInt(int tab, String name, int min, int max, String suf, Supplier<Integer> get, Consumer<Integer> set, Runnable reset) {
        allRows.add(new OptionRow(tab, name, () -> new IntSlider(min, max, suf, get.get(), set), reset));
    }

    private void addFloat(int tab, String name, float min, float max, String suf, Supplier<Float> get, Consumer<Float> set, Runnable reset) {
        allRows.add(new OptionRow(tab, name, () -> new FloatSlider(min, max, suf, get.get(), set), reset));
    }
    private List<OptionRow> getVisibleRows() {
        List<OptionRow> list = new ArrayList<>();
        for (OptionRow r : allRows) {
            if (r.tab == activeTab) list.add(r);
        }
        return list;
    }

    private void rebuildUI() {
        this.clearChildren();
        int pad = 16;
        int fullW = this.width - pad * 2;
        String[] tabs = {"1. Terrain Slopes", "2. Climb & Slide", "3. Animations & FX"};
        int tabW = (fullW - 8) / 3;

        for (int t = 0; t != 3; t++) {
            final int idx = t;
            ButtonWidget tb = ButtonWidget.builder(Text.literal(tabs[t]), b -> {
                activeTab = idx; scrollOffset = 0; rebuildUI();
            }).dimensions(pad + t * (tabW + 4), 24, tabW, 18).build();
            tb.active = (activeTab != idx);
            this.addDrawableChild(tb);
        }

        List<OptionRow> rows = getVisibleRows();
        int listTop = 50;
        int rowH = 22;
        int maxVisible = Math.max(1, (this.height - 82) / rowH);
        if (scrollOffset > Math.max(0, rows.size() - maxVisible)) scrollOffset = Math.max(0, rows.size() - maxVisible);

        int ctrlX = this.width - pad - 156;
        int resetX = this.width - pad - 44;

        for (int i = 0; i != maxVisible && (i + scrollOffset) != rows.size(); i++) {
            OptionRow r = rows.get(i + scrollOffset);
            int y = listTop + i * rowH;
            ClickableWidget ctrl = r.controlFactory.get();
            ctrl.setPosition(ctrlX, y);
            ctrl.setWidth(108);
            ctrl.setHeight(18);
            this.addDrawableChild(ctrl);

            this.addDrawableChild(ButtonWidget.builder(Text.literal("Reset"), b -> {
                r.onReset.run(); triggerReload(); rebuildUI();
            }).dimensions(resetX, y, 44, 18).build());
        }

        int botY = this.height - 24;
        int botW = Math.min(180, (fullW - 12) / 2);
        this.addDrawableChild(ButtonWidget.builder(Text.literal("Cancel"), b -> {
            liveCfg.copyFrom(backupCfg); triggerReload();
            if (this.client != null) this.client.setScreen(this.parent);
        }).dimensions(this.width / 2 - botW - 4, botY, botW, 18).build());

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Save & Quit"), b -> {
            liveCfg.save(); triggerReload();
            if (this.client != null) this.client.setScreen(this.parent);
        }).dimensions(this.width / 2 + 4, botY, botW, 18).build());
    }

    @Override
    protected void init() { rebuildUI(); }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        List<OptionRow> rows = getVisibleRows();
        int maxVisible = Math.max(1, (this.height - 82) / 22);
        if (rows.size() > maxVisible) {
            scrollOffset = Math.max(0, Math.min(rows.size() - maxVisible, scrollOffset - (int) Math.signum(verticalAmount)));
            rebuildUI();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);
        context.fill(12, 46, this.width - 12, this.height - 28, 0x55000000);
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 9, 0xFFFFFF);

        List<OptionRow> rows = getVisibleRows();
        int maxVisible = Math.max(1, (this.height - 82) / 22);
        for (int i = 0; i != maxVisible && (i + scrollOffset) != rows.size(); i++) {
            OptionRow r = rows.get(i + scrollOffset);
            int y = 50 + i * 22;
            context.drawTextWithShadow(this.textRenderer, r.name, 24, y + 5, 0xE0E0E0);
        }
    }

    @Override
    public void close() {
        liveCfg.save();
        triggerReload();
        if (this.client != null) this.client.setScreen(this.parent);
    }

    private static class IntSlider extends SliderWidget {
        private final int min, max;
        private final String suf;
        private final Consumer<Integer> onChange;

        IntSlider(int min, int max, String suf, int cur, Consumer<Integer> onChange) {
            super(0, 0, 108, 18, Text.empty(), Math.max(0.0, Math.min(1.0, (double) (cur - min) / (max - min))));
            this.min = min; this.max = max; this.suf = suf; this.onChange = onChange;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal("Value: " + Math.round(min + this.value * (max - min)) + suf));
        }

        @Override
        protected void applyValue() {
            onChange.accept((int) Math.round(min + this.value * (max - min)));
            RollingHillsClient.markDirty();
        }
    }

    private static class FloatSlider extends SliderWidget {
        private final float min, max;
        private final String suf;
        private final Consumer<Float> onChange;

        FloatSlider(float min, float max, String suf, float cur, Consumer<Float> onChange) {
            super(0, 0, 108, 18, Text.empty(), Math.max(0.0, Math.min(1.0, (double) (cur - min) / (max - min))));
            this.min = min; this.max = max; this.suf = suf; this.onChange = onChange;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            float val = (float) (min + this.value * (max - min));
            if ("%".equals(suf)) setMessage(Text.literal("Value: " + Math.round(val * 100.0f) + "%"));
            else setMessage(Text.literal(String.format(Locale.ROOT, "Value: %.2f%s", val, suf)));
        }

        @Override
        protected void applyValue() {
            onChange.accept((float) (min + this.value * (max - min)));
            RollingHillsClient.markDirty();
        }
    }
}
