# v4 Feature Spec — Search by Service

Binding spec. Builds on v2 (sort modes, drag-and-drop) and v3. Low-risk feature: no schema change, no crypto change, no export format change.

## 1. Behavior
- Searches the **service** field only (not username, email, phone, password, or PIN).
- Match: case-insensitive **contains**, on the trimmed query. Also accent-insensitive (normalize both sides with `java.text.Normalizer` NFD and strip combining marks) so "cafe" finds "Café".
- Empty / whitespace-only query = no filter (full list).
- Results keep the **current sort mode** order (A→Z, Z→A, or Custom).
- Filtering is done **in memory** in the ViewModel on the already-observed list (`combine(entriesFlow, queryFlow)`), debounced 150 ms. No new DAO query, no `LIKE` SQL — the vault is small and this keeps one source of truth for ordering.

## 2. UI (follow ui-design.md and the monochrome-compose-ui skill)
- List top bar gets a **search** icon button (Material Symbols Outlined `search`), left of the sort button.
- Tapping it turns the top bar into a search field: back arrow (closes search), text field with placeholder "Search service", clear (×) button when non-empty. Keyboard opens automatically, `imeAction = Search` (closes keyboard only).
- Field styling: `surfaceHigh` fill, 12dp radius, no underline, Body text.
- Matching substring in the service name is shown in **SemiBold** (no color highlight — monochrome).
- No results: centered caption `No results for "<query>"`.
- While search is active: FAB stays visible; sort menu stays available.
- **Drag-and-drop is disabled while a non-empty query is active** (handles hidden, "Move up/Move down" actions removed). Reordering a filtered subset is ambiguous and could corrupt custom order. If sort mode is Custom and search is active, show a one-line caption under the search bar: "Clear search to reorder".
- Back button / back gesture while searching: first clears/closes search, doesn't leave the app.
- Opening an entry from results and coming back keeps the query and results.

## 3. Privacy rules
- Query lives **only in the ViewModel** (`MutableStateFlow`). Do NOT put it in `rememberSaveable`, SavedStateHandle, DataStore, or navigation arguments — service names would otherwise be written into saved instance state.
- On lock: query cleared, search closed.
- Search field: `autoCorrect = false`, no personalized IME learning (same mechanism as password fields) so service names don't end up in the keyboard's dictionary.
- Never log the query.

## 4. Tests
- Pure function `ServiceMatcher.matches(service, query)` unit-tested: case-insensitive, accent-insensitive, trimmed query, empty query matches all, partial match ("gram" → "Instagram"), no match.
- Highlight range function unit-tested (including accented input where normalized length differs — highlight must not crash or be off-index; fall back to no highlight if mapping is unclear).
- ViewModel: filtered list respects each sort mode; drag disabled flag true when query non-empty; lock clears query.
- Compose UI test: open search, type, see filtered rows, clear, see all rows, back closes search.

## 5. Doc updates
- CLAUDE.md: add "Search by service" to the Vault list screen description; add `@docs/rules/v4-search.md` to the imports.
