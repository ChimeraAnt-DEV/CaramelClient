# Caramel Client — design spec

One page, on purpose. If a value is not here it is not a token; it is a decision someone made in a
file, and it should either move here or be deleted. `DesignSpecTest` reads the `tokens` block below
and fails when the code disagrees with it, so this page cannot drift the way a wiki does.

## Colour

Two palettes, one set of names. The light values are the same hue pushed dark enough to read on
white; they are not a second design.

| Token | Dark | Light | Used for |
|---|---|---|---|
| `Text` | `#EAF0FF` | `#0C1430` | Body and titles |
| `Text2` | `#9AA8D0` | `#48567A` | Secondary lines, captions with an action |
| `Text3` | `#66749E` | `#7784A4` | Timestamps and hints only |
| `Blue` | `#4A78FF` | `#3559E0` | Links, focus, progress |
| `Caramel` | `#F5A742` | `#B96A10` | The brand accent: launch, selected tab |

Surfaces: `Abyss` (the page), `Navy` (cards), `Glass` (a card over the page), `DeepBlue` (a card on
a card). Glass is drawn as translucent sheens over these, never as a colour of its own.

Contrast is enforced by `PaletteContrastTest` at WCAG AA for body text, with today's failures listed
as named debt. `Text3` is below AA in both modes and must not carry a sentence a user has to read.

## Shape

| Token | Value | Where |
|---|---|---|
| `RadiusCard` | 20 dp | News and list cards |
| `RadiusHero` | 24 dp | The launch card and the friends card |
| `RadiusPanel` | 18 dp | Sidebar, panels |
| `RadiusControl` | 11 dp | Text fields, toggles |
| `RadiusButton` | 12 dp | Buttons, pills inside a card |

Modals use 26 dp, because they float above the page rather than sit on it.

## Spacing

`PagePad` 14 dp inside a card, `Gap` 16 dp between cards, `GapLarge` 20 dp where the window has room.
The gutter between cards follows the window: 12 dp on a phone, 16 dp up to 840 dp wide, 20 dp above.

## Motion

| Motion | Base | Notes |
|---|---|---|
| Modal in/out | 160 ms | Fade plus a 0.96 scale |
| Rail indicator | 220 ms | Slides, never snaps |
| Stagger step | 20 ms | Capped at 12 tiles |

Every duration goes through `caramelMotionMs`, which divides by the user's speed setting and
returns 1 ms when motion is off. A hard-coded `tween(300)` is a bug: it ignores the setting.

## Machine-checked tokens

`DesignSpecTest` compares each line below with the code. Add a token here before using it twice.

```tokens
radius.card = 20
radius.hero = 24
radius.panel = 18
radius.control = 11
radius.button = 12
space.page = 14
space.gap = 16
space.gapLarge = 20
gutter.compact = 12
gutter.medium = 16
gutter.expanded = 20
motion.modal = 160
motion.rail = 220
motion.staggerStep = 20
motion.staggerCap = 12
colour.dark.text = EAF0FF
colour.light.text = 0C1430
colour.dark.blue = 4A78FF
colour.light.blue = 3559E0
```
