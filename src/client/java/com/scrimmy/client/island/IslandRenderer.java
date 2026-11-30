package com.scrimmy.client.island;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.notification.NotificationAudio;
import com.scrimmy.client.render.*;
import com.scrimmy.client.setting.GradientSetting;
import com.scrimmy.client.theme.UiTokens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Retained content and shapes; glyph preparation happens only on client ticks or posts. */
public final class IslandRenderer {
    private static final IslandQueue.Icon[] DEFAULT_ICONS = IslandQueue.Icon.values();
    private final Island module;
    private final PanelBlur blur = new PanelBlur();
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel[] shapes = new RoundedRenderer.ReusablePanel[12];
    private final Animation width = new Animation(38), height = new Animation(20), radius = new Animation(10), reveal = new Animation();
    private Content current, previous;
    private ClientFonts.RetainedLabel[] counters;
    private ScreenRectangle viewport;
    private int fontRevision = -1;
    private double changedAt, lastTime;
    private IslandQueue.Message shown;
    private static final class Content {
        final String titleText, detailText;
        final IslandQueue.Type type;
        final IslandQueue.Icon icon;
        final ClientFonts.RetainedLabel title, detail;
        Content(IslandQueue.Message message) {
            titleText = message.title; detailText = message.detail; type = message.type; icon = message.icon == null ? DEFAULT_ICONS[message.type.ordinal()] : message.icon;
            title = ClientFonts.retain(titleText, true); detail = ClientFonts.retain(detailText, false);
        }
    }
    public IslandRenderer(Island module) {
        this.module = module;
        for (int i = 0; i < shapes.length; i++) shapes[i] = new RoundedRenderer.ReusablePanel();
    }
    public void clear() {
        current = previous = null; shown = null; lastTime = 0;
        reveal.snap(0); width.snap(38); height.snap(20); radius.snap(10); blur.close();
    }
    public void prepare() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || mc.getOverlay() != null) return;
        int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
        if (viewport == null || viewport.width() != w || viewport.height() != h) viewport = new ScreenRectangle(0, 0, w, h);
        boolean reload = fontRevision != ClientFonts.revision();
        if (reload) {
            counters = new ClientFonts.RetainedLabel[9];
            for (int i = 0; i < counters.length; i++) counters[i] = ClientFonts.retain("+" + i, false);
            fontRevision = ClientFonts.revision(); previous = null;
        }
        IslandQueue.Message message = module.queue.active;
        if (message == null) { shown = null; return; }
        boolean changed = current == null || reload || shown != message || current.type != message.type || current.icon != (message.icon == null ? DEFAULT_ICONS[message.type.ordinal()] : message.icon)
            || !current.titleText.equals(message.title) || !current.detailText.equals(message.detail);
        if (changed) {
            previous = reload ? null : current; current = new Content(message); changedAt = System.nanoTime()*1e-9;
            if (shown != message && module.sound.get()) NotificationAudio.hook().onShown(true);
        }
        shown = message;
    }
    public void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (!module.enabled() || mc.options.hideGui || mc.getOverlay() != null || (!module.screens.get() && mc.screen != null)) return;
        if (viewport == null || viewport.width() != g.guiWidth() || viewport.height() != g.guiHeight()) return;
        boolean active = module.queue.active != null && shown == module.queue.active && current != null;
        boolean idle = module.idle.get().equals("Show small idle pill");
        double now = System.nanoTime()*1e-9, dt = lastTime == 0 ? 0 : now-lastTime; lastTime = now;
        float opacity = Math.clamp(reveal.spring(active || idle ? 1 : 0, dt * module.speed.get(), 20, .86), 0, 1);
        if (!active && !idle && opacity < .001) { previous = current = null; return; }
        double age = now-changedAt;
        boolean compact = active && age > .16;
        boolean expanded = compact && age > .42 && (!current.detailText.isEmpty() || current.type == IslandQueue.Type.PROGRESS);
        float scale = module.scale.get().floatValue();
        float available = Math.max(38, (g.guiWidth()-16)/scale);
        float wanted = compact ? Math.min(available, Math.max(110, Math.max(current.title.width(), expanded ? current.detail.width() : 0)+64)) : 38;
        float w = width.spring(wanted, dt*module.speed.get(), 19, .78);
        float h = height.spring(expanded ? (current.type == IslandQueue.Type.PROGRESS ? 62 : 48) : compact ? 30 : 20, dt*module.speed.get(), 19, .8);
        float r = radius.spring(expanded ? 15 : h/2, dt*module.speed.get(), 19, .82);
        int accent = ScrimmyClient.THEME.accent.get();
        int tint = active ? tint(current.type, accent) : accent;
        boolean glass = module.style.get().equals("Glass");
        if (glass) blur.capture(mc, ScrimmyClient.THEME.blur.get().intValue());
        g.nextStratum(); g.pose().pushMatrix();
        float x = Math.clamp(g.guiWidth()/2f + module.horizontal.get().floatValue(), w*scale/2+4, Math.max(w*scale/2+4, g.guiWidth()-w*scale/2-4));
        float y = Math.min(module.vertical.get().floatValue(), Math.max(0, g.guiHeight()-h*scale-4)) - (1-opacity)*24;
        g.pose().translate(x, y); g.pose().scale(scale, scale);
        int fill = GradientSetting.mix(glass ? ThemeSurfaces.fill() : 0xff171c24, tint, .1f);
        panel.draw(g, Math.round(w), Math.round(h), Math.round(r), alpha(fill, opacity*(glass ? .83f : 1)),
            alpha(tint, opacity*.3f), alpha(0x50000000, opacity), viewport, glass ? blur.texture() : null);
        float blend = Math.clamp((float)((now-changedAt)/.18), 0, 1);
        if (compact && active) {
            if (previous != null && blend < 1) content(g, previous, w, h, opacity*(1-blend), expanded, 0);
            content(g, current, w, h, opacity*blend, expanded, 6);
            if (module.queue.waiting() > 1) counters[module.queue.waiting()].draw(g, w/2-23, 10, alpha(UiTokens.MUTED, opacity), viewport);
        } else if (active) {
            icon(g, current.icon, 0, h/2, alpha(tint, opacity), 0);
        } else {
            shape(g, 0, 0, h/2-2, 4, 4, 2, alpha(tint, opacity));
        }
        if (expanded && current.type == IslandQueue.Type.PROGRESS) {
            shape(g, 10, 0, h-10, Math.round(w-28), 3, 1, alpha(0xff465362, opacity));
            shape(g, 11, -(w-28)*(1-module.queue.active.progress)/2, h-10,
                Math.max(1, Math.round((w-28)*module.queue.active.progress)), 3, 1, alpha(tint, opacity));
        }
        g.pose().popMatrix();
    }
    private void content(GuiGraphics g, Content content, float w, float h, float opacity, boolean expanded, int offset) {
        if (opacity < .001) return;
        int tint = tint(content.type, ScrimmyClient.THEME.accent.get());
        icon(g, content.icon, -w/2+17, 15, alpha(tint, opacity), offset);
        float fit = Math.min(1, (w-66)/Math.max(1, Math.max(content.title.width(), expanded ? content.detail.width() : 0)));
        g.pose().pushMatrix(); g.pose().translate(-w/2+32, 10); g.pose().scale(fit, fit);
        content.title.draw(g, 0, 0, alpha(UiTokens.TEXT, opacity), viewport);
        if (expanded) content.detail.draw(g, 0, 17, alpha(UiTokens.MUTED, opacity), viewport);
        g.pose().popMatrix();
    }
    private void icon(GuiGraphics g, IslandQueue.Icon icon, float x, float y, int color, int offset) {
        g.pose().pushMatrix(); g.pose().translate(x,y);
        switch (icon) {
            case INFO -> { shape(g,offset,0,-4,2,2,1,color); shape(g,offset+1,0,0,2,5,1,color); }
            case CHECK -> { line(g,offset,-3,1,4,-.7f,color); line(g,offset+1,1,-1,8,.7f,color); }
            case ALERT -> { shape(g,offset,0,-5,2,6,1,color); shape(g,offset+1,0,3,2,2,1,color); }
            case CROSS -> { line(g,offset,0,-1,10,.78f,color); line(g,offset+1,0,-1,10,-.78f,color); }
            case PROGRESS -> { shape(g,offset,-4,-2,2,4,1,color); shape(g,offset+1,0,-4,2,6,1,color); shape(g,offset+2,4,-6,2,8,1,color); }
        }
        g.pose().popMatrix();
    }
    private void line(GuiGraphics g,int slot,float x,float y,int length,float angle,int color) {
        g.pose().pushMatrix(); g.pose().translate(x,y); g.pose().rotate(angle);
        shape(g,slot,0,-1,length,2,1,color); g.pose().popMatrix();
    }
    private void shape(GuiGraphics g,int slot,float x,float y,int w,int h,int r,int color) {
        g.pose().pushMatrix(); g.pose().translate(x,y); shapes[slot].draw(g,w,h,r,color,0,0,viewport); g.pose().popMatrix();
    }
    private static int tint(IslandQueue.Type type,int accent) {
        return GradientSetting.mix(accent, switch(type) { case INFO -> 0xff80bbef; case SUCCESS -> 0xff77d7a1; case WARNING -> 0xffe9c576; case DANGER -> 0xffed8790; case PROGRESS -> accent; }, .55f);
    }
    private static int alpha(int color,float opacity) { return (Math.clamp(Math.round((color>>>24)*opacity),0,255)<<24)|(color&0xffffff); }
}
