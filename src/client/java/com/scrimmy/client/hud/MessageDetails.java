package com.scrimmy.client.hud;

/** Optional second line and one-shot visibility signal for a visual message. */
public final class MessageDetails {
    private final String hint;
    private Runnable onShown;

    public MessageDetails(String hint, Runnable onShown) {
        this.hint = hint;
        this.onShown = onShown;
    }

    public String hint() { return hint; }

    /** Runs in the renderer. The callback should only signal work for a later tick. */
    public void shown() {
        Runnable callback = onShown;
        if (callback == null) return;
        onShown = null;
        callback.run();
    }
}
