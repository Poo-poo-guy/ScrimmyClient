package com.scrimmy.client;

import com.scrimmy.client.config.ConfigStore;
import com.scrimmy.client.gui.ClickGui;
import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.module.ModuleManager;
import com.scrimmy.client.module.client.RtpMapper;
import com.scrimmy.client.theme.Theme;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

public final class ScrimmyClient implements ClientModInitializer {
    public static final Theme THEME = new Theme();
    public static final ModuleManager MODULES = new ModuleManager();
    public static final ConfigStore CONFIG = new ConfigStore(THEME, MODULES);
    private final RtpMapper rtpMapper = MODULES.find(RtpMapper.class);
    private final Map<Integer, Boolean> lastKeys = new HashMap<>();
    private final Set<Integer> sampledKeys = new HashSet<>(), pressedKeys = new HashSet<>();

    @Override public void onInitializeClient() {
        com.scrimmy.client.notification.NotificationAudio.initialize();
        CONFIG.load();
        var resources = net.fabricmc.fabric.api.resource.v1.ResourceLoader.get(net.minecraft.server.packs.PackType.CLIENT_RESOURCES);
        var uiReload = net.minecraft.resources.Identifier.fromNamespaceAndPath("scrimmyclient", "ui");
        resources.registerReloader(uiReload, (net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
            com.scrimmy.client.render.PanelBlur.release();
            com.scrimmy.client.render.ClientFonts.reload();
        });
        resources.addReloaderOrdering(net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys.Client.FONTS, uiReload);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            com.scrimmy.client.render.PanelBlur.release();
            com.scrimmy.client.render.ClientFonts.close();
        });
        MODULES.all().forEach(Module::initialize);
        MODULES.onToggle(com.scrimmy.client.notification.NotificationCenter::moduleToggled);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft client) {
        if (client.getWindow() == null) return;
        sampledKeys.clear(); pressedKeys.clear();
        int guiKey = CONFIG.guiKey();
        int hudEditorKey = CONFIG.hudEditorKey();
        if (pressed(client, hudEditorKey) && client.screen == null && client.level != null)
            client.setScreen(new HudEditorScreen(CONFIG));
        if (pressed(client, guiKey) && client.screen == null) client.setScreen(new ClickGui(THEME, MODULES, CONFIG));
        for (Module module : MODULES.all()) {
            int key = module.keybind();
            if (key >= 0 && key != guiKey && pressed(client, key) && client.screen == null) module.onKeybindPressed(client);
        }
        MODULES.tick(client);
        if (pressed(client, rtpMapper.mapKey()) && client.screen == null && client.level != null)
            rtpMapper.openMap(client);
        com.scrimmy.client.notification.NotificationCenter.tick();
        com.scrimmy.client.notification.NotificationAudio.flush();
        CONFIG.tick();
    }

    private boolean pressed(Minecraft client, int key) {
        if (key < 0 || key > GLFW.GLFW_KEY_LAST) return false;
        if (!sampledKeys.add(key)) return pressedKeys.contains(key);
        boolean down = GLFW.glfwGetKey(client.getWindow().handle(), key) == GLFW.GLFW_PRESS;
        boolean wasDown = lastKeys.getOrDefault(key, false);
        lastKeys.put(key, down);
        if (down && !wasDown) pressedKeys.add(key);
        return down && !wasDown;
    }
}
