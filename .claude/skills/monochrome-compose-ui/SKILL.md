---
name: monochrome-compose-ui
description: Use when building or changing any Jetpack Compose screen, component, or theme in ui/ — ensures the black-and-white minimal design system, accessibility, and stateless screen pattern are followed.
---

# Monochrome Compose UI Guide

Source of truth for visuals: `docs/rules/ui-design.md`. This skill is the HOW.

## Steps for every screen/component
1. Write a stateless `XxxScreen(state: XxxUiState, onEvent: (XxxEvent) -> Unit)`.
2. Use ONLY theme tokens: `MaterialTheme.colorScheme.*` (mapped from the token table) and `MaterialTheme.typography.*`. **Zero hardcoded `Color(...)` or `sp` values inside screens.** If you need a value that doesn't exist, add a token to `ui/theme`, don't inline it.
3. Add `@Preview` for: dark, light, font scale 2.0, and the empty/error state if one exists. Use `@PreviewLightDark` + `@PreviewFontScale` where available.
4. Every clickable icon: `contentDescription` from `strings.xml`. Every touch target ≥ 48dp.
5. Check: does this add color, an illustration, a shadow, or a second FAB? If yes, remove it.

## Theme mapping (ui/theme/Theme.kt)
```kotlin
private val Dark = darkColorScheme(
    background = Black, surface = Surface0F, surfaceContainerHigh = Surface1A,
    surfaceContainer = Surface0F, surfaceVariant = Surface1A,
    onBackground = White, onSurface = White, onSurfaceVariant = Gray8A,
    primary = White, onPrimary = Black,
    primaryContainer = White, onPrimaryContainer = Black,
    secondary = Gray8A, onSecondary = Black,
    outline = Outline2A, outlineVariant = Outline2A,
    error = DangerDark, onError = Black,
)
// Light = exact inverse per token table. dynamicColor = false always.
```
Also set `window.statusBarColor`/nav bar to `bg` via `enableEdgeToEdge()` with dark/light system bar style matching the theme.

## Reusable components to build once in ui/components
- `PinPad(onDigit, onBackspace, onBiometric?, enabled)` and `PinDots(filled: Int, total = 8, shake: Boolean)`
- `MonogramAvatar(text: String)`
- `DetailFieldRow(label, value, masked: Boolean = false, onCopy, onToggleReveal?)`
- `VaultTextField(label, value, onValueChange, error: String?, isPassword = false)`
- `ConfirmDialog(title, body, confirmText, destructive = true, onConfirm, onDismiss)`

## Interaction details
- PIN pad: haptic `KEYBOARD_TAP` on press; `REJECT` + shake on wrong PIN; keypad disabled + countdown text during lockout.
- Copy action: show a brief Snackbar "Copied. Clears in 30s." (monochrome snackbar: `surfaceHigh` bg, `textPrimary` text).
- Delete: dialog from detail screen; after confirm, pop back to list and show Snackbar "Deleted". (No undo in v1 — the dialog is the safeguard.)
- FAB hide/show on scroll using `LazyListState` scroll direction.

## Done checklist
- [ ] No hardcoded colors/sizes in screen files (grep `Color(` and `.sp` in ui/ outside theme/)
- [ ] Previews render in dark, light, 2x font
- [ ] TalkBack labels present; PIN digits never spoken
- [ ] Screen is reachable only when unlocked (except setup/lock)
