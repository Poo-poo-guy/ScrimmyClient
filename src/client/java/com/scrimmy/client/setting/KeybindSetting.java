package com.scrimmy.client.setting;

import org.lwjgl.glfw.GLFW;

public final class KeybindSetting extends Setting<Integer> {
    public KeybindSetting(String key, String label) { super(key, label, -1); }
    @Override protected Integer sanitize(Integer value) {
        return value == null || value < GLFW.GLFW_KEY_SPACE || value > GLFW.GLFW_KEY_LAST ? -1 : value;
    }
}
