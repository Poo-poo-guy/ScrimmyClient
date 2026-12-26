package com.scrimmy.client.island;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/** One retained, linearly sampled logo quad. Missing or invalid resources use the text fallback. */
public final class IslandLogo implements GuiElementRenderState {
    public static final Identifier ID=Identifier.fromNamespaceAndPath("scrimmyclient","textures/gui/scrimmy_logo.png");
    private final Matrix3x2f pose=new Matrix3x2f();
    private final Identifier id;
    private TextureSetup texture;
    private ScreenRectangle viewport;
    private float width,height;
    private int color;
    public float aspect=1;
    public boolean ready;
    public IslandLogo() { this(ID); }
    public IslandLogo(Identifier id) { this.id=id; }
    public void prepare() {
        ready=false;
        Minecraft mc=Minecraft.getInstance();
        var resource=mc.getResourceManager().getResource(id);
        if(resource.isEmpty()) return;
        try(var stream=resource.get().open(); var image=NativeImage.read(stream)) {
            aspect=(float)image.getWidth()/image.getHeight();
            var loaded=mc.getTextureManager().getTexture(id);
            texture=TextureSetup.singleTexture(loaded.getTextureView(),RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            ready=true;
        } catch(Exception ignored) { texture=null; }
    }
    public void draw(GuiGraphics g,float x,float y,float height,int color,ScreenRectangle viewport) {
        if(!ready || (color>>>24)==0) return;
        this.viewport=viewport; this.height=height; width=height*aspect; this.color=color;
        pose.set(g.pose()).translate(x,y); g.guiRenderState.submitGuiElement(this);
    }
    @Override public RenderPipeline pipeline() { return RenderPipelines.GUI_TEXTURED; }
    @Override public TextureSetup textureSetup() { return texture; }
    @Override public ScreenRectangle scissorArea() { return viewport; }
    @Override public ScreenRectangle bounds() { return viewport; }
    @Override public void buildVertices(VertexConsumer v) {
        v.addVertexWith2DPose(pose,0,0).setUv(0,0).setColor(color);
        v.addVertexWith2DPose(pose,0,height).setUv(0,1).setColor(color);
        v.addVertexWith2DPose(pose,width,height).setUv(1,1).setColor(color);
        v.addVertexWith2DPose(pose,width,0).setUv(1,0).setColor(color);
    }
}
