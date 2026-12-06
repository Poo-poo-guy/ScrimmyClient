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
import com.scrimmy.client.setting.ModeSetting;
import com.scrimmy.client.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

public final class Fortune extends Module {
    private static final String SOURCE = IslandManager.FORTUNE;
    private static final String TITLE = "Fortune of the day";
    private static final long JOIN_DELAY = 2_000_000_000L;
    private final BooleanSetting oncePerDay = add(new BooleanSetting("oncePerDay", "Once per day", true));
    private final NumberSetting displayTime = add(new NumberSetting("displayTime", "Display time (s)", 5, 2, 20, .5));
    private final BooleanSetting rarityGlow = add(new BooleanSetting("rarityGlow", "Rarity glow", true));
    private final ModeSetting luckyRollHint = add(new ModeSetting("luckyRollHint", "Lucky Roll hint",
            "Sometimes", "Never", "Sometimes", "Always"));
    private final LuckyRoll luckyRoll;
    private LocalDate lastShown;
    private long joinedAt;
    private int lastHint = -1;
    private boolean pending, posted, shown, hintChanged;

    public Fortune(LuckyRoll luckyRoll) {
        super(SOURCE, "Show a playful fortune when you join a world", Category.VISUAL);
        this.luckyRoll = luckyRoll;
        oncePerDay.tooltip("Show at most one fortune per local calendar day. Turn off to show one on every join.");
        displayTime.tooltip("How long the fortune stays on screen.");
        rarityGlow.tooltip("Highlight Rare and Legendary fortunes using LuckyRoll's rarity colors.");
        luckyRollHint.tooltip("Sometimes shows the bound roll key on one in four eligible fortunes.");
    }

    @Override public void initialize() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            pending = enabled();
            if (pending) joinedAt = System.nanoTime();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> cancel());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> savePresentation());
    }

    @Override public void onTick(Minecraft client) {
        savePresentation();
        if (!pending || System.nanoTime() - joinedAt < JOIN_DELAY || client.player == null || client.level == null
                || client.font == null || client.getOverlay() != null || client.screen != null || client.options.hideGui) return;
        pending = false;
        if (!due(LocalDate.now())) return;
        boolean island = IslandManager.enabled();
        if (island && IslandManager.deliveryToken(SOURCE) < 0) return;

        var random = ThreadLocalRandom.current();
        FortuneText.Pick fortune = FortuneText.pick(random);
        int tint = rarityGlow.get() ? fortune.glow() : 0;
        int key = luckyRoll.enabled() ? luckyRoll.rollKey() : -1;
        int hintIndex = pickHint(random, key, luckyRoll.hasTarget());
        MessageDetails details = hintIndex < 0 ? new MessageDetails(null, () -> shown = true)
                : new MessageDetails(FortuneText.hint(hintIndex,
                        InputConstants.Type.KEYSYM.getOrCreate(key).getDisplayName().getString()),
                        () -> shown = true,
                        () -> luckyRoll.enabled() && luckyRoll.rollKey() == key && !luckyRoll.hasTarget()
                                && !luckyRollHint.get().equals("Never"),
                        () -> {
                            lastHint = hintIndex;
                            hintChanged = true;
                        });
        posted = true;
        if (island) {
            IslandManager.postVisual(SOURCE, SOURCE, IslandQueue.Type.INFO, TITLE, fortune.text(),
                    IslandManager.INFO_PRIORITY, displayTime.get(), tint, null, details);
        } else {
            NotificationCenter.message(this, TITLE, fortune.text(), displayTime.get(), tint, details);
        }
    }

    boolean due(LocalDate day) { return !oncePerDay.get() || !day.equals(lastShown); }

    int pickHint(RandomGenerator random, int key, boolean targetActive) {
        if (key < 0 || targetActive || luckyRollHint.get().equals("Never")) return -1;
        if (luckyRollHint.get().equals("Sometimes") && random.nextInt(4) != 0) return -1;
        return FortuneText.pickHint(random, lastHint);
    }

    private void savePresentation() {
        if (!shown && !hintChanged) return;
        boolean save = hintChanged;
        hintChanged = false;
        if (shown) {
            shown = false;
            LocalDate today = LocalDate.now();
            if (!today.equals(lastShown)) {
                lastShown = today;
                save = true;
            }
        }
        if (save) ScrimmyClient.CONFIG.save();
    }

    @Override protected void onDisable() { cancel(); }

    private void cancel() {
        pending = false;
        savePresentation();
        if (!posted) return;
        posted = false;
        IslandManager.dismiss(SOURCE, SOURCE);
        NotificationCenter.dismiss(this);
    }

    @Override public JsonObject extraConfig() {
        JsonObject json = new JsonObject();
        if (lastShown != null) json.addProperty("lastShown", lastShown.toString());
        if (lastHint >= 0) json.addProperty("lastHint", lastHint);
        return json;
    }

    @Override public void extraConfig(JsonObject json) {
        lastHint = -1;
        var hint = json.get("lastHint");
        if (hint != null && hint.isJsonPrimitive() && hint.getAsJsonPrimitive().isNumber()) {
            try {
                lastHint = hint.getAsInt();
            } catch (NumberFormatException ignored) {
                // A malformed hint index does not affect the saved date.
            }
        }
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
