package com.scrimmy.client.module.visual;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.fortune.FortuneText;
import com.scrimmy.client.hud.MessageDetails;
import com.scrimmy.client.island.IslandManager;
import com.scrimmy.client.island.IslandQueue;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.notification.NotificationCenter;
import com.scrimmy.client.setting.BooleanSetting;
import com.scrimmy.client.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.concurrent.ThreadLocalRandom;

public final class Fortune extends Module {
    private static final String SOURCE = IslandManager.FORTUNE;
    private static final String TITLE = "Fortune of the day";
    private static final long JOIN_DELAY = 2_000_000_000L;
    private final BooleanSetting oncePerDay = add(new BooleanSetting("oncePerDay", "Once per day", true));
    private final NumberSetting displayTime = add(new NumberSetting("displayTime", "Display time (s)", 5, 2, 20, .5));
    private final BooleanSetting rarityGlow = add(new BooleanSetting("rarityGlow", "Rarity glow", true));
    private final LuckyRoll luckyRoll;
    private LocalDate lastShown;
    private long joinedAt;
    private boolean pending, posted, shown;

    public Fortune(LuckyRoll luckyRoll) {
        super(SOURCE, "Show a playful fortune when you join a world", Category.VISUAL);
        this.luckyRoll = luckyRoll;
        oncePerDay.tooltip("Show at most one fortune per local calendar day. Turn off to show one on every join.");
        displayTime.tooltip("How long the fortune stays on screen.");
        rarityGlow.tooltip("Highlight Rare and Legendary fortunes using LuckyRoll's rarity colors.");
    }

    @Override public void initialize() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            pending = enabled();
            if (pending) joinedAt = System.nanoTime();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cancel());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveShownDate());
    }

    @Override public void onTick(Minecraft client) {
        saveShownDate();
        if (!pending || System.nanoTime() - joinedAt < JOIN_DELAY || client.player == null || client.level == null
                || client.font == null || client.getOverlay() != null || client.screen != null || client.options.hideGui) return;
        pending = false;
        if (!due(LocalDate.now())) return;
        boolean island = IslandManager.enabled();
        if (island && IslandManager.deliveryToken(SOURCE) < 0) return;

        FortuneText.Pick fortune = FortuneText.pick(ThreadLocalRandom.current());
        int tint = rarityGlow.get() ? fortune.glow() : 0;
        int key = luckyRoll.enabled() ? luckyRoll.rollKey() : -1;
        String hint = key < 0 ? null
                : "Feeling lucky? Press " + InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString() + ".";
        MessageDetails details = new MessageDetails(hint, () -> shown = true);
        posted = true;
        if (island) {
            IslandManager.postVisual(SOURCE, SOURCE, IslandQueue.Type.INFO, TITLE, fortune.text(),
                    IslandManager.INFO_PRIORITY, displayTime.get(), tint, null, details);
        } else {
            NotificationCenter.message(this, TITLE, fortune.text(), displayTime.get(), tint, details);
        }
    }

    boolean due(LocalDate day) { return !oncePerDay.get() || !day.equals(lastShown); }

    private void saveShownDate() {
        if (!shown) return;
        shown = false;
        LocalDate today = LocalDate.now();
        if (!today.equals(lastShown)) {
            lastShown = today;
            ScrimmyClient.CONFIG.save();
        }
    }

    @Override protected void onDisable() { cancel(); }

    private void cancel() {
        pending = false;
        saveShownDate();
        if (!posted) return;
        posted = false;
        IslandManager.dismiss(SOURCE, SOURCE);
        NotificationCenter.dismiss(this);
    }

    @Override public JsonObject extraConfig() {
        JsonObject json = new JsonObject();
        if (lastShown != null) json.addProperty("lastShown", lastShown.toString());
        return json;
    }

    @Override public void extraConfig(JsonObject json) {
        lastShown = null;
        var date = json.get("lastShown");
        if (date == null || !date.isJsonPrimitive() || !date.getAsJsonPrimitive().isString()) return;
        try {
            lastShown = LocalDate.parse(date.getAsString());
        } catch (DateTimeParseException ignored) {
            // An invalid date leaves the next join eligible.
        }
    }
}
