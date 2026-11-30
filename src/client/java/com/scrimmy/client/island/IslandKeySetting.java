package com.scrimmy.client.island;

import com.scrimmy.client.setting.Setting;

public final class IslandKeySetting extends Setting<Integer> {
    public IslandKeySetting() { super("peekKey","Peek key",-1); }
    @Override protected Integer sanitize(Integer value) { return value == null || value < 32 || value > 348 ? -1 : value; }
}
