package com.scrimmy.client.module.visual;

import com.google.gson.JsonObject;
import com.scrimmy.client.island.*;
import com.scrimmy.client.module.Category;
import com.scrimmy.client.module.Module;
import com.scrimmy.client.setting.*;
import net.minecraft.client.Minecraft;
import java.util.LinkedHashMap;
import java.util.Map;

/** Independent event HUD with per-source delivery controls. */
public final class Island extends Module {
    public final ModeSetting islandStyle = add(new ModeSetting("islandStyle", "Island Style", "Classic", "Classic", "Slim"));
    public final ModeSetting style = add(new ModeSetting("style", "Style", "Glass", "Glass", "Solid"));
    public final NumberSetting vertical = number("vertical", "Vertical offset", 10, 0, 300, 1);
    public final NumberSetting horizontal = number("horizontal", "Horizontal offset", 0, -500, 500, 1);
    public final NumberSetting scale = number("scale", "Size scale", 1, .5, 2, .05);
    public final NumberSetting speed = number("speed", "Animation speed", 1, .25, 3, .05);
    public final ModeSetting idle = add(new ModeSetting("idleDisplay", "Idle display", "Always visible", "Always visible", "Hide when idle"));
    public final NumberSetting duration = number("duration", "Message duration", 4, 1, 20, .5);
    public final BooleanSetting screens = add(new BooleanSetting("screens", "Show over screens", true));
    public final BooleanSetting sound = add(new BooleanSetting("sound", "Sound", false));
    public final ModeSetting logo = add(new ModeSetting("logo","Logo","Image","Image","Text","Off"));
    public final BooleanSetting logoTint = add(new BooleanSetting("logoTint","Tint logo with accent color",false));
    public final KeybindSetting peekKey = add(new KeybindSetting("peekKey", "Peek key"));
    public static final String[] WIDGETS = {"Clock","FPS","Ping","Coordinates","Facing","Server","Session","Totems","Weather"};
    public final BooleanSetting[] widgets = new BooleanSetting[9];
    public final NumberSetting[] widgetOrder = new NumberSetting[9];
    public final ModeSetting clockFormat, display, weatherSource;
    public final BooleanSetting clockSeconds, allowWeather;
    public final NumberSetting rotateSeconds, weatherRefresh;
    public final IslandTextSetting location;
    public final IslandWidgets idleWidgets = new IslandWidgets(this);
    public final IslandQueue queue = new IslandQueue();
    public final IslandRenderer renderer = new IslandRenderer(this);
    public final SlimIslandRenderer slimRenderer = new SlimIslandRenderer(this);
    public final BooleanSetting slimHideIdle;
    /** Widget indices offered on the Slim strip, in the order they appear. */
    public static final int[] STRIP_ITEMS = {1, 2, 0, 3, 7};
    public final BooleanSetting[] stripItems = new BooleanSetting[STRIP_ITEMS.length];
    public final NumberSetting slimSpeed, slimRoundness, slimBackground;
    public final ColorSetting slimAccent;
    private final GroupSetting slimSettings, classicWidgets;
    private boolean initialized;
    private static final class Source {
        final BooleanSetting setting;
        long changedAt;
        Source(BooleanSetting setting) { this.setting = setting; }
    }
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private long deliveryVersion, activatedAt;
    public volatile boolean accepting;
    public volatile long epoch;
    private int testType;
    private double demoStart = -1;
    public Island() {
        super("Island", "A glass event bar for important module messages", Category.VISUAL);
        add(new ActionSetting("test", "Send test message", this::test));
        for (Setting<?> setting : settings()) setting.tooltip(switch (setting.key()) {
            case "islandStyle" -> "Choose the Classic pill, or Slim: a small strip with the logo and readouts.";
            case "style" -> "Choose a blurred glass surface or a solid pill.";
            case "vertical" -> "Distance from the top in scaled GUI pixels.";
            case "horizontal" -> "Move left or right of the screen center.";
            case "scale" -> "Scale the entire pill and its text.";
            case "speed" -> "Set the speed of real-time spring transitions.";
            case "idleDisplay" -> "Show logo and widgets between notifications, or hide while idle.";
            case "logo" -> "Use the bundled image, accent text, or no logo.";
            case "logoTint" -> "Multiply image RGB by the theme accent, preserving alpha.";
            case "peekKey" -> "Bind a key to reveal all idle widgets for two seconds; Esc clears.";
            case "duration" -> "Display time used when a posted event has no duration.";
            case "screens" -> "Draw above menus and the ClickGUI; F1 always hides it.";
            case "sound" -> "Request the existing notification sound; its mute and volume settings still apply.";
            default -> "Preview the five event types in order, including an updating progress demo.";
        });
        group("slimSettings", "Slim strip", true);
        slimSettings = (GroupSetting) settings().getLast();
        slimSettings.tooltip("What the strip shows and how it looks. Move it in the HUD editor.");
        for (int i = 0; i < STRIP_ITEMS.length; i++) {
            String name = WIDGETS[STRIP_ITEMS[i]];
            stripItems[i] = add(new BooleanSetting("strip" + name, name, i == 0));
            stripItems[i].tooltip("Show " + name + " on the strip.");
        }
        slimRoundness = number("slimRoundness", "Corner roundness", 100, 0, 100, 1);
        slimRoundness.tooltip("Move from square corners to a full pill.");
        slimBackground = number("slimBackground", "Background strength", 100, 0, 100, 1);
        slimBackground.tooltip("Fade the background; zero leaves only the logo and text.");
        slimAccent = add(new ColorSetting("slimAccent", "Accent color", 0));
        slimAccent.tooltip("Set alpha to zero to follow the client theme.");
        slimSpeed = number("slimSpeed", "Animation speed", 1, .25, 3, .05);
        slimSpeed.tooltip("Adjust how quickly the strip stretches and changes messages.");
        slimHideIdle = add(new BooleanSetting("slimHideIdle", "Only show for messages", false));
        slimHideIdle.tooltip("Hide the strip between notifications.");
        group("widgetSettings","Widgets",false);
        classicWidgets = (GroupSetting) settings().getLast();
        classicWidgets.tooltip("Choose idle widgets; lower order numbers appear first.");
        for (int i=0;i<WIDGETS.length;i++) {
            widgets[i] = add(new BooleanSetting("widget"+i,WIDGETS[i],i < 2));
            widgetOrder[i] = number("widgetOrder"+i,WIDGETS[i]+" order",i+1,1,9,1);
            widgets[i].tooltip("Show " + WIDGETS[i] + " in the idle pill.");
            widgetOrder[i].tooltip("Position of " + WIDGETS[i] + "; lower numbers appear first.");
        }
        display = add(new ModeSetting("widgetDisplay","Display mode","Row","Row","Rotate"));
        rotateSeconds = number("rotateSeconds","Rotate interval",5,2,30,1);
        clockFormat = add(new ModeSetting("clockFormat","Clock format","24 hour","24 hour","12 hour"));
        clockSeconds = add(new BooleanSetting("clockSeconds","Clock seconds",false));
        weatherSource = add(new ModeSetting("weatherSource","Weather source","In-game","In-game","Real world"));
        allowWeather = add(new BooleanSetting("allowWeather","Allow weather lookup (internet)",false));
        location = add(new IslandTextSetting("weatherLocation","Latitude, longitude",""));
        weatherRefresh = number("weatherRefresh","Weather refresh (minutes)",30,10,180,5);
        for (int i=settings().size()-8;i<settings().size();i++) settings().get(i).tooltip(switch(settings().get(i).key()) {
            case "weatherLocation" -> "Coordinates for Open-Meteo, for example 35.17, 33.36. Enter saves; Esc cancels.";
            case "allowWeather" -> "Allow internet requests to Open-Meteo only for the enabled real-world weather widget.";
            case "weatherRefresh" -> "Refresh at most once per interval; minimum ten minutes, with a short timeout.";
            default -> "Configure the idle widget's format or timing.";
        });
        group("sources", "Sources", false);
        settings().getLast().tooltip("Mute individual event sources; new sources start enabled.");
        registerSource(IslandManager.DRILL_TRAIL);
        registerSource(IslandManager.ACTIVITY_LOG);
        registerSource(IslandManager.AUTO_TOTEM);
        registerSource(IslandManager.LUCKY_ROLL);
        registerSource(IslandManager.FORTUNE);
        registerSource(IslandManager.PACKET_LAB);
    }
    private NumberSetting number(String key, String label, double value, double min, double max, double step) {
        return add(new NumberSetting(key, label, value, min, max, step));
    }
    public boolean slim() { return "Slim".equals(islandStyle.get()); }

    public boolean settingVisible(Setting<?> setting) {
        if (setting == slimSettings || setting.group() == slimSettings) return slim();
        if (!slim()) return true;
        return setting != classicWidgets && setting.group() != classicWidgets
                && setting != vertical && setting != horizontal && setting != speed
                && setting != idle && setting != peekKey;
    }
    public BooleanSetting registerSource(String source) {
        Source entry = sources.get(source);
        if (entry == null) {
            BooleanSetting setting = add(new BooleanSetting("source:" + source, source, true));
            setting.tooltip("Allow Island events from " + source + ".");
            entry = new Source(setting);
            sources.put(source, entry); changed();
        }
        return entry.setting;
    }
    public long sourceToken(String source) {
        Source entry = sources.get(source);
        return entry == null || !entry.setting.get() ? -1 : Math.max(activatedAt, entry.changedAt);
    }
    @Override protected void onSettingChanged(Setting<?> setting) {
        if (setting == islandStyle) {
            slimRenderer.clear();
            if (slim()) idleWidgets.cancelWeather();
        }
        if (initialized && enabled() && slim() && (setting == islandStyle || setting == scale))
            slimRenderer.prepare();
        if (setting == weatherSource || setting == allowWeather || setting == location || setting == weatherRefresh || (widgets.length > 8 && setting == widgets[8])) idleWidgets.cancelWeather();
        if (setting instanceof BooleanSetting b && setting.key().startsWith("source:")) {
            sources.get(setting.label()).changedAt = ++deliveryVersion;
            if (!b.get()) queue.mute(setting.label(), System.nanoTime()*1e-9);
        }
    }
    @Override public JsonObject extraConfig() {
        JsonObject json = new JsonObject(); sources.forEach((name, source) -> json.addProperty(name, source.setting.get())); return json;
    }
    @Override public void extraConfig(JsonObject json) {
        for (var entry : json.entrySet()) {
            if ("ChunkFinder".equals(entry.getKey())) continue;
            try { registerSource(entry.getKey()).set(entry.getValue().getAsBoolean()); } catch (RuntimeException ignored) { }
        }
    }
    @Override public void initialize() {
        IslandManager.bind(this);
        renderer.initialize();
        slimRenderer.initialize();
        initialized = true;
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> idleWidgets.joined(client.level,System.nanoTime()*1e-9));
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            queue.clear(); renderer.clear(); slimRenderer.clear(); idleWidgets.disconnected(); demoStart = -1; epoch++;
            activatedAt = ++deliveryVersion;
        });
    }
    @Override protected void onEnable() { epoch++; activatedAt = ++deliveryVersion; accepting = true; }
    @Override protected void onDisable() { accepting = false; epoch++; queue.clear(); renderer.clear(); slimRenderer.clear(); idleWidgets.cancelWeather(); demoStart = -1; }
    public void prepare() {
        // Keep the existing notification sound and its active-message identity shared across styles.
        renderer.prepare();
        if (slim()) slimRenderer.prepare();
    }
    @Override public void onTick(Minecraft client) {
        if (client.level == null && client.screen == null) queue.clear();
        double now = System.nanoTime()*1e-9;
        idleWidgets.tick(client, now);
        if (demoStart >= 0) {
            float value = (float)Math.min(1, (now-demoStart)/5);
            IslandManager.post("island-demo", "Island preview", IslandQueue.Type.PROGRESS, "Mapping area", "Progress demo", null, 0, 2, value);
            if (value >= 1) demoStart = -1;
        }
        queue.advance(now); prepare();
    }
    private void test() {
        if (!accepting) return;
        IslandQueue.Type type = IslandQueue.Type.values()[testType++ % 5];
        demoStart = type == IslandQueue.Type.PROGRESS ? System.nanoTime()*1e-9 : -1;
        IslandManager.post("island-demo", "Island preview", type,
            switch (type) { case INFO -> "New lead found"; case SUCCESS -> "Area mapped"; case WARNING -> "Low totems"; case DANGER -> "Danger nearby"; case PROGRESS -> "Mapping area"; },
            type == IslandQueue.Type.INFO ? "" : "Island preview", null, 0, 0, 0);
    }
}
