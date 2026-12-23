package com.scrimmy.client.island;

import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.packetlab.PacketLabSession;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** HUD and screen hooks own mutually exclusive render paths. */
public final class IslandHud {
    private IslandHud() {}
    public static boolean usesSlim() {
        Island module = IslandManager.module();
        return module != null && module.slim();
    }

    public static void render(GuiGraphics graphics) {
        Island module = IslandManager.module();
        if (module == null) return;
        if (module.enabled()) {
            if (module.slim()) module.slimRenderer.render(graphics);
            else module.renderer.render(graphics);
        }
        var recording = PacketLabSession.active();
        if (recording == null || !recording.recording() || module.sourceToken(IslandManager.PACKET_LAB) < 0) return;
        var client = Minecraft.getInstance();
        if (client.options.hideGui || client.getOverlay() != null || (!module.screens.get() && client.screen != null)) return;
        graphics.nextStratum();
        RoundedRenderer.rounded(graphics, 6, 6, 83, 16, GlassStyle.radius(GlassStyle.SMALL), GlassStyle.ROW);
        RoundedRenderer.rounded(graphics, 11, 12, 4, 4, 2, GlassStyle.accent());
        ClientFonts.draw(graphics, "PacketLab REC", 19, 10, GlassStyle.TEXT);
    }
}
