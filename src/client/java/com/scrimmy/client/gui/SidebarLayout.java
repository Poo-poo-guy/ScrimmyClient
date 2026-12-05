package com.scrimmy.client.gui;

/** Logical dimensions and screen-space placement for the centered ClickGUI. */
record SidebarLayout(int width, int height, float scale, float x, float y) {
    static final int MARGIN = 12;
    static final int RAIL = 128;
    static final int CONTENT_X = RAIL + MARGIN;
    static final int CONTENT_TOP = 53;
    static final int CARD_HEIGHT = 62;
    static final int GAP = 8;
    static final int CARD_STEP = CARD_HEIGHT + GAP;

    static SidebarLayout fit(int screenWidth, int screenHeight, float preferredScale) {
        screenWidth = Math.max(1, screenWidth);
        screenHeight = Math.max(1, screenHeight);
        int padX = Math.min(MARGIN, (screenWidth - 1) / 2);
        int padY = Math.min(MARGIN, (screenHeight - 1) / 2);
        int availableWidth = screenWidth - 2 * padX;
        int availableHeight = screenHeight - 2 * padY;
        float scale = Math.min(preferredScale, Math.min(availableWidth / 510f, availableHeight / 226f));
        int width = Math.min(650, (int) (availableWidth / scale));
        int height = Math.min(382, (int) (availableHeight / scale));
        return new SidebarLayout(width, height, scale, (screenWidth - width * scale) / 2,
                (screenHeight - height * scale) / 2);
    }

    int contentRight() { return width - MARGIN; }
    int contentBottom() { return height - 46; }
    int contentHeight() { return contentBottom() - CONTENT_TOP; }
    int contentWidth() { return contentRight() - CONTENT_X; }
    int cardWidth() { return (contentWidth() - GAP) / 2; }
    int cardX(int index) { return CONTENT_X + index % 2 * (cardWidth() + GAP); }
    int cardY(int index) { return CONTENT_TOP + index / 2 * CARD_STEP; }
    int gridHeight(int cards) { return cards == 0 ? 0 : (cards + 1) / 2 * CARD_STEP - GAP; }
    int searchY() { return height - 36; }
}
