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
speed, Idle (Hide when idle/Show small idle pill), Message duration, Show over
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

The minimal state shows the type icon, the compact state shows its title, and the
expanded state adds detail/progress. Content changes crossfade for .18 seconds;
width, height, radius and entrance use the existing analytic Animation spring
with underdamping for a small bounce. Real monotonic frame time drives these
springs. Idle contracts to a small pill or slides/fades away, according to Idle.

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

All 208 tests and the build pass. JUnit covers key deduplication, queued updates, FIFO priority order, immediate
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
