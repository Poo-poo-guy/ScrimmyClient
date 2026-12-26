package com.scrimmy.client.island;

import com.scrimmy.client.module.visual.Island;
import com.scrimmy.client.render.ClientFonts;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;
import java.time.LocalTime;

/** Samples on client ticks, with text/layout retention; rendering only reads prepared data. */
public final class IslandWidgets {
    private final Island module;
    private final String[] values = new String[9];
    public final ClientFonts.RetainedLabel[] labels = new ClientFonts.RetainedLabel[9];
    public final ClientFonts.RetainedLabel[] expandedLabels = new ClientFonts.RetainedLabel[9];
    public final float[] widths = new float[9];
    public final int[] order = new int[9];
    private final boolean[] available = new boolean[9];
    public int count;
    public double peekUntil;
    private boolean keyDown;
    private double sampled, joined = -1;
    private Object world;
    private int revision = -1;
    private final IslandWeather weather = new IslandWeather();
    public IslandWidgets(Island module) { this.module=module; }
    /** Current readout for a widget, or null while it has nothing to show. */
    String text(int index) { return available[index] ? values[index] : null; }
    public void cancelWeather() { weather.cancel(); }
    public void joined(Object level,double now) { world=level; joined=now; }
    public void disconnected() { weather.cancel(); joined=-1; world=null; peekUntil=0; }
    public void tick(Minecraft mc,double now) {
        if(world != mc.level) { world=mc.level; if(world==null) joined=-1; else if(joined<0) joined=now; weather.cancel(); }
        int key=module.peekKey.get();
        boolean down=key>=32 && mc.screen==null && GLFW.glfwGetKey(mc.getWindow().handle(),key)==GLFW.GLFW_PRESS;
        if(down && !keyDown) peekUntil=now+2;
        keyDown=down;
        boolean lookup=module.enabled() && !module.slim() && world!=null && module.widgets[8].get() && module.allowWeather.get() && module.weatherSource.get().equals("Real world");
        weather.tick(lookup,module.location.get(),module.weatherRefresh.get()*60,now);
        boolean reload=revision!=ClientFonts.revision();
        if(now<sampled && !reload) return; sampled=now+.25;
        if(mc.font==null || mc.getOverlay()!=null) return;
        revision=ClientFonts.revision();
        LocalTime time=LocalTime.now();
        int hour=time.getHour(); boolean twelve=module.clockFormat.get().equals("12 hour");
        update(0,(twelve ? Integer.toString(hour%12==0 ? 12 : hour%12) : two(hour))+":"+two(time.getMinute())+(module.clockSeconds.get() ? ":"+two(time.getSecond()) : "")+(twelve ? hour<12 ? " AM" : " PM" : ""),reload);
        update(1,mc.getFps()+" FPS",reload);
        var player=mc.player;
        var info=player==null || mc.getConnection()==null ? null : mc.getConnection().getPlayerInfo(player.getUUID());
        update(2,info==null ? "Ping n/a" : info.getLatency()+" ms",reload);
        update(3,player==null ? "XYZ n/a" : "XYZ "+Math.round(player.getX())+" "+Math.round(player.getY())+" "+Math.round(player.getZ()),reload);
        update(4,player==null ? "Facing n/a" : switch(player.getDirection()) {case NORTH -> "N"; case EAST -> "E"; case SOUTH -> "S"; case WEST -> "W"; default -> "?";},reload);
        String server=mc.getCurrentServer()==null ? world==null ? "No world" : "Singleplayer" : mc.getCurrentServer().name;
        update(5,server.length()>22 ? server.substring(0,19)+"..." : server,reload);
        update(6,"Session "+elapsed(joined<0 ? 0 : (long)(now-joined)),reload);
        int totems=0;
        if(player!=null) {
            // Inventory includes offhand, so do not add it a second time.
            for(int i=0;i<player.getInventory().getContainerSize();i++) {
                var stack=player.getInventory().getItem(i); if(stack.is(Items.TOTEM_OF_UNDYING)) totems+=stack.getCount();
            }
        }
        update(7,"Totems "+totems,reload);
        update(8,module.weatherSource.get().equals("Real world") ? weather.value : mc.level==null ? "Weather n/a" : mc.level.isThundering() ? "Thunder" : mc.level.isRaining() ? "Rain" : "Clear",reload);
        for(int i=0;i<available.length;i++) available[i]=IslandIdleLayout.hasContent(values[i]);
        available[2] &= info!=null && mc.getCurrentServer()!=null;
        available[3] &= player!=null;
        available[4] &= player!=null;
        available[8] &= module.weatherSource.get().equals("Real world") ? lookup : mc.level!=null;
        count=0;
        for(int i=0;i<9;i++) if(module.widgets[i].get() && available[i]) {
            int slot=count++;
            while(slot>0 && module.widgetOrder[order[slot-1]].get()>module.widgetOrder[i].get()) { order[slot]=order[slot-1]; slot--; }
            order[slot]=i;
        }
    }
    /** Retained labels already contain all font metrics, including an in-flight font fade. */
    public void refreshWidths() {
        for(int i=0;i<labels.length;i++) widths[i]=labels[i]==null ? 0 : labels[i].width();
    }
    private void update(int index,String value,boolean reload) {
        if(reload || !value.equals(values[index])) { values[index]=value; labels[index]=ClientFonts.retain(value,false); expandedLabels[index]=ClientFonts.retain(value,false); widths[index]=labels[index].width(); }
    }
    public static String two(int value) { return value<10 ? "0"+value : Integer.toString(value); }
    public static String elapsed(long seconds) { return seconds/3600+":"+two((int)(seconds/60%60))+":"+two((int)(seconds%60)); }
}
