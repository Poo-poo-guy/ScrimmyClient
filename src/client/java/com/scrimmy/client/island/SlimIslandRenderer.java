package com.scrimmy.client.island;

import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.animation.Animation;
import com.scrimmy.client.animation.AnimationClock;
import com.scrimmy.client.gui.HudEditorScreen;
import com.scrimmy.client.hud.HudLayout;
import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.render.ClientFonts;
import com.scrimmy.client.render.PanelBlur;
import com.scrimmy.client.render.RoundedRenderer;
import com.scrimmy.client.theme.GlassStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.resources.Identifier;

/**
 * The Slim strip: logo on the left, live readouts on the right. A message takes over the
 * readout side and the strip stretches to fit it. Text is retained until it changes.
 */
public final class SlimIslandRenderer {
    private static final int HEIGHT = 18, PADDING = 8, TOP = 5;
    private static final int LOGO_HEIGHT = 9, DIVIDER_SPACE = 15, DIVIDER_HEIGHT = 8;
    private static final int TEXT_HEIGHT = 10, ITEM_GAP = 13, UNIT_GAP = 3;
    private static final int DOT = 4, DOT_GAP = 6, DETAIL_GAP = 6, REEL_GAP = 9;
    private static final int MAX_MESSAGE = 360;
    private static final float SLIDE = 7;

    private final Island module;
    private final PanelBlur blur = new PanelBlur();
    private final RoundedRenderer.ReusablePanel panel = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel divider = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel progressTrack = new RoundedRenderer.ReusablePanel();
    private final RoundedRenderer.ReusablePanel progressFill = new RoundedRenderer.ReusablePanel();
    private final IslandLogo logo = new IslandLogo(
            Identifier.fromNamespaceAndPath("scrimmyclient", "textures/gui/scrimmy_mark.png"));
    private final Animation width = new Animation(), visibility = new Animation();
    private final Animation notice = new Animation(), mix = new Animation(1);
    private final Item[] items = new Item[Island.STRIP_ITEMS.length];
    private final Item[] shownItems = new Item[Island.STRIP_ITEMS.length];
    private final RoundedRenderer.ReusablePanel[] separators = new RoundedRenderer.ReusablePanel[Island.STRIP_ITEMS.length];
    private int itemCount;
    private float itemsWidth;
    private ClientFonts.RetainedLabel brand;
    private HudLayout.Element placement;
    private int fontRevision = -1, messageLimit;
    private IslandQueue.Message shown;
    private Content current, previous;
    private double shownAt;
    private float progress;

    public SlimIslandRenderer(Island module) {
        this.module = module;
        for (int i = 0; i < separators.length; i++) separators[i] = new RoundedRenderer.ReusablePanel();
    }

    public void initialize() {
        placement = HudLayout.register("islandStrip", "Island Strip", this::defaultBounds, true);
    }

    private void defaultBounds(HudLayout.Bounds bounds, int sw, int sh) {
        float scale = module.scale.get().floatValue();
        float w = Math.max(width.value(), restingWidth()) * scale, h = HEIGHT * scale;
        bounds.set((sw - w) / 2, TOP, w, h);
    }

    public void clear() {
        shown = null;
        current = previous = null;
        width.snap(0);
        visibility.snap(0);
        notice.snap(0);
        mix.snap(1);
        blur.close();
    }

    public void prepare() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || mc.getWindow() == null || mc.getOverlay() != null) return;
        boolean reload = fontRevision != ClientFonts.revision();
        if (reload) {
            fontRevision = ClientFonts.revision();
            brand = ClientFonts.retain("Scrimmy", true);
            logo.prepare();
        }
        prepareItems(reload);

        float scale = module.scale.get().floatValue();
        int limit = Math.clamp((int) ((mc.getWindow().getGuiScaledWidth() - 16) / scale) - (int) Math.ceil(leadWidth()) - 2 * PADDING,
                40, MAX_MESSAGE);
        boolean reflow = reload || limit != messageLimit;
        messageLimit = limit;

        IslandQueue.Message message = module.queue.active;
        if (message == null) {
            shown = null;
            if (reflow) current = previous = null;
            return;
        }
        double now = System.nanoTime() * 1e-9;
        boolean newMessage = shown != message;
        if (newMessage) shownAt = now;
        boolean hint = message.extras != null && message.extras.hintVisible()
                && (message.detail.isBlank() || now - shownAt >= 1.65);
        String detail = hint ? message.extras.hint() : message.detail;
        if (reflow || newMessage || current == null || !current.matches(message, detail, hint)) {
            // A detail that only counts or updates is swapped in place; a new headline rolls over.
            boolean roll = !reflow && current != null && notice.value() > .01f
                    && (newMessage || current.type != message.type || current.hint != hint
                    || !current.rawTitle.equals(message.title) || current.reels != message.reels);
            if (roll) {
                previous = current;
                mix.snap(0);
            } else if (reflow || current == null) previous = null;
            current = new Content(message, detail, hint, limit, fontRevision);
        }
        shown = message;
    }

    private void prepareItems(boolean reload) {
        itemCount = 0;
        itemsWidth = 0;
        for (int i = 0; i < items.length; i++) {
            if (!module.stripItems[i].get()) continue;
            int widget = Island.STRIP_ITEMS[i];
            String text = module.idleWidgets.text(widget);
            if (text == null) continue;
            if (items[i] == null || reload || !items[i].raw.equals(text)) items[i] = new Item(widget, text);
            if (itemCount > 0) itemsWidth += ITEM_GAP;
            itemsWidth += items[i].width;
            shownItems[itemCount++] = items[i];
        }
    }

    private float logoWidth() {
        return switch (module.logo.get()) {
            case "Off" -> 0;
            case "Image" -> logo.ready ? LOGO_HEIGHT * logo.aspect : brandWidth();
            default -> brandWidth();
        };
    }

    private float brandWidth() { return brand == null ? 0 : brand.width(); }

    /** The logo and its divider; content starts after this. */
    private float leadWidth() {
        float w = logoWidth();
        return w == 0 ? 0 : w + DIVIDER_SPACE;
    }

    private float restingWidth() {
        float content = itemCount == 0 ? logoWidth() : leadWidth() + itemsWidth;
        return Math.max(HEIGHT, content + 2 * PADDING);
    }

    public void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        boolean editing = mc.screen instanceof HudEditorScreen;
        if (!module.enabled() || mc.options.hideGui || mc.getOverlay() != null
                || (!module.screens.get() && mc.screen != null && !editing)) return;
        if (fontRevision != ClientFonts.revision()) prepare();
        if (brand == null) return;

        boolean active = shown != null && shown == module.queue.active && current != null;
        double dt = AnimationClock.UI.delta() * module.slimSpeed.get();
        boolean empty = itemCount == 0 && logoWidth() == 0;
        boolean visible = active || editing || (!module.slimHideIdle.get() && !empty);
        float opacity = Math.clamp(animate(visibility, visible ? 1 : 0, dt, 18, 1), 0, 1);
        float message = Math.clamp(animate(notice, active ? 1 : 0, dt, 17, 1), 0, 1);
        float roll = Math.clamp(animate(mix, 1, dt, 17, 1), 0, 1);
        if (roll > .995f) previous = null;

        float lead = logoWidth() == 0 ? 0 : leadWidth();
        float target = active ? lead + current.width + 2 * PADDING : restingWidth();
        if (width.value() <= 0) width.snap(target);
        float w = animate(width, target, dt, 19, .84);
        if (opacity < .005f) return;

        float scale = Math.min(module.scale.get().floatValue(), (g.guiWidth() - 4) / Math.max(1, w));
        float x = g.guiWidth() / 2f, y = TOP;
        int panelWidth = Math.round(w);
        if (placement != null && placement.customized()) {
            var bounds = placement.place(g.guiWidth(), g.guiHeight(), panelWidth * scale, HEIGHT * scale);
            x = bounds.x + bounds.width / 2;
            y = bounds.y;
            scale *= bounds.scale;
        }
        y -= (1 - opacity) * (HEIGHT / 2f + 4);

        int radius = Math.round(HEIGHT / 2f * module.slimRoundness.get().floatValue() / 100);
        int override = module.slimAccent.get();
        int accent = override >>> 24 == 0 ? GlassStyle.accent() : 0xff000000 | override;
        boolean glass = module.style.get().equals("Glass");
        if (glass) blur.capture(mc);
        else blur.close();

        ScreenRectangle screen = new ScreenRectangle(0, 0, g.guiWidth(), g.guiHeight());
        int left = (int) Math.floor(x - panelWidth * scale / 2), right = (int) Math.ceil(x + panelWidth * scale / 2);
        ScreenRectangle clip = new ScreenRectangle(left, (int) Math.floor(y), right - left, (int) Math.ceil(HEIGHT * scale));

        g.nextStratum();
        g.pose().pushMatrix().translate(x, y).scale(scale, scale);
        panel.surface(g, panelWidth, HEIGHT, radius, opacity * module.slimBackground.get().floatValue() / 100,
                ScrimmyClient.THEME.opacity.get(), .42f, screen, glass ? blur.texture() : null);
        g.nextStratum();

        float start = -panelWidth / 2f + PADDING;
        drawLogo(g, start, accent, opacity, clip);
        float content = start + lead;
        if (lead > 0 && (itemCount > 0 || message > 0)) {
            // With no readouts the divider only belongs to messages.
            float shownDivider = itemCount > 0 ? 1 : message;
            dot(g, divider, content - (DIVIDER_SPACE + 1) / 2f, (HEIGHT - DIVIDER_HEIGHT) / 2f, 1, DIVIDER_HEIGHT, 0,
                    GlassStyle.alpha(0x2effffff, opacity * shownDivider), screen);
        }
        float textY = (HEIGHT - TEXT_HEIGHT) / 2f;
        // The readouts leave before the message arrives, so the two never overlap.
        float resting = Math.clamp(1 - message * 2.2f, 0, 1);
        if (resting > 0) drawItems(g, content, textY - SLIDE * (1 - resting), opacity * resting, clip);

        float arriving = Math.clamp(message * 1.6f - .6f, 0, 1);
        if (current != null && arriving > 0) {
            float offset = active ? SLIDE * (1 - arriving) : -SLIDE * (1 - arriving);
            if (previous != null) {
                float leaving = Math.clamp(1 - roll * 2, 0, 1);
                drawMessage(g, previous, content, textY - SLIDE * (1 - leaving), accent, opacity * arriving * leaving, clip);
                float entering = Math.clamp(roll * 2 - 1, 0, 1);
                drawMessage(g, current, content, textY + SLIDE * (1 - entering), accent, opacity * arriving * entering, clip);
            } else drawMessage(g, current, content, textY + offset, accent, opacity * arriving, clip);

            if (active && arriving > .5f && shown.extras != null) {
                shown.extras.shown();
                if (current.hint) shown.extras.hintShown();
            }
            if (current.type == IslandQueue.Type.PROGRESS) drawProgress(g, panelWidth, radius, accent, opacity * arriving, active, screen);
        }
        g.pose().popMatrix();
    }

    private void drawLogo(GuiGraphics g, float x, int accent, float opacity, ScreenRectangle clip) {
        if (module.logo.get().equals("Off")) return;
        boolean tint = module.logoTint.get();
        if (module.logo.get().equals("Image") && logo.ready)
            logo.draw(g, x, (HEIGHT - LOGO_HEIGHT) / 2f, LOGO_HEIGHT, GlassStyle.alpha(tint ? accent : 0xffffffff, opacity), clip);
        else brand.draw(g, x, (HEIGHT - TEXT_HEIGHT) / 2f, GlassStyle.alpha(tint ? accent : GlassStyle.TEXT, opacity), clip);
    }

    private void drawItems(GuiGraphics g, float x, float y, float opacity, ScreenRectangle clip) {
        int bright = GlassStyle.alpha(GlassStyle.TEXT, opacity), muted = GlassStyle.alpha(GlassStyle.MUTED, opacity * .72f);
        for (int i = 0; i < itemCount; i++) {
            Item item = shownItems[i];
            if (i > 0) dot(g, separators[i], x - ITEM_GAP / 2f - 1, y + TEXT_HEIGHT / 2f - 1, 2, 2, 1,
                    GlassStyle.alpha(0x50ffffff, opacity), clip);
            item.first.draw(g, x, y, item.mutedFirst ? muted : bright, clip);
            if (item.second != null) item.second.draw(g, x + item.first.width() + UNIT_GAP, y, item.mutedFirst ? bright : muted, clip);
            x += item.width + ITEM_GAP;
        }
    }

    private void drawMessage(GuiGraphics g, Content content, float x, float y, int accent, float opacity, ScreenRectangle clip) {
        if (opacity < .005f) return;
        dot(g, content.dot, x, y + (TEXT_HEIGHT - DOT) / 2f, DOT, DOT, DOT / 2,
                GlassStyle.alpha(content.dotColor(accent), opacity), clip);
        x += DOT + DOT_GAP;
        content.title.draw(g, x, y, GlassStyle.alpha(GlassStyle.TEXT, opacity), clip);
        x += content.title.width();
        if (content.reels != null) {
            g.pose().pushMatrix().translate(x + REEL_GAP, 0);
            content.reels.draw(g, y, TEXT_HEIGHT, opacity, System.nanoTime() * 1e-9, clip);
            g.pose().popMatrix();
        } else if (content.detail != null)
            content.detail.draw(g, x + DETAIL_GAP, y, GlassStyle.alpha(GlassStyle.MUTED, opacity), clip);
    }

    private void drawProgress(GuiGraphics g, int w, int radius, int accent, float opacity, boolean active, ScreenRectangle screen) {
        if (active) progress = shown.reels == null ? shown.progress : shown.reels.progress(System.nanoTime() * 1e-9);
        int span = w - 2 * Math.max(PADDING, radius);
        if (span <= 0) return;
        dot(g, progressTrack, -span / 2f, HEIGHT - 2.5f, span, 1, 0, GlassStyle.alpha(0x30ffffff, opacity), screen);
        int filled = Math.round(span * progress);
        dot(g, progressFill, -span / 2f, HEIGHT - 2.5f, filled, 1, 0, GlassStyle.alpha(accent, opacity), screen);
    }

    /** Fill a small shape by its left edge. */
    private static void dot(GuiGraphics g, RoundedRenderer.ReusablePanel shape, float x, float y, int w, int h,
                            int radius, int color, ScreenRectangle clip) {
        g.pose().pushMatrix().translate(x + w / 2f, y);
        shape.fill(g, w, h, radius, color, clip);
        g.pose().popMatrix();
    }

    private static float animate(Animation animation, float target, double dt, double frequency, double damping) {
        if (!ScrimmyClient.THEME.animations.get()) animation.snap(target);
        return animation.spring(target, dt, frequency, damping);
    }

    /** One readout, split so the number reads brighter than its unit. */
    private static final class Item {
        final String raw;
        final ClientFonts.RetainedLabel first, second;
        final boolean mutedFirst;
        final float width;

        Item(int widget, String text) {
            raw = text;
            // FPS and ping end in a unit; coordinates and totems start with a name.
            mutedFirst = widget == 3 || widget == 7;
            int split = mutedFirst ? text.indexOf(' ') : widget == 1 || widget == 2 ? text.lastIndexOf(' ') : -1;
            String head = split < 0 ? text : text.substring(0, split);
            String tail = split < 0 ? null : text.substring(split + 1);
            first = ClientFonts.retain(head, false);
            second = tail == null ? null : ClientFonts.retain(tail, false);
            float natural = first.width() + (second == null ? 0 : UNIT_GAP + second.width());
            // Reserve every digit at zero width so a changing number does not twitch the strip.
            float steady = ClientFonts.widthExact(head.replaceAll("\\d", "0"))
                    + (tail == null ? 0 : UNIT_GAP + ClientFonts.widthExact(tail.replaceAll("\\d", "0")));
            width = Math.max(natural, steady);
        }
    }

    private static final class Content {
        final String rawTitle, rawDetail;
        final IslandQueue.Type type;
        final int tint;
        final boolean hint;
        final IslandReels reels;
        final RoundedRenderer.ReusablePanel dot = new RoundedRenderer.ReusablePanel();
        final ClientFonts.RetainedLabel title, detail;
        final float width;

        Content(IslandQueue.Message message, String rawDetail, boolean hint, int limit, int fontRevision) {
            rawTitle = message.title;
            this.rawDetail = rawDetail;
            type = message.type;
            tint = message.tint;
            this.hint = hint;
            reels = message.reels;
            String headline = singleLine(rawTitle), rest = singleLine(rawDetail);
            if (headline.isEmpty()) {
                headline = rest;
                rest = "";
            }
            int budget = Math.max(0, limit - DOT - DOT_GAP);
            // Keep room for the detail, but let the headline use whatever the detail does not need.
            int reserved = rest.isEmpty() || reels != null ? 0 : Math.min(budget / 2, ClientFonts.width(rest) + DETAIL_GAP);
            title = ClientFonts.retain(ClientFonts.fit(headline, budget - reserved, true), true);
            String fitted = reels != null ? "" : ClientFonts.fit(rest, budget - (int) Math.ceil(title.maxWidth()) - DETAIL_GAP, false);
            detail = fitted.isEmpty() ? null : ClientFonts.retain(fitted, false);
            float extra = 0;
            if (reels != null) {
                reels.prepare(fontRevision);
                extra = REEL_GAP + reels.width();
            } else if (detail != null) extra = DETAIL_GAP + detail.maxWidth();
            width = DOT + DOT_GAP + title.maxWidth() + extra;
        }

        boolean matches(IslandQueue.Message message, String detail, boolean showHint) {
            return type == message.type && tint == message.tint && hint == showHint && reels == message.reels
                    && rawTitle.equals(message.title) && rawDetail.equals(detail);
        }

        int dotColor(int accent) {
            if (tint != 0) return tint;
            return switch (type) {
                case SUCCESS -> 0xff77d7a1;
                case WARNING -> 0xffe9c576;
                case DANGER -> 0xffed8790;
                case INFO, PROGRESS -> accent;
            };
        }

        private static String singleLine(String text) {
            if (text.length() > 160) {
                int end = Character.isHighSurrogate(text.charAt(159)) ? 159 : 160;
                text = text.substring(0, end) + "…";
            }
            return text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').strip();
        }
    }
}
