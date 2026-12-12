package com.scrimmy.client.island;

import com.scrimmy.client.setting.Setting;

/** Bounded client-only text field, edited with the ClickGUI's text-entry conventions. */
public final class IslandTextSetting extends Setting<String> {
    public IslandTextSetting(String key, String label, String initial) { super(key,label,initial); }
    @Override protected String sanitize(String value) { return value == null ? "" : value.substring(0,Math.min(80,value.length())); }
}
