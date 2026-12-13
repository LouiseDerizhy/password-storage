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
    val password: String,
    val createdAt: Long,
    val updatedAt: Long,
)
```
- Whole DB file is encrypted by SQLCipher with the DEK → no per-field encryption needed.
- Empty optional fields are stored as `null`, never `""`.
- Duplicate service names ARE allowed (e.g. two Google accounts). List ordering: `service COLLATE NOCASE ASC`, then `updatedAt DESC`.
- Room `exportSchema = true`, schemas committed. Every schema change needs a Migration — never `fallbackToDestructiveMigration` (that would wipe the vault).

## Validation (`EntryValidator`, pure Kotlin, 100% unit-tested)
Run on trimmed values, EXCEPT password (never trim or modify the password).

| Rule | Error message |
|---|---|
| `service` not blank, max 64 chars | "Service is required" / "Max 64 characters" |
| at least one of username/email/phone not blank | "Fill in at least one: username, email, or phone number" (shown once, above those 3 fields) |
| `username` max 128 | "Max 128 characters" |
| `email`, if filled, matches `android.util.Patterns.EMAIL_ADDRESS`-equivalent (use a pure-Kotlin regex so it's JVM-testable) | "Invalid email address" |
| `phone`, if filled: optional leading `+`, then 7–15 digits; spaces and `-` allowed and stripped before storing | "Invalid phone number" |
| `password` not empty, max 512 | "Password is required" |

- Errors shown inline under the field after the field loses focus or on Save attempt — not while the user is still typing the first time.
- Save button disabled while invalid. Editing an unchanged entry: Save disabled.
- Leaving Add/Edit with unsaved changes → "Discard changes?" dialog.
