# BlockESP fix3: world anchoring, near clipping and colors

## Root cause and comparison with fix2

This branch starts at current main, `a2d266d` (the fix2 merge). The regression is
in `02ec9f8`, specifically `block_esp_retained.vsh::projectBlock()`. That function
replaced real camera depth with a positive surrogate, bounded the projected box
center to the viewport, and added that screen-space displacement to every vertex.
For a behind-camera center it selected `edgeAnchor`; a directly rearward block
explicitly used the bottom edge (`vec2(0.0, -1.0)`). Thus actual box fill and outline
geometry was relocated onto the screen. This was deliberate screen-edge box
placement, not lost cache entries. Negative-depth ribbon expansion was an
additional risk: fix2 also removed the earlier camera-space line clipping.

Before fix2, the retained shader used ordinary `ProjMat * ModelViewMat` projection
and clipped line endpoints at eye Z = -0.06 before division/extrusion. The renderer
also used an FOV frustum test. Fix3 restores world projection and safe line
clipping, using the actual captured projection's near distance. It does not restore
the FOV test. The obsolete shared `block_esp.vsh` is not this module's active shader
and is unchanged.

## Drawing and state

`BlockESPModule.initialize()` still connects `BlockEspRenderer.extract()` to
END_EXTRACTION and `draw()` to END_MAIN. `BlockEspDrawList.select()` still selects
by player distance and cap, independently of the camera. `BlockEspCamera.update()`
uses the interpolated render camera and the stable retained-geometry origin.
Boxes and both Crosshair/Feet tracer origins use exactly the same model-view and
private bob-free `BlockEspProjection` matrices.

`drawRanges()` tests each box through `BlockEspCamera.boxInFront()` ->
`BlockEspClip.boxInFront()`. Camera forward depth of the center plus the box's
support radius (.502 times the sum of absolute forward components) is its greatest
corner depth. A box is skipped only when that value is less than the near distance.
There is no horizontal/vertical angle, FOV, chunk-renderer visibility or occlusion
eligibility test. Sideways/vertical off-screen boxes are submitted where their
frontmost corner reaches the near plane; ordinary GPU clipping handles screen edges.

In shader `main()`, `clipNear()` (in `block_esp_clip.glsl`) clips each outline edge
and tracer in eye space **before** perspective division and ribbon expansion.
If both endpoints are behind the near plane it rejects the whole ribbon. If one is
behind, linear interpolation replaces that endpoint with the near-plane crossing.
The clipped depth is explicitly assigned, with a 0.00001 inward bias for float
roundoff. Neither projected endpoint used by the ribbon extrusion has negative
forward depth. Fills use normal hardware triangle clipping, including when the
camera is inside a box. No vertex or box is relocated to a screen-edge anchor.

Tracers are eligible independently of the box near-plane test (within the existing
nearest-32 tracer cap). A rearward block can therefore have a correctly clipped
tracer without a box. A target exactly on the rear camera axis has no screen
bearing: its crosshair segment projects to zero length, yielding no visible line.
It is never assigned an arbitrary bottom-screen marker.

Each render pass binds its own pipeline, vertex/index buffers and projection and
transform uniforms. The pipelines explicitly specify culling off, depth writes
off, translucent blending and their LEQUAL/GREATER/no-depth test. Width is a vertex
attribute used by the shader, not a mutable global line-width setting. The visible
and hidden passes reuse identical ranges and transforms; try-with-resources closes
the pass every frame. No global depth/cull/width state is changed or leaked.

The cache file, draw selection file, chunk lifecycle and block-update hooks are
unchanged. Looking away cannot remove knowledge or requeue scans. Color-only edits
do not call `cache.rebuild()`. Retained batches rebuild on cache/visual revision or
style/color edits. Rotation, movement and tracer-origin changes use uniforms and
draw ranges; the new depth check uses primitives and existing matrices. No new
frame-time lists, arrays, vectors or vertex uploads are introduced. The existing
Minecraft render-submission/uniform wrapper allocations remain engine-owned.

## Settings

The existing `ColorSetting`, `BlockListSetting`, `ClickGui.renderColor()` HSBA picker
and `SettingCodec` are reused without modifying their code or other modules.

| Label | Config key | Behavior/default |
| --- | --- | --- |
| Fill color | `fillColor` | Default green #55b88a, alpha 30/255 (previous fill opacity) |
| Outline color | `outlineColor` | Default green #55b88a, alpha 255/255 |
| Tracer color | `tracerColor` | Independent green #55b88a, alpha 114/255 (previous tracer opacity) |
| Tracer color mode | `tracerColorMode` | Custom (default), or Same as block |
| Block colors | `blockColors` | Optional per-type tints using the existing registry-ID list/picker |

Fill and outline have separate alpha sliders (A). Same as block takes the resolved
outline RGBA, including any per-type alpha. Custom uses the independent tracer RGBA.
Existing distance fade, entry fade and hidden-pass dimming still multiply these
alphas.

To preserve the initial block appearance, the former non-storage group palette is
installed as editable type overrides. Remove an entry using its existing x control
to inherit the default fill and outline colors. Overrides replace both tints and
multiply each default's alpha, preserving separate fill/outline opacity. Merely
adding a Block colors entry does not select/detect that block type.

The existing Extra blocks list retains its per-entry color picker and legacy config
values; those explicit colors take priority over Block colors. Edit those entries
in Extra blocks. All five new controls serialize through the same config codec as
other settings, including alpha and removed/empty override lists. The default
tracer toggle remains off. No common-source changes, synced registry entries,
packets or runtime network requests were added.

## Verified walkthrough

The following results were verified with deterministic Java camera/clipping tests
and the actual old/new GLSL shaders on surfaceless Mesa llvmpipe, at 800x450.
This is a software-GPU walkthrough, not an interactive Minecraft playthrough.
Each case uses `extract()` -> `BlockEspCamera.update()` -> `drawRanges()` /
`boxInFront()`, and shader `main()` -> `clipNear()` for outlines/tracers.
`rebuild()` is not invoked merely by a camera turn.

| Case | Box result | Tracer result |
| --- | --- | --- |
| Block in front, 0 degrees | World-anchored fill/outline; 7,728 pixels, identical to fix2 | Normal segment to center; exactly on the crosshair axis it has zero screen length |
| Rotate 90 degrees | Same world box passes the near support test; GPU clips it beyond the side, zero box pixels | Segment ends at its near-plane crossing and heads toward the side; 800 pixels in the horizontal fixture |
| Rotate 180 degrees | Entire box fails near support test; no box draw/pixels | Behind endpoint is shortened at the near plane; lateral/vertical bearings head toward the corresponding edge. Exactly rearward is zero length, with no bottom marker |
| Rotate back to 0 | Original world placement and pixels return; no rescan or geometry rebuild | Original normal segment returns |
| Block directly above/below | With horizontal look, boxes straddle the near plane but are off-screen; GPU yields zero box pixels. Look straight up/down and the world boxes appear normally | Points up/down with the endpoint clipped when needed; looking at the center is the normal projected segment |
| Very close / walk through | Intersecting boxes remain submitted. Fill can cover the viewport while physically inside the box. Outline edges are individually clipped. Once the whole box is behind, zero box pixels | Endpoint clips continuously as its depth crosses the near plane; it never flips through negative-depth projection |
| Feet start and target both behind near | Box uses its independent support test | Whole tracer rejected; zero tracer pixels |

`BlockEspClipTest` checks both endpoint orders, both-behind and on-plane cases,
actual perspective near distance, off-screen support checks, 0/90/180/0 turns,
vertical looks and camera traversal. `BlockEspColorsTest` checks default palette,
independent RGBA, per-type alpha/removal, config round trip and unchanged cache
revision on color-only changes. Existing cache lifetime/rotation and zero-allocation
frame-helper tests pass unchanged.

The OpenGL reproduction directly established the regression: fix2 drew 7,728 box
pixels for a directly behind block; fix3 drew zero. Side/above/below fixtures also
changed from relocated highlights to zero box pixels. In-front output matched
pixel-for-pixel. Four rearward off-axis tracer fixtures reached the correct viewport
edges, both-behind Feet tracers drew nothing, and a 5-degree yaw sweep with near-plane
outline/tracer intersections and pitch up to 89 degrees completed without GL errors.
The temporary OpenGL harness and downloaded build tools are outside the repository.

Validation: **201 tests pass; test/build succeed** with Java 25 and Loom 1.18.4
(validation-only property override; repository build configuration unchanged):

```sh
JAVA_HOME=/tmp/blockesp-jdk GRADLE_USER_HOME=/workspace/.gradle ./gradlew test build \
  -Ploom_version=1.18.4 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts
```
