# Data & Validation Rules

## Room entity
```kotlin
@Entity(tableName = "entries", indices = [Index("service")])
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val service: String,
    val username: String?,
    val email: String?,
    val phone: String?,
    val password: String?,
    val pin: String?,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
)
```
- Whole DB file is encrypted by SQLCipher with the DEK → no per-field encryption needed.
- Empty optional fields are stored as `null`, never `""`.
- Duplicate service names ARE allowed (e.g. two Google accounts).
- **Schema version: 3.** v1 → v2 adds `sortOrder INTEGER NOT NULL DEFAULT 0` via an explicit `MIGRATION_1_2`, which sets `sortOrder` to the alphabetical rank (0-based) so Custom order starts identical to A → Z (`v2-features.md` §2). `defaultValue` on the entity must match the migration's `DEFAULT 0`, or Room's schema check fails.
- v2 → v3 (`v3-features.md` §1) adds `pin TEXT NULL` and makes `password` nullable. SQLite can't drop `NOT NULL` with `ALTER`, so `MIGRATION_2_3` recreates the table (`entries_new` → copy rows with `pin = NULL` → drop `entries` → rename → recreate the `service` index), inside Room's migration transaction. Every row keeps its values incl. `sortOrder`.
- Empty `password` / `pin` are stored as `null`, never `""`.
- `sortOrder` for a new entry = `MAX(sortOrder) + 1` (0 for an empty table), so it lands last in Custom order. Deleting leaves gaps; order is relative.
- List ordering depends on the sort mode (`SortMode`, persisted in DataStore, default `ALPHA_ASC`); `id ASC` is always the final tie-breaker:
  | Mode | ORDER BY |
  |---|---|
  | `ALPHA_ASC` | `service COLLATE NOCASE ASC, updatedAt DESC, id ASC` |
  | `ALPHA_DESC` | `service COLLATE NOCASE DESC, updatedAt DESC, id ASC` |
  | `CUSTOM` | `sortOrder ASC, id ASC` |
- Room `exportSchema = true`, schemas committed. Every schema change needs a Migration — never `fallbackToDestructiveMigration` (that would wipe the vault).

## Validation (`EntryValidator`, pure Kotlin, 100% unit-tested)
Run on trimmed values, EXCEPT password and PIN (never trim or modify them).

| Rule | Error message |
|---|---|
| `service` not blank, max 64 chars | "Service is required" / "Max 64 characters" |
| at least one of username/email/phone not blank | "Fill in at least one: username / ID, email, or phone number" (shown once, above those 3 fields) |
| `username` max 128 | "Max 128 characters" |
| `email`, if filled, matches `android.util.Patterns.EMAIL_ADDRESS`-equivalent (use a pure-Kotlin regex so it's JVM-testable) | "Invalid email address" |
| `phone`, if filled: optional leading `+`, then 7–15 digits; spaces and `-` allowed and stripped before storing | "Invalid phone number" |
| at least one of password/PIN not empty | "Fill in at least one: password or PIN" (shown once, above the Password and PIN fields) |
| `password`, if filled: max 512 | "Max 512 characters" |
| `pin`, if filled: ASCII digits only, 4–12 | "PIN must be 4–12 digits" |

- Errors shown inline under the field after the field loses focus or on Save attempt — not while the user is still typing the first time.
- Save button disabled while invalid. Editing an unchanged entry: Save disabled.
- Leaving Add/Edit with unsaved changes → "Discard changes?" dialog.
