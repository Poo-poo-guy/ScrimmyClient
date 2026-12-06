package com.scrimmy.client.notification;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.hud.MessageDetails;
import com.scrimmy.client.module.Module;

import net.minecraft.client.Minecraft;

/** Input sources annotate toggles; the sole enabled-state hook delivers them here after the real change. */
public final class NotificationCenter {
    public static final ToastQueue TOASTS = new ToastQueue();
    private NotificationCenter() {}
    public static NotificationSettings settings() { return ScrimmyClient.THEME.notifications; }
    public static void sound(NotificationSound sound) { TOASTS.sound(sound); }
    public static void moduleToggled(Module module, boolean enabled, Module.ToggleSource source) {
        NotificationSettings settings = settings();
        if (!settings.enabled.get()) { TOASTS.clearToggles(); return; }
        if (settings.source.get().equals("Keybind only") && source != Module.ToggleSource.KEYBIND) return;
        TOASTS.show(module, module.name(), enabled, System.nanoTime() * 1e-9, settings.duration.get(), settings.selectedStyle());
    }
    public static void message(Object identity, String title, String detail, double duration, int tint) {
        message(identity, title, detail, duration, tint, null);
    }
    public static void message(Object identity, String title, String detail, double duration, int tint, MessageDetails extras) {
        TOASTS.showMessage(identity, title, detail, System.nanoTime() * 1e-9, duration, tint, extras);
    }
    public static void dismiss(Object identity) { TOASTS.dismiss(identity); }
    public static void tick() {
        if (!settings().enabled.get()) {
            TOASTS.clearToggles();
            if (TOASTS.size() == 0 && TOASTS.waiting() == 0) return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.font != null && mc.getOverlay() == null) NotificationRenderer.prepare();
    }
}
