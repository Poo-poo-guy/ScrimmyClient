package com.scrimmy.client.render;

/** Environmental fog distances that fog {@code haze} of the color in at the edge of the render distance. */
public record HorizonHaze(float start, float end) {
    public static HorizonHaze of(float renderDistance, float haze) {
        float start = renderDistance * (0.5f - 0.4f * haze);
        return new HorizonHaze(start, start + (renderDistance - start) / haze);
    }
}
