# Island

Island is an opt-in module in Visual. It is independent of module-toggle
Notifications. No existing module posts Island events in this change.

## Posting API

```java
public static void post(String key, String source, IslandQueue.Type type,
                        String title, String detail, IslandQueue.Icon icon,
                        int priority, double durationSeconds, float progress)
```

Call `IslandManager.post(...)` from any client thread. Calls marshal to the
Minecraft client executor. When Island is disabled they return immediately;
an enable-generation check also drops work posted before a disable/disconnect.
Keys identify events globally, so namespace them with the module name and event
identity. A repeated key updates its active/queued message rather than stacking.
Null detail omits the second line. Null icon uses the type icon; available vector
icons are INFO, CHECK, ALERT, CROSS and PROGRESS. Progress is clamped to [0,1].
A nonpositive/nonfinite duration uses Message duration; positive values are seconds
of active display time, capped at an hour. Larger integer priorities interrupt
immediately. An interrupted event retains its remaining time. Equal priorities
are FIFO; updates retain arrival order. The waiting queue holds at most eight
messages and drops the oldest among the lowest priority on overflow. The active
message is separate. Two or more waiting events produce a small +N counter.

Later DrillTrail integration could call:

```java
IslandManager.registerSource("DrillTrail"); // Optional advance registration.
IslandManager.post("DrillTrail:lead:120:64:-32", "DrillTrail",
    IslandQueue.Type.SUCCESS, "New lead found", "Tunnel at 120, 64, -32",
    null, 50, 5.0, 0f);
```

For progress, post again with the same key and an updated progress value. This task
adds only a preview producer: Send test message cycles INFO, SUCCESS, WARNING,
DANGER and a five-second updating PROGRESS demo. Enable Island before pressing it.

## Settings and lifecycle

Style (Glass/Solid), Vertical offset, Horizontal offset, Size scale, Animation
speed, Idle display (Always visible/Hide when idle), Message duration, Show over
screens, Sound (off by default), Send test message, and a collapsed Sources group.
Each registered or successfully posted source adds a standard BooleanSetting,
enabled by default. Turning it off removes its active and waiting messages.
Sources register even while disabled through the explicit registration API, and
persist names/mute states in module extra config so previously unknown sources can
be reconstructed on load. Regular settings use SettingCodec unchanged.
ClickGUI lazily prepares controls for newly discovered settings while open.

HUD and screen mixins are exclusive owners: HUD only draws when no screen is open;
screen rendering draws after the screen. F1 always hides Island. GUI-scaled
coordinates and the size setting apply to the panel, icons, text and progress bar.
Offsets are constrained to keep the pill on screen. Disconnect clears events and
the demo; disabling also clears all rendering state. Registered sources persist.

## Rendering and reuse

The idle state shows the logo and widgets, the compact notification shows its title, and the
expanded state adds detail/progress. Content changes crossfade for .18 seconds;
width, height, radius and entrance use the existing analytic Animation spring
with underdamping for a small bounce. Real monotonic frame time drives these
springs. Idle returns to the logo/widget row or slides/fades away, according to Idle display.

Island reuses RoundedRenderer.ReusablePanel, PanelBlur's shared capture,
ThemeSurfaces, theme accent and ClientFonts.RetainedLabel. There is no second blur
implementation or new shader. Solid skips blur. Retained labels and cached widths
are prepared only on posts/ticks/content or font changes; progress-only changes do
not rebuild labels. Shapes, matrices, animations and counter labels are retained.
The render path creates no Island arrays, lists, strings, enum arrays or layout
objects. Shared Minecraft/blur renderer submission infrastructure still owns its
normal allocations, as for existing notification pills.

Sound calls NotificationAudio's existing NotificationSound hook via a new accessor.
Its playback, coalescing, mute, volume and asset checks are unchanged. Consequently
Island Sound also respects the existing Notifications sound/enable settings.
No toggle notification is inserted to trigger audio. No existing notification
render/queue hook or producer behavior changes. All runtime additions are in the
client source set; no synced registry entry, network request or download is added.

## Validation

All 212 tests and the build pass. JUnit covers key deduplication, queued updates, FIFO priority order, immediate
preemption, remaining-time restoration, overflow eviction, progress sanitation,
source muting, settings/source persistence and disable cleanup. Existing module
settings tests now allow Island's requested controls and explicitly bootstrap
Minecraft registries instead of depending on another test's execution order.

Java 25 validation (Loom override only for the build invocation):

```sh
JAVA_HOME=/tmp/blockesp-jdk GRADLE_USER_HOME=/workspace/.gradle ./gradlew test build \
  -Ploom_version=1.18.4 -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts
```

An interactive game/visual playthrough has not been performed. The in-client test
button exercises all five content types without connecting any existing module.


## Idle upgrade

`island-idle` extends the existing Island queue, renderer, font retention and spring
helpers. It does not add any module producers or toggle notifications. Default
Idle display is Always visible; the retired `idle` config key is ignored. All
other existing keys retain their meanings, including source mute persistence.

The bundled logo moved without modification from
`src/client/resources/assets/scrimmyclient/scrimmy_logo.png` to
`src/client/resources/assets/scrimmyclient/textures/gui/scrimmy_logo.png`.
Its resource ID is `scrimmyclient:textures/gui/scrimmy_logo.png`. A retained textured
quad uses an explicit LINEAR sampler and preserves the PNG's aspect ratio and
alpha. Missing/invalid resources fall back to retained accent-colored Scrimmy text.
Logo selects Image (default), Text, or Off. Tint logo with accent color defaults off.

Each widget has a toggle and an order number (1-9; ties keep the original order):
Clock, FPS, Ping, Coordinates, Facing, Server, Session, Totems, Weather. Clock and
FPS start enabled; the others start disabled. Widget text is sampled at most four
times per second, and glyph layouts update only when the value or font changes.
Idle width uses the rendered label metrics with 14 pixels of equal spacing between
visible items and 14 pixels of padding on each side, with a 60-pixel minimum.
There are no fixed widget slots. Only the outer panel width springs to new targets;
widgets remain adjacent while content changes, and spare animation space stays in
the symmetric outer padding. The idle anchor is fixed even near the screen edge,
where content scales to fit the space around it.
No widget formatting, text construction, enum arrays or layout creation runs in
rendering. Widgets are text-only to keep the idle row lightweight.

Clock format offers 12/24 hour and Clock seconds. Display mode selects Row or
Rotate, with Rotate interval (2-30 seconds). Rotate crossfades one enabled widget
at a time, fitting the current label (and the outgoing label during its crossfade).
Session measures monotonic time since joining; dimension changes do not reset it.
Coordinates are rounded. Facing
uses N/E/S/W. Server names shorten to 22 characters. Totems scans inventory,
including offhand exactly once. All world-dependent widgets tolerate no world or
player. Unavailable entries reserve no space: local/missing ping, missing
coordinates/facing, and unavailable or unpermitted real-world weather are omitted
without changing their sampled strings. Peek key is an optional standard
key-capture control (Esc clears); it reveals all available enabled widgets as a
list for two seconds. Notifications retain
priority over Peek. A separate retained label set permits Peek crossfades without
mutating row glyph states already submitted for that frame.

Weather source defaults to In-game, using local clear/rain/thunder state. Real
world additionally requires the Weather widget on, Allow weather lookup (internet)
on, an active world, and valid Latitude, longitude text. The text field uses Enter
to save, Escape to cancel, and supports paste. Requests use HTTPS Open-Meteo's
no-key current-weather API only; no geocoding, IP-location discovery or redirects.
Weather refresh (minutes) defaults to 30, minimum 10. Requests run on a worker,
with 3-second connect/read timeouts, a 5-second result timeout, bounded response
reading, no retries, no logging spam, and n/a on failure. Disabling Island,
disconnecting, or revoking weather settings invalidates pending results. The
minimum refresh deadline survives cancellation to prevent toggle-driven spam.
Already-authorized in-flight I/O may finish on its worker; it cannot block the
client or render thread or publish stale content. **Default settings make no
network request**, including while rendering the idle pill.

The four added tests validate the moved PNG, default offline gating, coordinate
validation, settings/key/order round trips and timer formatting. Existing priority,
interruption, duplicate-key, source mute and lifecycle tests pass. No interactive
visual playthrough or live weather request was performed for this upgrade.

Idle-fit validation: seven layout/spring regression tests passed through a
standalone assertion runner using the available Java 21 compiler. They cover
measured spacing/padding, missing items and logo-only minimums, text/font width
changes, rotation/Peek, symmetric resizing at multiple scales, and spring
retargeting after an idle change during a notification. The full offline Gradle
`test build -Ploom_version=1.18.4` invocation could not resolve the uncached Fabric
Loom plugin; the project also requires Java 25, which is not installed here.
No live weather request or interactive Minecraft validation was performed for
the idle-fit change.

## Slim strip

Island Style "Slim" is a small strip at the top center: the logo, a divider, then
live readouts (FPS by default; Ping, Clock, Coordinates and Totems are optional).
A message replaces the readouts and the strip stretches to fit it, with the dot
colour showing the message type and a thin bar for progress. It has its own HUD
editor position ("Island Strip"). Clock format follows the Classic setting.
The logo uses `textures/gui/scrimmy_mark.png`, a cropped and downscaled copy of
the full logo so it stays smooth at strip size.
