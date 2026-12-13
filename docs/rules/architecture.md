# Architecture Rules

- MVVM + UDF. Each screen: `XxxScreen` (stateless composable taking `UiState` + event lambdas), `XxxRoute` (collects `ViewModel` state), `XxxViewModel` (exposes `StateFlow<XxxUiState>`, handles events).
- Composables never touch repositories, crypto, or DataStore directly.
- `EntryRepository` is the only class that talks to `EntryDao`. It exposes `Flow<List<Entry>>`, `suspend` CRUD.
- The DB is not available while locked. Repository must fail fast (throw `VaultLockedException`) rather than open the DB itself.
- Crypto and DB work on `Dispatchers.Default` / `Dispatchers.IO`; never on main. Argon2 derivation especially.
- Domain model `Entry` is separate from Room `EntryEntity`; map in the repository.
- Manual DI: `AppContainer` created in `App.onCreate`, passed to ViewModels via `viewModelFactory { initializer { ... } }`.
- Kotlin style: official Kotlin style guide, explicit visibility for public API, no `!!` (use proper null handling), sealed interfaces for UI events/results.
- Strings in `res/values/strings.xml` — no hardcoded user-facing text in composables.
- Keep dependencies minimal. Every new dependency must be justified in the PR/commit message; ask first if it's not in CLAUDE.md's stack.
