package com.scrimmy.client.module;

import com.scrimmy.client.module.combat.AutoTotem;
import com.scrimmy.client.module.client.PacketLab;
import com.scrimmy.client.module.client.RtpMapper;
import com.scrimmy.client.module.visual.HitParticles;
import com.scrimmy.client.module.visual.TypingAnimation;
import com.scrimmy.client.module.visual.BlockESPModule;
import com.scrimmy.client.module.visual.CustomSky;
import com.scrimmy.client.module.visual.reflections.Reflections;
import com.scrimmy.client.module.visual.AntiVanish;
import com.scrimmy.client.module.visual.LogoutGhosts;
import com.scrimmy.client.module.visual.LuckyRoll;
import com.scrimmy.client.module.visual.Fortune;
import com.scrimmy.client.module.visual.Freecam;
import com.scrimmy.client.module.basefinding.ActivityInspector;
import com.scrimmy.client.module.basefinding.Basefinding;
import com.scrimmy.client.module.basefinding.CaveAnalyzer;
import com.scrimmy.client.module.basefinding.DrillTrail;
import com.scrimmy.client.module.basefinding.SoundFinder;
import com.scrimmy.client.module.basefinding.ActivityLog;
import com.scrimmy.client.module.basefinding.ActivityV2;
import com.scrimmy.client.seedlab.SeedLab;
import net.minecraft.client.Minecraft;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.EnumMap;
import java.util.Map;

public final class ModuleManager {
    private final List<Module> modules = new ArrayList<>();
    private final List<Module> modulesView = Collections.unmodifiableList(modules);
    private final Map<Category, List<Module>> categories = new EnumMap<>(Category.class);
    private final Map<Category, List<Module>> categoryViews = new EnumMap<>(Category.class);
    private Module.ToggleListener toggleListener = (module, enabled, source) -> {};
    public void onToggle(Module.ToggleListener listener) { toggleListener = listener; }
    public ModuleManager() {
        for (Category category : Category.values()) {
            List<Module> entries = new ArrayList<>();
            categories.put(category, entries);
            categoryViews.put(category, Collections.unmodifiableList(entries));
        }
        register(new AutoTotem());
        register(new com.scrimmy.client.module.visual.Island());
        register(new HitParticles());
        register(new TypingAnimation());
        register(new BlockESPModule());
        register(new AntiVanish());
        register(new LogoutGhosts());
        register(new Freecam());
        register(new CustomSky());
        register(new Reflections());
        LuckyRoll luckyRoll = new LuckyRoll();
        register(luckyRoll);
        register(new Fortune(luckyRoll));
        register(new Basefinding());
        register(new com.scrimmy.client.module.basefinding.ChunkFinderV2());
        register(new DrillTrail());
        register(new ActivityInspector());
        register(new SoundFinder());
        register(new ActivityLog());
        register(new CaveAnalyzer());
        register(new ActivityV2());
        register(new PacketLab());
        register(new SeedLab());
        register(new RtpMapper());
    }
    private void register(Module module) {
        module.onToggle((changed, enabled, source) -> toggleListener.changed(changed, enabled, source));
        modules.add(module);
        categories.get(module.category()).add(module);
    }
    public <T extends Module> T find(Class<T> type) {
        for (Module module : modules) if (type.isInstance(module)) return type.cast(module);
        return null;
    }
    public List<Module> all() { return modulesView; }
    public List<Module> in(Category category) { return categoryViews.get(category); }
    public void tick(Minecraft client) {
        for (Module module : modules) if (module.enabled()) module.onTick(client);
    }
}
