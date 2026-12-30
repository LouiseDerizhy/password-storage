# UI Design Rules — Monochrome, Modern, Minimal

Design intent: feels like a precise instrument. Black, white, grays. Generous whitespace. No decoration that doesn't carry meaning.

## Color tokens (dark theme is primary; light theme is the exact inverse)
| Token | Dark | Light | Use |
|---|---|---|---|
| `bg` | `#000000` | `#FFFFFF` | screen background |
| `surface` | `#0F0F0F` | `#F5F5F5` | cards, list rows on press, sheets |
| `surfaceHigh` | `#1A1A1A` | `#EBEBEB` | text fields, dialogs |
| `outline` | `#2A2A2A` | `#D6D6D6` | 1dp dividers, field borders |
| `textPrimary` | `#FFFFFF` | `#000000` | |
| `textSecondary` | `#8A8A8A` | `#6B6B6B` | secondary lines, labels |
| `accent` | `#FFFFFF` | `#000000` | FAB bg, primary buttons (with inverted content color) |
| `danger` | `#FF453A` | `#D70015` | **only** delete button text in confirm dialog and validation errors |

- No other hues. No gradients. No shadows/elevation except the FAB (subtle) and dialogs. Prefer 1dp outlines over elevation.
- Theme comes from Settings → Appearance → Theme: `System` (default, follows the device), `Light`, or `Dark`, stored in DataStore (`ThemeMode`). Map tokens into a Material 3 `ColorScheme` so stock components inherit them; disable dynamic color.

## Typography
- Bundle **Inter** (Regular 400, Medium 500, SemiBold 600) in `res/font`. **No downloadable Google Fonts** — they need network.
- Scale: Display 32/600 (lock screen title), Title 22/600 (top bars), Body 16/400, Label 14/500, Caption 12/400.
- Password reveal & PIN dots area: monospace (bundle **JetBrains Mono** Regular or use `FontFamily.Monospace`).
- Letter-spacing: titles −0.2sp; labels +0.1sp.

## Shape & spacing
- 4dp spacing grid. Screen horizontal padding 20dp. List row height 64dp.
- Corner radius: 12dp fields/cards/dialogs, 16dp FAB, full circle for monogram & PIN keys.
- Icons: Material Symbols **Outlined**, 24dp, single weight. No filled icons except active states.

## Components
- **Monogram avatar**: 40dp circle, `outline` 1dp border, first letter of service uppercase, Medium 16sp, `textPrimary`. Same style for all entries (no per-brand colors, no logos).
- **List row**: avatar · service (Body/Medium) · secondary line (Caption, `textSecondary`) · chevron. 1dp divider inset 72dp.
- **FAB**: `accent` background, `+` icon in `bg` color, bottom-end, 16dp margin. Hides on scroll down, shows on scroll up.
- **Text fields**: outlined, `surfaceHigh` fill, label above field (not floating), 12dp radius, error text in `danger` Caption.
- **Detail field row**: label (Caption, `textSecondary`) above value (Body), copy icon button on the right; password row adds eye toggle. Masked password = 12 fixed `•` regardless of length (don't leak length).
- **PIN pad**: 3×4 grid of 72dp circular keys (digits, empty/biometric key bottom-left, backspace bottom-right), 8 dots above (12dp, filled = `textPrimary`, empty = `outline` border). Auto-submit on 8th digit. Wrong PIN → horizontal shake animation (200ms) + haptic `REJECT`, dots reset.
- **Confirm dialog**: `surfaceHigh`, title Title style, body Body `textSecondary`, buttons text-only; destructive button in `danger`.
- **Empty state** (no entries): centered outlined lock/key icon 48dp, "No passwords yet", caption "Tap + to add your first one."

## Splash screen
- Monochrome, same on every Android version: `bg` background, the launcher padlock centered (`splash_icon`), the app name "Password Storage" near the bottom (`splash_brand_text`: Inter SemiBold converted to vector outlines, so it stays sharp and takes the theme color). Foreground = `textPrimary` (`@color/splash_fg`).
- Android 12+: platform splash (`windowSplashScreen*` in `values-v31` / `values-night-v31`); follows the in-app Theme via `setApplicationNightMode`. Android 8–11: `Theme.PasswordStorage.Starting` window background (`splash_window`); follows the device theme there.
- No artificial delay and no animation: it shows only while the app actually starts. No library (`core-splashscreen` is not in the approved stack).

## Motion
- Subtle only: 150–250ms, `FastOutSlowInEasing`. Screen transitions: fade + 8dp slide. No bouncy springs.
- Respect system "remove animations" setting.

## Accessibility (mandatory)
- Contrast ≥ 4.5:1 for all text (the tokens above satisfy this; don't introduce lighter grays for text).
- Touch targets ≥ 48dp. All icon buttons have `contentDescription`.
- PIN dots announce "N of 8 digits entered" for TalkBack; never announce the digits themselves.
- Supports font scale up to 200% without clipping (test it).

## Hard bans
Colorful accents, brand logos/favicons, emoji in UI, illustrations, skeuomorphism, glassmorphism/blur, more than one FAB, bottom nav bar (only one main screen exists).
