package com.scrimmy.client.hud;

import java.util.function.BooleanSupplier;

/** Optional second line and one-shot visibility signal for a visual message. */
public final class MessageDetails {
    private final String hint;
    private final BooleanSupplier showHint;
    private Runnable onShown, onHintShown;

    public MessageDetails(String hint, Runnable onShown) {
        this(hint, onShown, null, null);
    }

    public MessageDetails(String hint, Runnable onShown, BooleanSupplier showHint, Runnable onHintShown) {
        this.hint = hint;
        this.onShown = onShown;
        this.showHint = showHint;
        this.onHintShown = onHintShown;
    }

    public String hint() { return hint; }
    public boolean hintVisible() { return hint != null && (showHint == null || showHint.getAsBoolean()); }

    public void hintShown() {
        Runnable callback = onHintShown;
        if (callback == null) return;
        onHintShown = null;
        callback.run();
    }

    /** Runs in the renderer. The callback should only signal work for a later tick. */
    public void shown() {
        Runnable callback = onShown;
        if (callback == null) return;
        onShown = null;
        callback.run();
    }
}
