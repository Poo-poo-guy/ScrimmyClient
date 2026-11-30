package com.scrimmy.client.island;

import com.scrimmy.client.module.visual.Island;
import net.minecraft.client.gui.GuiGraphics;

/** HUD and screen hooks own mutually exclusive render paths. */
public final class IslandHud {
    private IslandHud() {}
    public static void render(GuiGraphics graphics) {
        Island module = IslandManager.module();
        if (module != null && module.enabled()) module.renderer.render(graphics);
    }
}
