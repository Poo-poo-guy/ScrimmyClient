package com.scrimmy.client.gui;

import com.scrimmy.client.module.Module;
import java.util.Map;

/** Short card copy keyed by the module registry's existing names. */
final class ModuleDescriptions {
    private static final Map<String, String> SUMMARIES = Map.ofEntries(
            Map.entry("AutoTotem", "Keep a totem in your offhand."),
            Map.entry("Island", "Show module events in a glass HUD bar."),
            Map.entry("HitParticles", "Add particles when a hit lands."),
            Map.entry("TypingAnimation", "Animate text as you type."),
            Map.entry("BlockESP", "Highlight selected blocks through terrain."),
            Map.entry("AntiVanish", "Flag nearby spectators and missing tab entries."),
            Map.entry("LogoutGhosts", "Mark where players last logged out."),
            Map.entry("Freecam", "Move the camera independently through blocks."),
            Map.entry("ChunkFinder", "Estimate base locations from amethyst growth."),
            Map.entry("ChunkFinder V2", "Rank chunks by signs of player activity."),
            Map.entry("DrillTrail", "Follow mined tunnels toward new leads."),
            Map.entry("ActivityV2", "Guess where players are from old mobs."),
            Map.entry("SoundFinder", "Locate tracked sounds through terrain."),
            Map.entry("ActivityLog", "Keep a history of nearby activity."),
            Map.entry("CaveAnalyzer", "Find caves with room to glide."));

    private ModuleDescriptions() {}

    static String forModule(Module module) {
        return SUMMARIES.getOrDefault(module.name(), module.description());
    }
}
