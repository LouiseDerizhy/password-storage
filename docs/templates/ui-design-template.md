# Template UI Design — Monochrome, Modern, Minimal (Android / Jetpack Compose)

Pegangan gaya untuk aplikasi mobile baru agar tampilannya sama: tema, warna, tipografi, tata letak, ukuran, komponen, gerak, dan cara menulis teks.

**Rasa yang dituju:** seperti instrumen presisi. Hitam, putih, abu-abu. Ruang kosong yang lega. Tidak ada dekorasi yang tidak punya arti.

## Daftar isi
1. [Cara memakai](#1-cara-memakai)
2. [Prinsip](#2-prinsip)
3. [Warna](#3-warna)
4. [Tipografi](#4-tipografi)
5. [Spacing, ukuran, bentuk](#5-spacing-ukuran-bentuk)
6. [Ikon](#6-ikon)
7. [Tata letak layar](#7-tata-letak-layar)
8. [Komponen](#8-komponen)
9. [Gerak dan haptik](#9-gerak-dan-haptik)
10. [Splash screen dan ikon aplikasi](#10-splash-screen-dan-ikon-aplikasi)
11. [Aksesibilitas](#11-aksesibilitas)
12. [Gaya tulisan (microcopy)](#12-gaya-tulisan-microcopy)
13. [Larangan](#13-larangan)
14. [Checklist](#14-checklist)
15. [Kode siap salin](#15-kode-siap-salin)

---

## 1. Cara memakai

1. Salin file ini ke proyek baru, misalnya `docs/rules/ui-design.md`.
2. Kalau memakai Claude Code, tambahkan `@docs/rules/ui-design.md` di `CLAUDE.md` proyek baru, dengan kalimat: *"Semua UI wajib mengikuti file ini."*
3. Salin kode di [bagian 15](#15-kode-siap-salin). Ganti package `com.example.app` dengan package aplikasimu.
4. Siapkan font (bagian 4) dan ikon (bagian 6).

**Stack:** Kotlin, Jetpack Compose, Material 3, Navigation Compose, Activity Compose. `minSdk 26`. Tidak perlu library UI tambahan.

**Boleh berbeda per proyek** (tampilannya tetap sama):
- Navigasi: untuk sedikit layar, atau layar yang menahan view agar tetap terpasang (misalnya WebView), pakai state `sealed` di ViewModel + `AnimatedContent` sebagai ganti Navigation Compose.
- `minSdk` boleh lebih rendah (misalnya 24). Splash bawaan sistem tetap hanya Android 12+.
- Pilihan tema boleh disimpan di `SharedPreferences`.
- Nama tema dan objek token bebas (`VideoDownloaderTheme`, `AppTheme.colors`).
- Composable layar boleh menerima beberapa lambda, tidak harus satu `onEvent`.

Bagian yang ditandai **(opsional)** hanya berlaku kalau aplikasinya punya fitur itu. Jangan membuat fiturnya demi mengikuti template.

---

## 2. Prinsip

1. **Monokrom.** Hanya hitam, putih, abu-abu. Satu-satunya warna lain adalah merah `danger`, khusus tombol destruktif dan pesan error.
2. **Datar.** Tanpa gradien dan bayangan. Pemisah memakai garis 1dp. Bayangan hanya ada di FAB dan dialog.
3. **Dark adalah desain utama**, light adalah kebalikannya persis.
4. **Satu aksi utama per layar.**
5. **Tampilkan hanya yang berisi.** Field kosong tidak muncul di layar detail.
6. **Layar tidak boleh melompat.** Area pesan error punya tinggi minimum tetap.
7. **Semua nilai lewat token.** Tidak ada `Color(0x…)`, `.sp`, atau angka `dp` lepas di file layar.

---

## 3. Warna

### 3.1 Token

| Token | Dark | Light | Dipakai untuk |
|---|---|---|---|
| `bg` | `#000000` | `#FFFFFF` | latar layar, top bar |
| `surface` | `#0F0F0F` | `#F5F5F5` | kartu, track segmented, sheet |
| `surfaceHigh` | `#1A1A1A` | `#EBEBEB` | text field, dialog, menu, snackbar, item yang diangkat |
| `outline` | `#2A2A2A` | `#D6D6D6` | divider 1dp, border field, lingkaran |
| `textPrimary` | `#FFFFFF` | `#000000` | judul, isi, ikon utama |
| `textSecondary` | `#8A8A8A` | `#6A6A6A` | baris kedua, label, caption, ikon pendukung |
| `accent` | `#FFFFFF` | `#000000` | tombol utama, FAB, pilihan aktif |
| `onAccent` | `#000000` | `#FFFFFF` | isi di atas `accent` |
| `danger` | `#FF453A` | `#D70015` | **hanya** tombol hapus di dialog dan error validasi |

### 3.2 Pemetaan ke Material 3

Semua slot `ColorScheme` diisi dari token, supaya komponen bawaan tidak pernah jatuh ke palet ungu default. **Dynamic color dimatikan.**

| Slot M3 | Token |
|---|---|
| `primary`, `primaryContainer` | `accent` |
| `onPrimary`, `onPrimaryContainer`, `inversePrimary` | `onAccent` |
| `secondary`, `tertiary` | `textSecondary` |
| `secondaryContainer`, `tertiaryContainer`, `surfaceVariant`, `errorContainer` | `surfaceHigh` |
| `background`, `surfaceDim`, `surfaceContainerLowest`, `surfaceTint` | `bg` |
| `surface`, `surfaceContainerLow`, `surfaceContainer` | `surface` |
| `surfaceContainerHigh`, `surfaceContainerHighest`, `surfaceBright` | `surfaceHigh` |
| `onBackground`, `onSurface` | `textPrimary` |
| `onSurfaceVariant` | `textSecondary` |
| `outline`, `outlineVariant` | `outline` |
| `error` | `danger` |
| `scrim` | hitam |

### 3.3 Kontras (dihitung, WCAG)

| Teks | di `bg` | di `surface` | di `surfaceHigh` |
|---|---|---|---|
| Dark `textPrimary` | 21,00 | 19,17 | 17,40 |
| Dark `textSecondary` | 6,08 | 5,55 | 5,04 |
| Dark `danger` | 6,16 | 5,63 | 5,11 |
| Light `textPrimary` | 21,00 | 19,26 | 17,62 |
| Light `textSecondary` | 5,41 | 4,96 | 4,54 |
| Light `danger` | 5,38 | 4,94 | 4,52 |

`textSecondary` terang memakai `#6A6A6A` (bukan `#6B6B6B`, yang hanya 4,47:1 di atas `surfaceHigh`).

Jangan menambah abu-abu yang lebih terang untuk teks.

### 3.4 Mode tema

`System` (default), `Light`, `Dark`. Simpan pilihan (DataStore atau SharedPreferences), baca sekali sebelum frame pertama agar tidak berkedip, dan beri tahu sistem lewat `setApplicationNightMode` (Android 12+). Ikon status bar dan navigation bar mengikuti tema aplikasi, bukan tema HP. Bar transparan (edge to edge).

---

## 4. Tipografi

**Font:** Inter Regular 400, Medium 500, SemiBold 600. Mono: JetBrains Mono Regular 400. Keduanya berlisensi SIL OFL.

File di `app/src/main/res/font/`:
`inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `jetbrains_mono_regular.ttf`

Font **dibundel di APK**, bukan Downloadable Google Fonts.

| Gaya | Ukuran / tinggi baris | Bobot | Letter spacing | Dipakai untuk | Slot M3 |
|---|---|---|---|---|---|
| Display | 32 / 40sp | 600 | −0,2sp | judul besar layar kunci/onboarding | `display*` |
| Title | 22 / 28sp | 600 | −0,2sp | judul top bar, dialog, langkah | `headline*`, `titleLarge` |
| Body | 16 / 24sp | 400 | 0 | isi, baris setting, input | `bodyLarge`, `bodyMedium` |
| Body Medium | 16 / 24sp | 500 | 0 | nama item di list, huruf monogram | `titleMedium` |
| Label | 14 / 20sp | 500 | +0,1sp | teks tombol, label field | `titleSmall`, `labelLarge`, `labelMedium` |
| Caption | 12 / 16sp | 400 | 0 | baris kedua, label detail, error | `bodySmall`, `labelSmall` |
| Key Digit | 28 / 36sp | 400 | 0 | angka di PIN pad | di luar M3 |
| Mono Body | 16 / 24sp | 400 | 0 | password, PIN, kode | di luar M3 |

- Header seksi memakai Body Medium dengan bobot 600.
- Penekanan (hasil pencarian) memakai **SemiBold**, bukan warna.
- Judul panjang: 1 baris di top bar, maksimal 2 baris di list, selalu dengan ellipsis.

### 4.1 Ukuran font layar Pengaturan

Pengecualian dari pemetaan umum di atas: layar Pengaturan memakai ukuran berikut apa adanya.

| Teks | Gaya (slot M3) | Ukuran / tinggi baris | Bobot | Warna |
|---|---|---|---|---|
| Judul top bar ("Settings") | Title (`titleLarge`) | 22 / 28sp, spasi −0,2sp | 600 | `textPrimary` |
| Header seksi (Appearance, Privacy, About) | Body (`bodyLarge`) | 16 / 24sp | 600 | `textPrimary` |
| Label pilihan (Theme, Language) | Body (`bodyLarge`) | 16 / 24sp | 400 | `textPrimary` |
| Teks pendukung di bawah label | Caption (`bodySmall`) | 12 / 16sp | 400 | `textSecondary` |
| Opsi segmented | Label (`labelLarge`) | 14 / 20sp, spasi +0,1sp | 500; terpilih 600 | `textPrimary`; terpilih `onAccent` |
| Paragraf Privacy | Body (`bodyMedium`) | 16 / 24sp | 400 | `textSecondary` |
| About: nama aplikasi | Body Medium (`titleMedium`) | 16 / 24sp | 500 | `textPrimary` |
| About: versi | Label (`labelLarge`), angka tabular | 14 / 20sp | 500 | `textSecondary` |
| About: lisensi | Caption (`bodySmall`) | 12 / 16sp | 400 | `textSecondary` |
| About: copyright | Label (`labelLarge`) | 14 / 20sp | 500 | `textPrimary` |

- Semua ukuran dalam `sp`, jadi ikut skala font sistem sampai 200%.
- Mulai skala 150% opsi segmented disusun ke bawah dan judul top bar boleh dua baris.
- Header seksi sengaja 16sp SemiBold, tidak lebih besar: hierarkinya dari bobot dan jarak 32dp.

---

## 5. Spacing, ukuran, bentuk

### 5.1 Grid 4dp

| Nilai | Dipakai untuk |
|---|---|
| 2dp | jarak judul ↔ baris kedua dalam satu row |
| 4dp | jarak rapat: label ↔ nilai, dalam segmented |
| 8dp | padding vertikal row, label ↔ field, judul ↔ body |
| 16dp | jarak elemen dalam row, antar field di langkah, margin FAB, padding kartu |
| 20dp | **padding horizontal layar**, jarak antar field di form |
| 32dp | jarak antar seksi, padding vertikal layar alur |

### 5.2 Ukuran tetap

| Elemen | Ukuran |
|---|---|
| Top bar | 64dp (default M3) |
| Row list / setting / detail | min 64dp |
| Area sentuh | min 48×48dp |
| Tombol selebar layar | min 48dp, bentuk pil |
| Text field | 56dp (default M3) |
| FAB | 56dp, margin 16dp |
| Ikon | 24dp |
| Ikon empty state | 48dp |
| Avatar monogram | 40dp |
| Divider / border | 1dp |
| Border field fokus | 2dp (default M3) |
| Inset divider list beravatar | 72dp (20 + 40 + 12) |
| Inset divider setting | 20dp |
| Tombol PIN pad | 72dp, jarak 24dp horizontal, 16dp vertikal |
| Titik PIN | 12dp, jarak 16dp |
| Area pesan | min 48dp |
| Spinner proses | 40dp, garis 4dp (default M3) |
| Progress bar linear | 4dp, ujung rata, tanpa celah |
| Label durasi di thumbnail | jarak 8dp dari tepi, padding 8×4dp |
| Area progress | min 288dp |
| Dialog | lebar 280–560dp, padding 24dp (default M3) |

### 5.3 Bentuk (corner radius)

| Elemen | Radius | Slot M3 |
|---|---|---|
| Field, search | 12dp | `extraSmall` |
| Kartu, menu, snackbar, segmented, row diangkat | 12dp | `small`, `medium` |
| Dialog | 12dp | `extraLarge` |
| FAB | 16dp | `large` |
| Tombol | pil (default M3) | — |
| Avatar, tombol PIN, titik | lingkaran | `CircleShape` |
| Label kecil di atas gambar | 4dp | token sendiri (`BadgeShape`) |

---

## 6. Ikon

- **Material Symbols Outlined**, 24dp, weight 400, fill 0. Filled hanya untuk status aktif.
- Unduh sebagai Android Vector dari fonts.google.com/icons, simpan sebagai `res/drawable/ic_<nama>_outlined.xml`.
- Warna: `textPrimary` untuk aksi, `textSecondary` untuk pendukung (chevron, drag handle, empty state).
- Setiap icon button punya `contentDescription`. Ikon dekoratif memakai `null`.

Ikon yang dipakai kode bagian 15:
`add`, `arrow_back`, `backspace`, `check`, `chevron_right`, `close`, `content_copy`, `fingerprint`, `lock`, `more_vert`, `visibility`, `visibility_off`.

Tambahan yang sering dipakai: `search`, `sort`, `edit`, `delete`, `drag_indicator`.

---

## 7. Tata letak layar

Semua layar memakai `Scaffold` dengan `containerColor = bg`. Layar yang isinya bisa panjang **wajib bisa di-scroll**. Layar berisi input memakai `imePadding()`. Kalau activity sudah memakai `safeDrawingPadding()` (termasuk keyboard), `Scaffold` diberi `contentWindowInsets = WindowInsets(0, 0, 0, 0)` agar jaraknya tidak dobel.

Tidak ada bottom navigation bar. Navigasi berupa tumpukan layar dengan tombol kembali.

### 7.1 Daftar (home) (opsional)
```
┌──────────────────────────────────┐
│ Nama Aplikasi        🔍  ⇅   ⋮  │  top bar 64dp
├──────────────────────────────────┤
│ (A)  Judul item              ›   │  row 64dp
│      baris kedua                 │
│      ─────────────────────────── │  divider inset 72dp
│ (B)  Judul item              ›   │
│                            [ + ] │  FAB kanan bawah, 16dp
└──────────────────────────────────┘
```
- Maksimal 3 ikon di top bar. Sisanya masuk overflow menu.
- List diberi padding bawah 96dp (row + 2× margin FAB) agar item terakhir tidak tertutup FAB.
- FAB hilang saat scroll turun, muncul saat scroll naik.
- Mode cari: top bar berubah menjadi tombol kembali + field cari. Back pertama menutup pencarian.

### 7.2 Detail (opsional)
```
┌──────────────────────────────────┐
│ ←  Judul item            ✎   🗑 │
├──────────────────────────────────┤
│ Label (caption, abu)         ⧉   │
│ Nilai (body)                     │
│ Password                   👁 ⧉  │
│ ••••••••••••                     │
└──────────────────────────────────┘
```
- Tanpa divider. Padding vertikal konten 8dp.
- Nilai rahasia disamarkan dengan jumlah titik **tetap** (12 untuk password, 6 untuk PIN).

### 7.3 Form (tambah / ubah) (opsional)
```
┌──────────────────────────────────┐
│ ←  Add item                 Save │  Save = TextButton
├──────────────────────────────────┤
│  Label                           │
│  ┌────────────────────────────┐  │
│  │ isi                        │  │  padding 20dp, atas-bawah 16dp
│  └────────────────────────────┘  │  jarak antar field 20dp
│  Pesan error (caption, merah)    │
└──────────────────────────────────┘
```
- Satu form dipakai untuk tambah dan ubah.
- `Save` nonaktif (abu) sampai valid, dan saat belum ada perubahan.
- Error muncul setelah field ditinggalkan atau saat Save, bukan saat pertama mengetik.
- Aturan "isi minimal satu" ditulis sekali di atas grup field.
- Keluar dengan perubahan belum disimpan → dialog "Discard changes?".

### 7.4 Alur bertahap (konfirmasi, ekspor, impor, onboarding) (opsional)
```
┌──────────────────────────────────┐
│ ←  Judul alur                    │
├──────────────────────────────────┤
│  Judul langkah (Title)           │  padding 20dp / 32dp
│  Penjelasan (Body, abu)          │  jarak antar blok 32dp
│                                  │
│  [ field / pilihan ]             │
│         pesan (min 48dp)         │
│  (        Tombol utama        )  │  selebar layar
│  (        Tombol kedua        )  │  outlined atau teks
└──────────────────────────────────┘
```
Satu layar, isi diganti per langkah. Judul rata kiri untuk form, rata tengah untuk layar PIN.

### 7.5 Kunci / PIN (opsional)
```
        Nama Aplikasi          Display, tengah
        Enter your PIN         Body, abu
        ● ● ● ○ ○ ○ ○ ○
        (pesan, min 48dp)
          1     2     3
          4     5     6
          7     8     9
        finger  0     ⌫
```
Tanpa top bar. Kolom di tengah, jarak antar blok 32dp.

### 7.6 Pengaturan
Urutan seksi: **Appearance** (Theme, Language) → seksi fitur (misalnya **Security**) → **Privacy** (satu paragraf, abu, padding 20dp × 8dp; hanya menyebut hal yang benar) → **About** (nama, versi, lisensi, copyright). Ukuran font: lihat 4.1.
- Header seksi: atas 32dp, bawah 8dp.
- Row yang membuka layar lain punya chevron. Row aksi langsung tidak.
- Pilihan 2–3 opsi memakai segmented di bawah label, bukan dropdown.
- Divider inset 20dp, hanya di antara item dalam satu seksi.

### 7.7 Keadaan khusus

| Keadaan | Tampilan |
|---|---|
| Memuat awal | layar kosong warna `bg` (tanpa spinner untuk muat singkat) |
| Proses lama | spinner 40dp + satu kalimat, di tengah; boleh satu baris hitungan (`Label`, abu) di bawahnya; aksi (`Cancel`) menempel di bawah layar |
| Kosong | ikon 48dp abu + judul (Body Medium) + caption ajakan, di tengah |
| Tidak ada hasil cari | satu caption di tengah: `No results for "x"` |
| Gagal memuat | ikon + kalimat sebab dan cara pulih. Kalau pengguna tetap di layar yang sama, cukup area pesan di atas tombol utama |

---

## 8. Komponen

| Komponen | Spesifikasi | Kode |
|---|---|---|
| Top bar | latar `bg`, tanpa elevasi, tidak berubah warna saat scroll | `appTopAppBarColors`, `BackIconButton` |
| Tombol utama | `accent` penuh, teks `onAccent`, Label, selebar layar, min 48dp | `PrimaryButton` |
| Tombol kedua | outline 1dp, teks `textPrimary` | `SecondaryButton` |
| Tombol teks | tanpa latar, teks `textPrimary` | `PlainButton` |
| FAB | `accent`, ikon `onAccent`, radius 16dp, satu per aplikasi | `AppFab` |
| Text field | outline, isi `surfaceHigh`, **label di atas** (bukan floating), border fokus `textPrimary`, error caption merah di bawah | `AppTextField` |
| Search field | isi `surfaceHigh`, radius 12dp, tanpa underline, tombol × bila terisi | `SearchField` |
| Row list | avatar · judul + baris kedua · chevron | `ListRow`, `InsetDivider` |
| Avatar monogram | lingkaran 40dp, border `outline`, huruf pertama kapital, sama untuk semua item | `MonogramAvatar` |
| Row detail | label caption · nilai · tombol salin (+ mata) | `DetailRow` |
| Row setting | label + teks pendukung · chevron | `SettingsRow` |
| Row switch | seluruh baris bisa ditekan | `SwitchRow` |
| Row radio | seluruh baris bisa ditekan, judul + penjelasan | `RadioRow` |
| Segmented | track `surface` + border, opsi terpilih `accent` | `SegmentedChoice` |
| Kartu info | border 1dp, radius 12dp, padding 16dp, tanpa isi warna | `InfoBox` |
| Dialog | `surfaceHigh`, judul Title, body Body abu, tombol teks saja; destruktif merah | `ConfirmDialog` |
| Snackbar | `surfaceHigh`, teks `textPrimary`, radius 12dp | `AppSnackbarHost` |
| Menu | `surfaceHigh`, radius 12dp, item aktif diberi centang di kanan | `AppMenu`, `AppMenuItem` |
| Header layar | judul Title + body abu | `ScreenHeader` |
| Area pesan | min 48dp, teks tengah, diumumkan TalkBack | `MessageBox` |
| Progress | spinner `textPrimary`, track `outline` | `ProgressState` |
| Empty state | lihat 7.7 | `EmptyState` |
| PIN pad dan titik | lihat 5.2 dan 7.5 | `PinPad`, `PinDots` |

**Kapan pakai apa**
- Konfirmasi hapus / tidak bisa dibatalkan → `ConfirmDialog` dengan `destructive = true`.
- "Buang perubahan?" → `ConfirmDialog` dengan `destructive = false` (merah hanya untuk hapus).
- Hasil aksi singkat ("Deleted", "Copied") → snackbar, tanpa tombol.
- Kesalahan input → di bawah field. Kesalahan proses → `MessageBox` di atas tombol utama.

- Satu layar dengan input dan proses (misalnya kolom link): satu area pesan min 48dp di antara field dan tombol utama. Kesalahan isian tampil Caption rata kiri, kesalahan proses Body di tengah.
- Judul top bar satu baris dengan ellipsis; mulai skala font 150% boleh dua baris. Top bar memakai tinggi minimum 64dp, bukan tinggi tetap.
- Snackbar bawaan Material selalu berbayang. Buat sendiri: `Surface` datar, `surfaceHigh`, border `outline` 1dp.
- Segmented: mulai skala font 150% opsinya disusun ke bawah.

### 8.1 Kartu media dan unduhan (opsional)

Dari aplikasi Video Downloader.

| Bagian | Spesifikasi |
|---|---|
| Kartu | `surface`, border 1dp, radius 12dp; thumbnail di atas, isi padding 16dp; jarak antar kartu 16dp |
| Thumbnail | 16:9, crop, tanpa pewarnaan. Tanpa gambar: `surfaceHigh` + ikon `play_arrow` 48dp abu |
| Label durasi | kanan bawah, putih di atas hitam 75% (sama di kedua tema), Caption tabular |
| Judul | Body Medium, maks 2 baris |
| Rincian | Label tabular, dipisah `·`; `~` untuk perkiraan |
| Sumber | Caption abu, 1 baris |
| Belum diunduh | tombol utama `Download` |
| Antre / berjalan / menyimpan | progress bar 4dp (`textPrimary` di atas `outline`), di bawahnya label + tombol teks `Cancel` (hilang kalau tidak bisa dibatalkan) |
| Selesai | ikon centang + teks, tanpa warna; tombol kedua `Open video` |
| Selesai tetapi bermasalah, atau gagal | teks `danger` yang menyebut masalahnya; tombol kedua `Try again` |

---

## 9. Gerak dan haptik

| Gerak | Durasi | Detail |
|---|---|---|
| Pindah layar maju | 200ms | fade in + geser 8dp dari kanan; layar lama fade out |
| Kembali | 200ms | fade; layar yang ditutup geser 8dp ke kanan |
| FAB muncul / hilang | 200ms | fade + skala 0,9 ↔ 1 |
| Angkat item (drag) | 150ms | skala 1,02 + `surfaceHigh` + border |
| Salah input (shake) | 200ms | geser horizontal ±12dp, mengecil |

Easing selalu `FastOutSlowInEasing`. Tanpa pantulan (spring). Hormati setelan "hapus animasi" di sistem. Dengan `AnimatedContent`, pakai `contentKey` jenis layar supaya perubahan status di dalam satu layar tidak membongkar isinya.

| Haptik | Kapan |
|---|---|
| `KeyboardTap` | tekan tombol PIN |
| `Reject` | input salah |
| `GESTURE_START` / `GESTURE_END` | mulai dan selesai drag |

---

## 10. Splash screen dan ikon aplikasi

### Splash
- Latar `bg`, **hanya ikon aplikasi di tengah. Tanpa teks, tanpa nama aplikasi, tanpa logo bawah.**
- Ikon berwarna `textPrimary`.
- Android 12+: splash bawaan sistem (`windowSplashScreen*`). Android 8–11: `windowBackground` pada tema pembuka.
- Tanpa jeda buatan dan tanpa animasi. Tanpa library `core-splashscreen`.
- Ikon Android 12+ harus dibungkus `animated-vector` (animasi kosong). Vector biasa di-rasterisasi lalu diperbesar sehingga buram.
- Perlu folder `values-night-v31`, karena kualifier `night` mengalahkan versi API.

### Ikon aplikasi
- Adaptive icon: latar hitam polos, glyph putih bergaya garis.
- Canvas 108dp, konten di dalam safe zone 66dp, tebal garis 4, ujung garis bulat.
- Sediakan layer `monochrome` (themed icon).
- Glyph splash memakai gambar yang sama.
- Pengecualian: glyph boleh isi penuh kalau lebih terbaca saat kecil (tepi tetap bulat, garis tepi 7). Contoh Video Downloader: segitiga putar ke bawah di atas garis.
- Ikon notifikasi memakai bentuk yang sama pada canvas 24dp.

---

## 11. Aksesibilitas (wajib)

- Kontras teks ≥ 4,5:1 (lihat 3.3).
- Area sentuh ≥ 48dp.
- Font scale 200% tidak terpotong: pakai `heightIn(min = …)`, **jangan** `height(…)` untuk wadah teks.
- Layar panjang bisa di-scroll.
- Judul diberi `semantics { heading() }`.
- Pesan yang berubah memakai `liveRegion = Polite`.
- Toggle dan radio: seluruh baris adalah satu elemen untuk TalkBack.
- Titik PIN diumumkan "3 of 8 digits entered", angkanya tidak pernah diucapkan.
- Aksi drag punya alternatif aksi "Move up / Move down".
- Tiap layar punya `@Preview`: dark, light, font scale 2.0, dan keadaan kosong/error.

---

## 12. Gaya tulisan (microcopy)

- **Sentence case** untuk semua: "Add entry", bukan "Add Entry".
- Pendek dan lugas. Tanpa emoji, tanpa tanda seru, tanpa "Oops".
- Tombol memakai kata kerja: `Save`, `Delete`, `Continue`, `Choose a file`.
- Dialog destruktif: judul menyebut objek (`Delete "Google"?`), body menyebut akibat (`This can't be undone.`).
- Error menyebut perbaikannya: `Max 64 characters`, `At least 12 characters`.
- Kegagalan menyebut apa yang tetap aman: `Import failed. Nothing was changed.`
- Proses diakhiri elipsis: `Opening the file…`. Yang sudah menampilkan angka tidak perlu (`Downloading 45%`).
- Semua teks di `strings.xml`, tidak ditulis langsung di composable. Pakai `plurals` untuk jumlah.

---

## 13. Larangan

Warna aksen berwarna · gradien · bayangan (kecuali FAB dan dialog) · dynamic color · logo merek atau favicon · emoji di UI · ilustrasi · skeuomorphism · glassmorphism atau blur · lebih dari satu FAB · bottom navigation bar · animasi memantul · teks di splash screen · label field floating · ikon filled sebagai hiasan.

---

## 14. Checklist

- [ ] Tidak ada `Color(0x…)` atau `.sp` di luar `ui/theme`
- [ ] Semua jarak dan ukuran memakai `Dimens`
- [ ] Preview dark, light, dan font 200% tampil benar
- [ ] Semua icon button punya `contentDescription`
- [ ] Area sentuh ≥ 48dp
- [ ] Merah hanya untuk hapus dan error
- [ ] Keadaan kosong, memuat, dan gagal sudah ada
- [ ] Layar tidak melompat saat pesan muncul
- [ ] Composable layar stateless (`state` + `onEvent`)

### Struktur folder UI
```
ui/
├── theme/        Color.kt, Type.kt, Shape.kt, Theme.kt, ThemeMode.kt
├── components/   Chrome.kt, Buttons.kt, Inputs.kt, Rows.kt, Feedback.kt, Pin.kt
├── navigation/   NavGraph.kt, Transitions.kt
└── <fitur>/      XxxScreen.kt (stateless), XxxViewModel.kt
```

---

## 15. Kode siap salin

Ganti `com.example.app` dengan package aplikasimu, dan `Theme.App` dengan nama tema aplikasimu.

### 15.1 Tema

#### File: `app/src/main/java/com/example/app/ui/theme/Color.kt`
```kotlin
package com.example.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Satu-satunya tempat literal Color(0x...) diperbolehkan.
internal val Black = Color(0xFF000000)
internal val White = Color(0xFFFFFFFF)

@Immutable
data class AppColors(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
)

internal val DarkAppColors = AppColors(
    bg = Black,
    surface = Color(0xFF0F0F0F),
    surfaceHigh = Color(0xFF1A1A1A),
    outline = Color(0xFF2A2A2A),
    textPrimary = White,
    textSecondary = Color(0xFF8A8A8A),
    accent = White,
    onAccent = Black,
    danger = Color(0xFFFF453A),
)

internal val LightAppColors = AppColors(
    bg = White,
    surface = Color(0xFFF5F5F5),
    surfaceHigh = Color(0xFFEBEBEB),
    outline = Color(0xFFD6D6D6),
    textPrimary = Black,
    textSecondary = Color(0xFF6A6A6A),
    accent = Black,
    onAccent = White,
    danger = Color(0xFFD70015),
)
```

#### File: `app/src/main/java/com/example/app/ui/theme/Type.kt`
```kotlin
package com.example.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.app.R

val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

val MonoFamily = FontFamily(Font(R.font.jetbrains_mono_regular, FontWeight.Normal))

private val Display = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
    fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.2).sp,
)
private val Title = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
    fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp,
)
private val Body = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp,
)
private val BodyMedium = Body.copy(fontWeight = FontWeight.Medium)
private val Label = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Medium,
    fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
)
private val Caption = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Normal,
    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
)

val PinKeyDigit = Body.copy(fontSize = 28.sp, lineHeight = 36.sp)
val MonoBody = Body.copy(fontFamily = MonoFamily)

internal val AppTypography = Typography(
    displayLarge = Display,
    displayMedium = Display,
    displaySmall = Display,
    headlineLarge = Title,
    headlineMedium = Title,
    headlineSmall = Title,
    titleLarge = Title,
    titleMedium = BodyMedium,
    titleSmall = Label,
    bodyLarge = Body,
    bodyMedium = Body,
    bodySmall = Caption,
    labelLarge = Label,
    labelMedium = Label,
    labelSmall = Caption,
)
```

#### File: `app/src/main/java/com/example/app/ui/theme/Shape.kt`
```kotlin
package com.example.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

internal val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

object Dimens {
    val Grid = 4.dp
    val ScreenPaddingH = 20.dp
    val SectionGap = 32.dp
    val ListRowHeight = 64.dp
    val ListDividerInset = 72.dp
    val Divider = 1.dp
    val MonogramSize = 40.dp
    val IconSize = 24.dp
    val EmptyStateIconSize = 48.dp
    val MinTouchTarget = 48.dp
    val MessageMinHeight = 48.dp
    val ProgressMinHeight = 288.dp
    val FabMargin = 16.dp
    val PinKeySize = 72.dp
    val PinDotSize = 12.dp
    val PinDotGap = 16.dp
    val PinKeyGapH = 24.dp
    val PinKeyGapV = 16.dp
    val PinShakeOffset = 12.dp
    val ScreenTransitionSlide = 8.dp
}

object Motion {
    const val SHAKE_MILLIS = 200
    const val SHORT_MILLIS = 200
    const val DRAG_LIFT_MILLIS = 150
}
```

#### File: `app/src/main/java/com/example/app/ui/theme/Theme.kt`
```kotlin
package com.example.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf

private fun AppColors.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        inversePrimary = onAccent,
        secondary = textSecondary,
        onSecondary = bg,
        secondaryContainer = surfaceHigh,
        onSecondaryContainer = textPrimary,
        tertiary = textSecondary,
        onTertiary = bg,
        tertiaryContainer = surfaceHigh,
        onTertiaryContainer = textPrimary,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceHigh,
        onSurfaceVariant = textSecondary,
        surfaceTint = bg,
        inverseSurface = textPrimary,
        inverseOnSurface = bg,
        error = danger,
        onError = bg,
        errorContainer = surfaceHigh,
        onErrorContainer = danger,
        outline = outline,
        outlineVariant = outline,
        scrim = Black,
        surfaceBright = surfaceHigh,
        surfaceDim = bg,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHigh,
    )
}

private val DarkScheme = DarkAppColors.toColorScheme(dark = true)
private val LightScheme = LightAppColors.toColorScheme(dark = false)

private val LocalAppColors = staticCompositionLocalOf { DarkAppColors }

@Composable
@ReadOnlyComposable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun AppTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAppColors provides if (darkTheme) DarkAppColors else LightAppColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

/** Token semantik: `AppTokens.colors.textSecondary`. */
object AppTokens {
    val colors: AppColors
        @Composable @ReadOnlyComposable
        get() = LocalAppColors.current
}
```

#### File: `app/src/main/java/com/example/app/ui/theme/ThemeMode.kt`
```kotlin
package com.example.app.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Agar latar window, splash, dan dialog sistem ikut tema aplikasi (Android 12+). */
object ThemeSystemSync {
    fun apply(context: Context, mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val manager = context.getSystemService(UiModeManager::class.java) ?: return
        manager.setApplicationNightMode(
            when (mode) {
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
            },
        )
    }
}
```

#### File: `app/src/main/java/com/example/app/MainActivity.kt`
```kotlin
package com.example.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import com.example.app.ui.theme.AppTheme
import com.example.app.ui.theme.ThemeMode
import com.example.app.ui.theme.ThemeSystemSync
import com.example.app.ui.theme.isDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Ganti tema splash dengan tema normal sebelum apa pun digambar.
        setTheme(R.style.Theme_App)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // TODO: baca dari DataStore.
        val themeMode = ThemeMode.SYSTEM
        ThemeSystemSync.apply(this, themeMode)

        setContent {
            val dark = themeMode.isDark()
            LaunchedEffect(dark) {
                val bars = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            AppTheme(darkTheme = dark) {
                Scaffold(containerColor = MaterialTheme.colorScheme.background) { _ -> }
            }
        }
    }
}
```

### 15.2 Komponen

#### File: `app/src/main/java/com/example/app/ui/components/Chrome.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.example.app.ui.theme.Dimens
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.res.painterResource
import com.example.app.R
import com.example.app.ui.theme.Motion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun appTopAppBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.background,
    titleContentColor = MaterialTheme.colorScheme.onBackground,
    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
    actionIconContentColor = MaterialTheme.colorScheme.onBackground,
)

@Composable
fun BackIconButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_arrow_back_outlined), contentDescription = description)
    }
}

@Composable
fun AppSnackbarHost(hostState: SnackbarHostState) {
    // Snackbar bawaan selalu berbayang, jadi bentuknya dibuat sendiri.
    SnackbarHost(hostState) { data ->
        Surface(
            modifier = Modifier.padding(Dimens.Grid * 4).fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(Dimens.Divider, MaterialTheme.colorScheme.outline),
        ) {
            Text(data.visuals.message, Modifier.padding(Dimens.Grid * 4), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun AppFab(visible: Boolean, description: String, onClick: () -> Unit) {
    val spec = tween<Float>(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spec) + scaleIn(spec, initialScale = 0.9f),
        exit = fadeOut(spec) + scaleOut(spec, targetScale = 0.9f),
    ) {
        FloatingActionButton(
            onClick = onClick,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Icon(painterResource(R.drawable.ic_add_outlined), contentDescription = description)
        }
    }
}

/** Sembunyi saat scroll turun, muncul lagi saat scroll naik. */
@Composable
fun LazyListState.fabVisibleOnScroll(): Boolean {
    var visible by remember(this) { mutableStateOf(true) }
    LaunchedEffect(this) {
        var previous = firstVisibleItemIndex to firstVisibleItemScrollOffset
        snapshotFlow { firstVisibleItemIndex to firstVisibleItemScrollOffset }.collect { current ->
            val (index, offset) = current
            val (prevIndex, prevOffset) = previous
            if (current != previous) visible = index < prevIndex || (index == prevIndex && offset < prevOffset)
            previous = current
        }
    }
    return visible
}

/** Icon button yang membuka menu. [content] menerima fungsi penutup menu. */
@Composable
fun AppMenu(iconRes: Int, description: String, content: @Composable (dismiss: () -> Unit) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(iconRes), contentDescription = description)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
        ) {
            content { expanded = false }
        }
    }
}

@Composable
fun AppMenuItem(label: String, onClick: () -> Unit, checked: Boolean = false) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyLarge) },
        trailingIcon = if (checked) {
            { Icon(painterResource(R.drawable.ic_check_outlined), contentDescription = null) }
        } else {
            null
        },
        onClick = onClick,
    )
}
```

#### File: `app/src/main/java/com/example/app/ui/components/Buttons.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.app.ui.theme.Dimens

private val FullWidthButton = Modifier
    .fillMaxWidth()
    .heightIn(min = Dimens.MinTouchTarget)

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, modifier = FullWidthButton) { Text(text) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = FullWidthButton) {
        Text(text, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
fun PlainButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, modifier = FullWidthButton) {
        Text(
            text,
            color = if (enabled) {
                MaterialTheme.colorScheme.onBackground
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
        },
        text = {
            Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    confirmText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        },
    )
}
```

#### File: `app/src/main/java/com/example/app/ui/components/Inputs.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import com.example.app.R
import com.example.app.ui.theme.AppTokens
import com.example.app.ui.theme.Dimens
import com.example.app.ui.theme.MonoBody

/** Label di atas, isi surfaceHigh, error di bawah. [secret] menambah tombol mata. */
@Composable
fun AppTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    secret: Boolean = false,
    showDescription: String = "Show",
    hideDescription: String = "Hide",
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    error?.let { error(it) }
                },
            singleLine = true,
            isError = error != null,
            textStyle = if (secret) MonoBody else MaterialTheme.typography.bodyLarge,
            shape = MaterialTheme.shapes.extraSmall,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = scheme.surfaceContainerHigh,
                unfocusedContainerColor = scheme.surfaceContainerHigh,
                errorContainerColor = scheme.surfaceContainerHigh,
                disabledContainerColor = scheme.surfaceContainerHigh,
                focusedBorderColor = scheme.onBackground,
                unfocusedBorderColor = scheme.outline,
                errorBorderColor = scheme.error,
                cursorColor = scheme.onBackground,
                errorCursorColor = scheme.error,
                focusedTextColor = scheme.onBackground,
                unfocusedTextColor = scheme.onBackground,
                errorTextColor = scheme.onBackground,
                focusedTrailingIconColor = scheme.onBackground,
                unfocusedTrailingIconColor = scheme.onSurfaceVariant,
                errorTrailingIconColor = scheme.onBackground,
            ),
            visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = keyboardType,
                imeAction = imeAction,
            ),
            keyboardActions = keyboardActions,
            trailingIcon = if (secret) {
                {
                    IconButton(onClick = { revealed = !revealed }) {
                        Icon(
                            painterResource(
                                if (revealed) R.drawable.ic_visibility_off_outlined else R.drawable.ic_visibility_outlined,
                            ),
                            contentDescription = if (revealed) hideDescription else showDescription,
                        )
                    }
                }
            } else {
                null
            },
        )
        error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.error) }
    }
}

@Composable
fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    clearDescription: String,
    modifier: Modifier = Modifier,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    val scheme = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = {
            Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(painterResource(R.drawable.ic_close_outlined), contentDescription = clearDescription)
                }
            }
        } else {
            null
        },
        shape = MaterialTheme.shapes.extraSmall,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = scheme.surfaceContainerHigh,
            unfocusedContainerColor = scheme.surfaceContainerHigh,
            focusedTextColor = scheme.onBackground,
            unfocusedTextColor = scheme.onBackground,
            cursorColor = scheme.onBackground,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            focusedTrailingIconColor = scheme.onBackground,
            unfocusedTrailingIconColor = scheme.onSurfaceVariant,
        ),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = keyboardActions,
    )
}

@Composable
fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTokens.colors
    val shape = MaterialTheme.shapes.medium
    val track = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(colors.surface)
        .border(Dimens.Divider, colors.outline, shape)
        .padding(Dimens.Grid)
        .selectableGroup()
    val gap = Arrangement.spacedBy(Dimens.Grid)
    val option: @Composable (T, Modifier) -> Unit = { value, place ->
            val isSelected = value == selected
            Box(
                modifier = place
                    .heightIn(min = Dimens.MinTouchTarget)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (isSelected) colors.accent else colors.surface)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(value) }
                    .padding(Dimens.Grid * 2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(value),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) colors.onAccent else colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
            }
    }
    // Mulai skala font 150% disusun ke bawah supaya kata tidak terpotong di tengah.
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(track, verticalArrangement = gap) { options.forEach { option(it, Modifier.fillMaxWidth()) } }
    } else {
        Row(track, horizontalArrangement = gap) { options.forEach { option(it, Modifier.weight(1f)) } }
    }
}
```

#### File: `app/src/main/java/com/example/app/ui/components/Rows.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.example.app.R
import com.example.app.ui.theme.Dimens
import com.example.app.ui.theme.MonoBody

@Composable
fun MonogramAvatar(text: String, modifier: Modifier = Modifier) {
    val trimmed = text.trim()
    val letter = if (trimmed.isEmpty()) "" else trimmed.substring(0, trimmed.offsetByCodePoints(0, 1)).uppercase()
    Box(
        modifier = modifier
            .size(Dimens.MonogramSize)
            .border(Dimens.Divider, MaterialTheme.colorScheme.outline, CircleShape)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun Chevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right_outlined),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Pakai [Dimens.ListDividerInset] untuk list beravatar, [Dimens.ScreenPaddingH] untuk setting. */
@Composable
fun InsetDivider(inset: Dp = Dimens.ListDividerInset) {
    HorizontalDivider(
        modifier = Modifier.padding(start = inset),
        thickness = Dimens.Divider,
        color = MaterialTheme.colorScheme.outline,
    )
}

@Composable
fun ListRow(title: String, secondary: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        MonogramAvatar(title)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            secondary?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Chevron()
    }
}

/** [masked] tidak null = nilai rahasia; tombol mata muncul bila [onToggleReveal] diisi. */
@Composable
fun DetailRow(
    label: String,
    value: String,
    copyDescription: String,
    onCopy: () -> Unit,
    masked: Boolean? = null,
    revealDescription: String = "",
    onToggleReveal: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                // Jumlah titik tetap agar panjang nilai tidak bocor.
                if (masked == true) "••••••••••••" else value,
                style = if (masked != null) MonoBody else MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        if (onToggleReveal != null) {
            IconButton(onClick = onToggleReveal) {
                Icon(
                    painterResource(
                        if (masked == true) R.drawable.ic_visibility_outlined else R.drawable.ic_visibility_off_outlined,
                    ),
                    contentDescription = revealDescription,
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
        IconButton(onClick = onCopy) {
            Icon(
                painterResource(R.drawable.ic_content_copy_outlined),
                contentDescription = copyDescription,
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(start = Dimens.ScreenPaddingH, end = Dimens.ScreenPaddingH, top = Dimens.SectionGap, bottom = Dimens.Grid * 2),
    )
}

@Composable
fun SettingsRow(label: String, onClick: () -> Unit, supporting: String? = null, chevron: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (chevron) Chevron()
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onToggle: () -> Unit, enabled: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch) { onToggle() }
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = scheme.onBackground, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = scheme.onPrimary,
                checkedTrackColor = scheme.primary,
                checkedBorderColor = scheme.primary,
                uncheckedThumbColor = scheme.onSurfaceVariant,
                uncheckedTrackColor = scheme.surfaceContainerHigh,
                uncheckedBorderColor = scheme.outline,
            ),
        )
    }
}

/** Bungkus beberapa RadioRow dengan Modifier.selectableGroup(). */
@Composable
fun RadioRow(title: String, body: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.onBackground,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
```

#### File: `app/src/main/java/com/example/app/ui/components/Feedback.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.example.app.ui.theme.Dimens

@Composable
fun ScreenHeader(title: String, body: String, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = align,
            modifier = Modifier.semantics { heading() },
        )
        Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align)
    }
}

/** Kartu info / peringatan: hanya border, tanpa warna isi. */
@Composable
fun InfoBox(label: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(Dimens.Divider, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .padding(Dimens.Grid * 4),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}

/** Tinggi minimum tetap agar layout tidak melompat. Kirim teks kosong bila tidak ada pesan. */
@Composable
fun MessageBox(text: String, isError: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.MessageMinHeight)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun ProgressState(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ProgressMinHeight),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.onBackground,
                trackColor = MaterialTheme.colorScheme.outline,
            )
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
fun EmptyState(iconRes: Int, title: String, body: String?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.SectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2, Alignment.CenterVertically),
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Dimens.EmptyStateIconSize),
        )
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        body?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
```

#### File: `app/src/main/java/com/example/app/ui/components/Pin.kt`
```kotlin
package com.example.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.IntOffset
import com.example.app.R
import com.example.app.ui.theme.Dimens
import com.example.app.ui.theme.Motion
import com.example.app.ui.theme.PinKeyDigit
import kotlin.math.roundToInt

/** Naikkan [shakeKey] untuk memainkan animasi salah. */
@Composable
fun PinDots(filled: Int, shakeKey: Int, description: String, total: Int = 8) {
    val offset = remember { Animatable(0f) }
    val shakePx = with(LocalDensity.current) { Dimens.PinShakeOffset.toPx() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(shakeKey) {
        if (shakeKey == 0) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.Reject)
        offset.snapTo(0f)
        offset.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = Motion.SHAKE_MILLIS
                -shakePx at Motion.SHAKE_MILLIS / 5
                shakePx at Motion.SHAKE_MILLIS * 2 / 5
                -shakePx / 2 at Motion.SHAKE_MILLIS * 3 / 5
                shakePx / 2 at Motion.SHAKE_MILLIS * 4 / 5
            },
        )
    }
    val filledColor = MaterialTheme.colorScheme.onBackground
    val emptyColor = MaterialTheme.colorScheme.outline
    Row(
        modifier = Modifier
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .clearAndSetSemantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.spacedBy(Dimens.PinDotGap),
    ) {
        repeat(total) { index ->
            val dot = Modifier.size(Dimens.PinDotSize)
            Box(
                if (index < filled) {
                    dot.background(filledColor, CircleShape)
                } else {
                    dot.border(Dimens.Divider, emptyColor, CircleShape)
                },
            )
        }
    }
}

@Composable
fun PinPad(
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    backspaceDescription: String,
    enabled: Boolean = true,
    biometricDescription: String = "",
    onBiometric: (() -> Unit)? = null,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapV),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapH)) {
                row.forEach { DigitKey(it, enabled, onDigit) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapH)) {
            if (onBiometric != null) {
                IconKey(R.drawable.ic_fingerprint_outlined, biometricDescription, enabled, onBiometric)
            } else {
                Box(Modifier.size(Dimens.PinKeySize))
            }
            DigitKey(0, enabled, onDigit)
            IconKey(R.drawable.ic_backspace_outlined, backspaceDescription, enabled, onBackspace)
        }
    }
}

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, onDigit: (Int) -> Unit) {
    KeyBase(enabled, outlined = true, onClick = { onDigit(digit) }) {
        Text(
            digit.toString(),
            style = PinKeyDigit,
            color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IconKey(iconRes: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    KeyBase(enabled, outlined = false, onClick = onClick) {
        Icon(
            painterResource(iconRes),
            contentDescription = description,
            modifier = Modifier.size(Dimens.IconSize),
            tint = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun KeyBase(enabled: Boolean, outlined: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val base = Modifier
        .size(Dimens.PinKeySize)
        .clip(CircleShape)
    Box(
        modifier = (if (outlined) base.border(Dimens.Divider, MaterialTheme.colorScheme.outline, CircleShape) else base)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}
```

#### File: `app/src/main/java/com/example/app/ui/navigation/Transitions.kt`
```kotlin
package com.example.app.ui.navigation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import com.example.app.ui.theme.Dimens
import com.example.app.ui.theme.Motion

/** NavHost dengan transisi standar: fade + geser 8dp. */
@Composable
fun AppNavHost(
    startDestination: String,
    navController: NavHostController = rememberNavController(),
    builder: NavGraphBuilder.() -> Unit,
) {
    val slide = with(LocalDensity.current) { Dimens.ScreenTransitionSlide.roundToPx() }
    val fade = tween<Float>(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)
    val move = tween<IntOffset>(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = { fadeIn(fade) + slideInHorizontally(move) { slide } },
        exitTransition = { fadeOut(fade) },
        popEnterTransition = { fadeIn(fade) },
        popExitTransition = { fadeOut(fade) + slideOutHorizontally(move) { slide } },
        builder = builder,
    )
}
```

### 15.3 Splash screen

Di `AndroidManifest.xml`: `<application android:theme="@style/Theme.App">` dan pada activity pembuka `android:theme="@style/Theme.App.Starting"`.

#### File: `app/src/main/res/values/colors.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="window_bg">#FFFFFF</color>
    <color name="splash_fg">#000000</color>
</resources>
```

#### File: `app/src/main/res/values-night/colors.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="window_bg">#000000</color>
    <color name="splash_fg">#FFFFFF</color>
</resources>
```

#### File: `app/src/main/res/values/themes.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.App" parent="android:Theme.Material.Light.NoActionBar">
        <item name="android:windowBackground">@color/window_bg</item>
    </style>
    <style name="Theme.App.Starting">
        <item name="android:windowBackground">@drawable/splash_window</item>
    </style>
</resources>
```

#### File: `app/src/main/res/values-night/themes.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.App" parent="android:Theme.Material.NoActionBar">
        <item name="android:windowBackground">@color/window_bg</item>
    </style>
    <style name="Theme.App.Starting">
        <item name="android:windowBackground">@drawable/splash_window</item>
    </style>
</resources>
```

#### File: `app/src/main/res/values-v31/themes.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.App.Starting">
        <item name="android:windowSplashScreenBackground">@color/window_bg</item>
        <item name="android:windowSplashScreenAnimatedIcon">@drawable/splash_icon_animated</item>
    </style>
</resources>
```

#### File: `app/src/main/res/values-night-v31/themes.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.App.Starting">
        <item name="android:windowSplashScreenBackground">@color/window_bg</item>
        <item name="android:windowSplashScreenAnimatedIcon">@drawable/splash_icon_animated</item>
    </style>
</resources>
```

#### File: `app/src/main/res/drawable/splash_window.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Android 8–11: latar window saat aplikasi mulai. Hanya ikon, tanpa teks. -->
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:drawable="@color/window_bg" />
    <item android:drawable="@drawable/splash_icon" android:gravity="center" />
</layer-list>
```

#### File: `app/src/main/res/drawable/splash_icon.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Contoh glyph (gembok). Ganti path-nya dengan ikon aplikasimu; isi sekitar 100dp di tengah. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    tools:ignore="VectorRaster"
    android:width="288dp"
    android:height="288dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:name="glyph"
        android:fillColor="#00000000"
        android:pathData="M44,50 L44,43 A10,10 0 0,1 64,43 L64,50"
        android:strokeWidth="4"
        android:strokeColor="@color/splash_fg"
        android:strokeLineCap="round" />
    <path
        android:fillColor="#00000000"
        android:pathData="M40,50 L68,50 A4,4 0 0,1 72,54 L72,72 A4,4 0 0,1 68,76 L40,76 A4,4 0 0,1 36,72 L36,54 A4,4 0 0,1 40,50 Z"
        android:strokeWidth="4"
        android:strokeColor="@color/splash_fg" />
    <path
        android:fillColor="@color/splash_fg"
        android:pathData="M54,59 A3,3 0 1,1 54,65 A3,3 0 1,1 54,59 Z" />
</vector>
```

#### File: `app/src/main/res/drawable/splash_icon_animated.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Membuat sistem menggambar ikon sebagai vector (tajam), bukan bitmap yang diperbesar. -->
<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:drawable="@drawable/splash_icon">
    <target
        android:name="glyph"
        android:animation="@animator/splash_icon_noop" />
</animated-vector>
```

#### File: `app/src/main/res/animator/splash_icon_noop.xml`
```xml
<?xml version="1.0" encoding="utf-8"?>
<!-- Animasi tanpa efek (alpha 1 → 1). -->
<objectAnimator xmlns:android="http://schemas.android.com/apk/res/android"
    android:duration="1"
    android:propertyName="strokeAlpha"
    android:valueFrom="1"
    android:valueTo="1"
    android:valueType="floatType" />
```
