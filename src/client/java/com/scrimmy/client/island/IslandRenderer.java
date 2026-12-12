package com.scrimmy.client.island;

import com.scrimmy.client.setting.GradientSetting;
import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.hud.HudLayout;
import com.scrimmy.client.hud.MessageDetails;
import com.scrimmy.client.theme.GlassStyle;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.notification.NotificationAudio;
import com.scrimmy.client.render.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Retained content and shapes; glyph preparation happens only on client ticks or posts. */
public final class IslandRenderer {
    private static final IslandQueue.Icon[] DEFAULT_ICONS = IslandQueue.Icon.values();
    private final Island module;
    private HudLayout.Element placement;
    private final PanelBlur blur = new PanelBlur();
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel glow = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel[] shapes = new RoundedRenderer.ReusablePanel[12];
    private final Animation width = new Animation(38), height = new Animation(20), radius = new Animation(10), reveal = new Animation();
    private final IslandLogo logo = new IslandLogo();
    private ClientFonts.RetainedLabel brand;
    private final Animation notification = new Animation();
    private final Animation detailReveal = new Animation();
    private final IslandIdleLayout idleLayout = new IslandIdleLayout();
    private Content current, previous;
    private ClientFonts.RetainedLabel[] counters;
    private ScreenRectangle viewport;
    private int fontRevision = -1;
    private double changedAt, lastTime;
    private float lastProgress;
    private boolean peekLayout;
    private IslandQueue.Message shown;
    private static final class Content {
        final String key, titleText, detailText;
        final IslandQueue.Type type;
        final IslandQueue.Icon icon;
        final int tint;
        final IslandReels reels;
        final MessageDetails extras;
        final ClientFonts.RetainedLabel title, detail, hint;
        Content(IslandQueue.Message message, int fontRevision) {
            key = message.key;
            titleText = message.title; detailText = message.detail; type = message.type; icon = message.icon == null ? DEFAULT_ICONS[message.type.ordinal()] : message.icon;
            tint = message.tint; reels = message.reels; extras = message.extras;
            title = ClientFonts.retain(titleText, true);
            detail = reels == null ? ClientFonts.retain(detailText, false) : null;
            hint = extras == null || extras.hint() == null ? null : ClientFonts.retain(extras.hint(), false);
            if (reels != null) reels.prepare(fontRevision);
        }
        boolean hintVisible() { return hint != null && extras.hintVisible(); }
        float detailWidth() {
            if (reels != null) return reels.width();
            return Math.max(detail.width(), hintVisible() ? hint.width() : 0);
        }
    }
    public IslandRenderer(Island module) {
        this.module = module;
        for (int i = 0; i < shapes.length; i++) shapes[i] = new RoundedRenderer.ReusablePanel();
    }
    public void initialize() {
        placement = HudLayout.register("island", "Island", this::defaultBounds, true);
    }
    private void defaultBounds(HudLayout.Bounds bounds, int sw, int sh) {
        float scale = module.scale.get().floatValue();
        float w = Math.round(width.value()) * scale, h = Math.round(height.value()) * scale;
        bounds.set(defaultCenter(sw, w, scale, shown != null || notification.value() > .001) - w / 2,
                defaultTop(sh, h), w, h);
    }
    private float defaultCenter(int sw, float w, float scale, boolean active) {
        float offset = module.horizontal.get().floatValue();
        return active ? Math.clamp(sw / 2f + offset, w / 2 + 4, Math.max(w / 2 + 4, sw - w / 2 - 4))
                : IslandIdleLayout.anchor(sw, offset, scale);
    }
    private float defaultTop(int sh, float h) {
        return Math.min(module.vertical.get().floatValue(), Math.max(0, sh - h - 4));
    }
    public void clear() {
        current = previous = null; shown = null; lastTime = 0;
        notification.snap(0); detailReveal.snap(0); reveal.snap(0); width.snap(38); height.snap(20); radius.snap(10); blur.close();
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
            brand = ClientFonts.retain("Scrimmy",true); logo.prepare();
        }
        module.idleWidgets.refreshWidths();
        idleLayout.update(logoWidth(), module.idleWidgets.widths, module.idleWidgets.order, module.idleWidgets.count);
        IslandQueue.Message message = module.queue.active;
        if (message == null) { shown = null; return; }
        boolean changed = current == null || reload || shown != message || current.type != message.type || current.icon != (message.icon == null ? DEFAULT_ICONS[message.type.ordinal()] : message.icon)
            || current.tint != message.tint || current.reels != message.reels || current.extras != message.extras
            || !current.titleText.equals(message.title) || !current.detailText.equals(message.detail);
        if (changed) {
            previous = reload ? null : current; current = new Content(message, fontRevision); changedAt = System.nanoTime()*1e-9;
            if (shown != message && !message.silent && module.sound.get()) NotificationAudio.hook().onShown(true);
        }
        shown = message;
    }
    public void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (!module.enabled() || mc.options.hideGui || mc.getOverlay() != null || (!module.screens.get() && mc.screen != null && !(mc.screen instanceof HudEditorScreen))) return;
        if (viewport == null || viewport.width() != g.guiWidth() || viewport.height() != g.guiHeight()) return;
        boolean active = module.queue.active != null && shown == module.queue.active && current != null;
        boolean idle = module.idle.get().equals("Always visible");
        double now = System.nanoTime()*1e-9, dt = lastTime == 0 ? 0 : now-lastTime; lastTime = now;
        boolean peek = now < module.idleWidgets.peekUntil;
        float notice = Math.clamp(notification.spring(active ? 1 : 0, dt*module.speed.get(),22,1),0,1);
        float opacity = Math.clamp(reveal.spring(active || idle || peek ? 1 : 0, dt * module.speed.get(), 20, .86), 0, 1);
        if (!active && !idle && !peek && opacity < .001) { previous = current = null; return; }
        double age = now-changedAt;
        boolean compact = active;
        boolean reelResult = compact && previous != null && previous.reels != null
                && previous.key.equals(current.key) && current.type == IslandQueue.Type.SUCCESS;
        boolean expanded = compact && (reelResult || age > (current.reels == null ? .42 : .10))
                && (!current.detailText.isEmpty() || current.type == IslandQueue.Type.PROGRESS);
        float scale = module.scale.get().floatValue();
        float available = Math.max(38, (g.guiWidth()-16)/scale);
        float messageWidth = compact ? Math.min(available, Math.max(110, Math.max(current.title.width(), expanded ? current.detailWidth() : 0)+64)) : 38;
        idleLayout.select(now, module.rotateSeconds.get());
        float anchor = IslandIdleLayout.anchor(g.guiWidth(), module.horizontal.get().floatValue(), scale);
        boolean moved = placement.customized();
        float idleWidth = Math.min(moved ? available : IslandIdleLayout.available(g.guiWidth(),anchor,scale),
                idleLayout.width(module.display.get().equals("Rotate"),peek));
        float wanted = idleWidth*(1-notice)+messageWidth*notice;
        float w = width.spring(wanted, dt*module.speed.get(), 19, .78);
        float notificationHeight = expanded ? (current.type == IslandQueue.Type.PROGRESS || current.hintVisible() ? 62 : 48) : 30;
        float idleHeight = peek ? 34+module.idleWidgets.count*17 : 30;
        float h = height.spring(idleHeight*(1-notice)+notificationHeight*notice, dt*module.speed.get(), 19, .8);
        float r = radius.spring(Math.min(h / 2, GlassStyle.radius(GlassStyle.LARGE)), dt*module.speed.get(), 19, .82);
        int accent = GlassStyle.accent();
        int tint = active ? tint(current, accent) : accent;
        boolean glass = module.style.get().equals("Glass");
        if (glass) blur.capture(mc);
        else blur.close();
        g.nextStratum(); g.pose().pushMatrix();
        float x, y;
        float slide = (1 - opacity) * 24;
        if (moved) {
            var bounds = placement.place(g.guiWidth(), g.guiHeight(), Math.round(w) * scale, Math.round(h) * scale);
            x = bounds.x + bounds.width / 2;
            y = Math.max(0, bounds.y - slide);
            scale *= bounds.scale;
        } else {
            x = active || notice > .001 ? defaultCenter(g.guiWidth(), w * scale, scale, true) : anchor;
            y = defaultTop(g.guiHeight(), h * scale) - slide;
        }
        g.pose().translate(x, y); g.pose().scale(scale, scale);
        panel.surface(g, Math.round(w), Math.round(h), Math.round(r), opacity, viewport, blur.texture());
        if (active && current.tint != 0) {
            glow.outline(g, Math.round(w), Math.round(h), Math.round(r), alpha(tint, .36f * opacity * notice), viewport);
        }
        float blend = Math.clamp((float)((now-changedAt)/.18), 0, 1);
        if(peek) peekLayout=true; else if(h<30.05f) peekLayout=false;
        idleContent(g,w,h,opacity*(1-notice),peekLayout);
        float contentOpacity = opacity*notice;
        float details = Math.clamp(detailReveal.spring(expanded ? 1 : 0,dt*module.speed.get(),22,1),0,1);
        if (compact && active) {
            if (previous != null && blend < 1) content(g, previous, w, h, contentOpacity*(1-blend), details, 0, now);
            content(g, current, w, h, contentOpacity*blend, details, 6, now);
            if (current.extras != null && contentOpacity * blend * details > .2f) current.extras.shown();
            if (module.queue.waiting() > 1) counters[module.queue.waiting()].draw(g, w/2-23, 10, alpha(GlassStyle.MUTED, opacity), viewport);
        } else if (current != null && notice > .001) {
            content(g,current,w,h,contentOpacity,details,6,now);
        }
        if (active) lastProgress = current.reels == null ? module.queue.active.progress : current.reels.progress(now);
        if (details > .001 && notice > .001 && current != null && current.type == IslandQueue.Type.PROGRESS) {
            shape(g, 10, 0, h-10, Math.round(w-28), 3, 1, alpha(GlassStyle.TRACK, contentOpacity*details));
            shape(g, 11, -(w-28)*(1-lastProgress)/2, h-10,
                Math.max(1, Math.round((w-28)*lastProgress)), 3, 1, alpha(tint, contentOpacity*details));
        }
        g.pose().popMatrix();
    }
    private void content(GuiGraphics g, Content content, float w, float h, float opacity, float details, int offset, double now) {
        if (opacity < .001) return;
        int tint = tint(content, GlassStyle.accent());
        icon(g, content.icon, -w/2+17, 15, alpha(tint, opacity), offset);
        float fit = Math.min(1, Math.max(1,w-66)/Math.max(1, Math.max(content.title.width(), details > .001 ? content.detailWidth() : 0)));
        g.pose().pushMatrix(); g.pose().translate(-w/2+32, 10); g.pose().scale(fit, fit);
        content.title.draw(g, 0, 0, alpha(GlassStyle.TEXT, opacity), viewport);
        if (details > .001) {
            if (content.reels != null) content.reels.draw(g, 23, opacity * details, now, viewport);
            else {
                int detailColor = alpha(GlassStyle.MUTED, opacity * details);
                content.detail.draw(g, 0, 17, detailColor, viewport);
                if (detailColor >>> 24 != 0 && content.hintVisible()) {
                    content.hint.draw(g, 0, 31, detailColor, viewport);
                    content.extras.hintShown();
                }
            }
        }
        g.pose().popMatrix();
    }
    private float logoWidth() {
        return module.logo.get().equals("Off") ? 0 : module.logo.get().equals("Image") && logo.ready ? 18*logo.aspect : brand.width();
    }
    private void idleContent(GuiGraphics g,float w,float h,float opacity,boolean peek) {
        if(opacity<.001 || brand==null) return;
        IslandWidgets widgets=module.idleWidgets;
        boolean rotate=module.display.get().equals("Rotate");
        float natural=idleLayout.contentWidth(rotate,peek);
        float fit=Math.min(1,Math.max(1,w-2*IslandIdleLayout.PADDING)/Math.max(1,natural));
        g.pose().pushMatrix(); g.pose().translate(-natural*fit/2,0); g.pose().scale(fit,fit);
        float lw=logoWidth(); int accent=GlassStyle.accent();
        if(lw>0) {
            if(module.logo.get().equals("Image") && logo.ready) logo.draw(g,0,6,18,alpha(module.logoTint.get() ? accent : 0xffffffff,opacity),viewport);
            else brand.draw(g,0,10,alpha(accent,opacity),viewport);
        }
        float expansion=peek ? Math.clamp((h-30)/(4+widgets.count*17),0,1) : 0;
        int selected=idleLayout.selected();
        float transition=idleLayout.transition();
        for(int i=0;i<widgets.count;i++) {
            int index=widgets.order[i]; if(widgets.labels[index]==null) continue;
            float a=opacity;
            if(rotate && widgets.count>1) {
                if(i==selected) a*=transition;
                else if(i==(selected+widgets.count-1)%widgets.count && widgets.count>1) a*=1-transition;
                else continue;
            }
            widgets.labels[index].draw(g,idleLayout.widgetX(i,rotate),10,alpha(GlassStyle.TEXT,a*(1-expansion)),viewport);
        }
        if(expansion>.001) for(int i=0;i<widgets.count;i++) {
            var label=widgets.expandedLabels[widgets.order[i]];
            if(label!=null) label.draw(g,0,10+expansion*(22+i*17),alpha(GlassStyle.TEXT,opacity*expansion),viewport);
        }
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
        g.pose().pushMatrix(); g.pose().translate(x,y); shapes[slot].fill(g,w,h,r,color,viewport); g.pose().popMatrix();
    }
    private static int tint(Content content, int accent) {
        if (content.tint != 0) return content.tint;
        return GradientSetting.mix(accent, switch(content.type) { case INFO -> accent; case SUCCESS -> 0xff77d7a1; case WARNING -> 0xffe9c576; case DANGER -> 0xffed8790; case PROGRESS -> accent; }, .55f);
    }
    private static int alpha(int color,float opacity) { return (Math.clamp(Math.round((color>>>24)*opacity),0,255)<<24)|(color&0xffffff); }
}
