package com.scrimmy.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.scrimmy.client.ScrimmyClient;
import com.scrimmy.client.setting.GradientSetting;
import com.scrimmy.client.theme.GlassStyle;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

public final class RoundedRenderer {
    private static final int FILL = 0, SELECTION = 1, SHADOW = 2, RIM = 3;
    private static final VertexFormat FORMAT = VertexFormat.builder()
        .add("Position", VertexFormatElement.POSITION).add("Color", VertexFormatElement.COLOR)
        .add("UV0", VertexFormatElement.UV0).add("UV1", VertexFormatElement.UV1)
        .add("UV2", VertexFormatElement.UV2).build();
    private static final RenderPipeline SOLID = pipeline(false);
    private static final RenderPipeline GLASS = pipeline(true);

    private static final List<Shape> SHAPES = new ArrayList<>();
    private static int used;
    private static ScreenRectangle viewport;
    public static void beginFrame() { used = 0; }
    private static Shape next(GuiGraphics g) {
        if (viewport == null || viewport.width() != g.guiWidth() || viewport.height() != g.guiHeight())
            viewport = new ScreenRectangle(0, 0, g.guiWidth(), g.guiHeight());
        if (used == SHAPES.size()) SHAPES.add(new Shape());
        Shape shape = SHAPES.get(used++);
        shape.pose.set(g.pose()); shape.scissorArea = g.scissorStack.peek(); shape.bounds = viewport;
        return shape;
    }
    private RoundedRenderer() {}

    /** Submits many subpixel dots in one render element using the rounded panel shader. */
    public static final class DotBatch implements GuiElementRenderState {
        private final Matrix3x2f pose = new Matrix3x2f();
        private float[] centers = new float[0];
        private int[] styles = new int[0];
        private ScreenRectangle clip;
        private int count;

        public void reserve(int capacity) {
            if (capacity <= centers.length / 2) return;
            int size = Math.max(capacity, centers.length);
            centers = Arrays.copyOf(centers, size * 2);
            styles = Arrays.copyOf(styles, size * 3);
        }

        public void begin(GuiGraphics g, ScreenRectangle clip) {
            count = 0;
            pose.set(g.pose());
            this.clip = clip;
        }

        public void fill(float x, float y, int diameter, int color) { add(x, y, diameter, color, FILL); }
        public void glow(float x, float y, int diameter, int color) { add(x, y, diameter, color, SHADOW); }
        public void ring(float x, float y, int diameter, int color) { add(x, y, diameter, color, SELECTION); }

        private void add(float x, float y, int diameter, int color, int kind) {
            if (color >>> 24 == 0) return;
            centers[count * 2] = x;
            centers[count * 2 + 1] = y;
            styles[count * 3] = diameter;
            styles[count * 3 + 1] = color;
            styles[count * 3 + 2] = kind;
            count++;
        }

        public void submit(GuiGraphics g) {
            if (count > 0) g.guiRenderState.submitGuiElement(this);
        }

        @Override public RenderPipeline pipeline() { return SOLID; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
        @Override public ScreenRectangle scissorArea() { return clip; }
        @Override public ScreenRectangle bounds() { return clip; }

        @Override public void buildVertices(VertexConsumer vertices) {
            for (int i = 0; i < count; i++) {
                int diameter = styles[i * 3], color = styles[i * 3 + 1], kind = styles[i * 3 + 2];
                float x = centers[i * 2], y = centers[i * 2 + 1];
                float edge = diameter / 2f + (kind == SHADOW ? GlassStyle.SHADOW_SPREAD : 1);
                vertex(vertices, x, y, -edge, -edge, diameter, color, kind);
                vertex(vertices, x, y, -edge, edge, diameter, color, kind);
                vertex(vertices, x, y, edge, edge, diameter, color, kind);
                vertex(vertices, x, y, edge, -edge, diameter, color, kind);
            }
        }

        private void vertex(VertexConsumer vertices, float x, float y, float dx, float dy, int diameter, int color, int kind) {
            vertices.addVertexWith2DPose(pose, x + dx, y + dy).setColor(color).setUv(dx, dy)
                    .setUv1(diameter, diameter).setUv2(diameter * 8, kind);
        }
    }

    /** Reusable glass-style panel for moving world labels. Its owner keeps one instance per marker. */
    public static final class ReusablePanel {
        private final PanelShape shadow = new PanelShape();
        private final PanelShape fill = new PanelShape();
        private final PanelShape rim = new PanelShape();

        public void surface(GuiGraphics g, int width, int height, int radius, double opacity,
                            ScreenRectangle viewport, TextureSetup texture) {
            surface(g, width, height, radius, opacity, ScrimmyClient.THEME.opacity.get(), viewport, texture);
        }

        public void surface(GuiGraphics g, int width, int height, int radius, double opacity, double tintOpacity,
                            ScreenRectangle viewport, TextureSetup texture) {
            surface(g, width, height, radius, opacity, tintOpacity, 1, viewport, texture);
        }

        public void surface(GuiGraphics g, int width, int height, int radius, double opacity, double tintOpacity,
                            float shadowStrength, ScreenRectangle viewport, TextureSetup texture) {
            float alpha = (float) opacity;
            shadow.update(g, width, height, radius, shadowColor(alpha * shadowStrength), SHADOW, viewport, null);
            int weight = texture == null ? 0 : ThemeSurfaces.blurWeight(tintOpacity);
            fill.update(g, width, height, radius, GlassStyle.alpha(ThemeSurfaces.tint(), alpha), weight,
                    viewport, weight == 0 ? null : texture);
            rim.update(g, width, height, radius, rimColor(alpha), RIM, viewport, null);
        }

        public void fill(GuiGraphics g, int width, int height, int radius, int color, ScreenRectangle viewport) {
            fill.update(g, width, height, radius, color, FILL, viewport, null);
        }

        public void outline(GuiGraphics g, int width, int height, int radius, int color, ScreenRectangle viewport) {
            rim.update(g, width, height, radius, color, SELECTION, viewport, null);
        }

        private static final class PanelShape implements GuiElementRenderState {
            private final Matrix3x2f pose = new Matrix3x2f();
            private int width, height, radius, color, kind;
            private ScreenRectangle viewport;
            private TextureSetup texture = TextureSetup.noTexture();
            void update(GuiGraphics g, int width, int height, int radius, int color, int kind,
                        ScreenRectangle viewport, TextureSetup texture) {
                if (width <= 0 || height <= 0 || color >>> 24 == 0) return;
                this.width = width;
                this.height = height;
                this.radius = clampRadius(radius, width, height);
                this.color = color;
                this.kind = kind;
                this.viewport = viewport;
                this.texture = texture == null ? TextureSetup.noTexture() : texture;
                pose.set(g.pose());
                g.guiRenderState.submitGuiElement(this);
            }
            @Override public RenderPipeline pipeline() { return texture == TextureSetup.noTexture() ? SOLID : GLASS; }
            @Override public TextureSetup textureSetup() { return texture; }
            @Override public ScreenRectangle scissorArea() { return viewport; }
            // A conservative cached viewport avoids constructing a moving rectangle each frame.
            @Override public ScreenRectangle bounds() { return viewport; }
            @Override public void buildVertices(VertexConsumer vertices) {
                int pad = texture == TextureSetup.noTexture() && kind == SHADOW ? GlassStyle.SHADOW_SPREAD : 1;
                vertex(vertices, -width / 2f - pad, -pad);
                vertex(vertices, -width / 2f - pad, height + pad);
                vertex(vertices, width / 2f + pad, height + pad);
                vertex(vertices, width / 2f + pad, -pad);
            }
            private void vertex(VertexConsumer vertices, float x, float y) {
                vertices.addVertexWith2DPose(pose, x, y).setColor(color).setUv(x, y - height / 2f)
                    .setUv1(width, height).setUv2(radius * 16, kind);
            }
        }
    }

    private static RenderPipeline pipeline(boolean glass) {
        RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("scrimmyclient", glass ? "pipeline/glass" : "pipeline/rounded"))
            .withVertexShader(Identifier.fromNamespaceAndPath("scrimmyclient", "core/rounded"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("scrimmyclient", "core/rounded"))
            .withVertexFormat(FORMAT, VertexFormat.Mode.QUADS).withDepthWrite(false);
        if (glass) builder.withSampler("Sampler0").withShaderDefine("GLASS");
        else builder.withShaderDefine("BORDER_WIDTH", GlassStyle.BORDER_WIDTH)
                .withShaderDefine("BORDER_TOP", GlassStyle.BORDER_TOP)
                .withShaderDefine("BORDER_BOTTOM", GlassStyle.BORDER_BOTTOM)
                .withShaderDefine("TOP_HIGHLIGHT", GlassStyle.TOP_HIGHLIGHT)
                .withShaderDefine("HIGHLIGHT_DEPTH", GlassStyle.HIGHLIGHT_DEPTH)
                .withShaderDefine("SHADOW_FALLOFF", GlassStyle.SHADOW_FALLOFF);
        return RenderPipelines.register(builder.build());
    }

    public static void surface(GuiGraphics g, int x, int y, int width, int height, int radius,
                               float opacity, TextureSetup texture) {
        surface(g, x, y, width, height, radius, opacity, texture, 1);
    }

    public static void surface(GuiGraphics g, int x, int y, int width, int height, int radius,
                               float opacity, TextureSetup texture, float blurMix) {
        TextureSetup none = TextureSetup.noTexture();
        // The shadow shader cuts out the panel interior using the same origin as the fill.
        submit(g, x, y, width, height, radius, shadowColor(opacity), SHADOW, none);
        int weight = texture == null ? 0 : ThemeSurfaces.blurWeight(ScrimmyClient.THEME.opacity.get(), blurMix);
        submit(g, x, y, width, height, radius, GlassStyle.alpha(ThemeSurfaces.tint(), opacity), weight,
                weight == 0 ? none : texture);
        submit(g, x, y, width, height, radius, rimColor(opacity), RIM, none);
    }

    private static int shadowColor(float opacity) {
        return GlassStyle.alpha(0xff000000, opacity * GlassStyle.SHADOW_OPACITY * ScrimmyClient.THEME.shadow.get().floatValue());
    }

    private static int rimColor(float opacity) {
        int glow = Math.round(ScrimmyClient.THEME.glow.get().floatValue() * 255);
        return GlassStyle.alpha(0xff000000 | glow << 16, opacity);
    }

    public static void rounded(GuiGraphics g, int x, int y, int width, int height, int radius, int color) {
        submit(g, x, y, width, height, radius, color, FILL, TextureSetup.noTexture());
    }

    public static void rounded(GuiGraphics g, int x, int y, int width, int height, int radius, int color,
                               ScreenRectangle clip) {
        submit(g, x, y, width, height, radius, color, FILL, TextureSetup.noTexture(), clip);
    }

    public static void outline(GuiGraphics g, int x, int y, int width, int height, int radius, int color) {
        submit(g, x, y, width, height, radius, color, SELECTION, TextureSetup.noTexture());
    }

    public static void outline(GuiGraphics g, int x, int y, int width, int height, int radius, int color,
                               ScreenRectangle clip) {
        submit(g, x, y, width, height, radius, color, SELECTION, TextureSetup.noTexture(), clip);
    }

    /** Each gradient segment shares the full bar's SDF coordinates, avoiding seams at stops. */
    public static void gradient(GuiGraphics g, int x, int y, int w, int h, int radius, List<GradientSetting.Stop> stops, float opacity) {
        if (w <= 0 || h <= 0) return;
        for (int i = 0; i <= stops.size(); i++) {
            float left = i == 0 ? x - 1 : x + (float)stops.get(i - 1).position() * w;
            float right = i == stops.size() ? x + w + 1 : x + (float)stops.get(i).position() * w;
            if (right <= left) continue;
            int a = stops.get(Math.max(0, i - 1)).color(), b = stops.get(Math.min(stops.size() - 1, i)).color();
            a = ((int)((a >>> 24) * opacity) << 24) | (a & 0xffffff);
            b = ((int)((b >>> 24) * opacity) << 24) | (b & 0xffffff);
            Shape shape = next(g);
            shape.set(TextureSetup.noTexture(), x, y, w, h, Math.min(radius, Math.min(w, h) / 2), a, 0, 1, left, right, b);
            g.guiRenderState.submitGuiElement(shape);
        }
    }

    private static void submit(GuiGraphics g, int x, int y, int w, int h, int radius, int color, int kind, TextureSetup texture) {
        submit(g, x, y, w, h, radius, color, kind, texture, g.scissorStack.peek());
    }

    private static void submit(GuiGraphics g, int x, int y, int w, int h, int radius, int color, int kind,
                               TextureSetup texture, ScreenRectangle clip) {
        if (w <= 0 || h <= 0 || (color >>> 24) == 0) return;
        if (clip != null && (clip.width() <= 0 || clip.height() <= 0)) return;
        int r = clampRadius(radius, w, h);
        int padding = texture == TextureSetup.noTexture() && kind == SHADOW ? GlassStyle.SHADOW_SPREAD : 1;
        Shape shape = next(g);
        shape.scissorArea = clip;
        shape.set(texture, x, y, w, h, r, color, kind, padding, x - padding, x + w + padding, color);
        g.guiRenderState.submitGuiElement(shape);
    }

    private static int clampRadius(int radius, int width, int height) {
        return Math.clamp(radius, 0, Math.min(width, height) / 2);
    }

    /** Retained until frame consumption. Conservative viewport bounds require no moving rectangles. */
    private static final class Shape implements GuiElementRenderState {
        private final Matrix3x2f pose = new Matrix3x2f();
        private TextureSetup textureSetup;
        private int x, y, width, height, radius, color, kind, padding, endColor;
        private float left, right;
        private ScreenRectangle scissorArea, bounds;
        void set(TextureSetup texture, int x, int y, int width, int height, int radius, int color,
                 int kind, int padding, float left, float right, int endColor) {
            this.textureSetup = texture; this.x = x; this.y = y; this.width = width; this.height = height;
            this.radius = radius; this.color = color; this.kind = kind; this.padding = padding;
            this.left = left; this.right = right; this.endColor = endColor;
        }
        @Override public RenderPipeline pipeline() { return textureSetup == TextureSetup.noTexture() ? SOLID : GLASS; }
        @Override public TextureSetup textureSetup() { return textureSetup; }
        @Override public ScreenRectangle scissorArea() { return scissorArea; }
        @Override public ScreenRectangle bounds() { return bounds; }
        @Override public void buildVertices(VertexConsumer vertices) {
            vertex(vertices, left, y - padding);
            vertex(vertices, left, y + height + padding);
            vertex(vertices, right, y + height + padding);
            vertex(vertices, right, y - padding);
        }
        private void vertex(VertexConsumer vertices, float px, float py) {
            // UV0 carries local SDF coordinates; integer attributes carry per-shape constants.
            vertices.addVertexWith2DPose(pose, px, py).setColor(px == left ? color : endColor)
                .setUv(px - x - width * 0.5f, py - y - height * 0.5f)
                .setUv1(width, height).setUv2(radius * 16, kind);
        }
    }
}
