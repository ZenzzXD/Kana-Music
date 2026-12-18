<div align="center">

# Kana (かな)

**Pemutar musik Android yang ringan, tanpa iklan, dengan lirik hidup dan Dynamic Island.**

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(SDK%2026)-black?style=flat-square&logo=android)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-black?style=flat-square&logo=kotlin)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-M3-black?style=flat-square&logo=jetpackcompose)](https://developer.android.com/compose)
[![License](https://img.shields.io/badge/License-GPL--3.0-black?style=flat-square)](LICENSE)

</div>

---

## Tentang

**Kana** adalah pemutar musik Android open-source yang dibangun dengan **Jetpack Compose** dan **AndroidX Media3**. Sumber lagu menggunakan **YouTube Music** melalui **NewPipe Extractor** dan InnerTube API, tanpa iklan dan tanpa pelacak.

Proyek ini adalah **fork dari [Kuro](https://github.com/ayashiiiyo/kuro)** karya [ayashiiiyo](https://github.com/ayashiiiyo), yang dikembangkan ulang dan diperluas oleh **ZennzDev**.

---

## Fitur Utama

### Lirik
- Lirik tersinkronisasi dengan **highlight per kata** (karaoke), mengikuti timing tiap kata sesuai liriknya.
- Estimasi timing kata otomatis bila provider tidak menyediakan word timing.
- Terjemahan lirik, romanisasi, dan offset lirik per lagu.
- Multi-provider: LRCLIB, KuGou, LyricsPlus, SimpMusic, YouTube Music, dan lainnya dengan rantai fallback.

### Code Lyrics
- Lirik dikompilasi menjadi kode bergaya Rust yang "diketik" sinkron dengan lagu.
- Dirender jadi **video MP4** (H.264 + AAC) yang bisa disimpan atau dibagikan.
- Pengaturan **fps 60/120**, rentang detik (range slider), dan tema video **Hitam/Putih**.
- Preview lagu langsung dari detik awal rentang yang dipilih.

### Dynamic Island
- Pill pemutar mengambang di dalam aplikasi dengan mode **Player / Lyrics / Karaoke**.
- Bisa muncul sebagai overlay di luar aplikasi (di atas aplikasi lain) dan bisa digeser.
- Bisa diaktifkan/dinonaktifkan di Pengaturan.

### Pemutar & Koleksi
- Playback Media3/ExoPlayer dengan MediaSession dan kontrol notifikasi.
- Playlist kustom, favorit, riwayat, antrean persisten, dan rekomendasi on-device.
- Widget homescreen, equalizer, serta output audio pintar (Bluetooth / kabel / speaker).
- Tema gelap (OLED hitam) dan terang, dengan warna aksen yang bisa diganti.

---

## Persyaratan

- Android 8.0 (API 26) atau lebih baru
- JDK 17
- Android SDK 34

## Build

```bash
git clone https://github.com/ZenzzXD/Kana-Music.git
cd Kana-Music
./gradlew assembleDebug
```

APK debug tersedia di `app/build/outputs/apk/debug/`.

Untuk build release bertanda tangan:

```bash
./build-release.sh
```

Hasilnya: `build-output/Kana.apk`.

---

## Struktur Singkat

```
app/src/main/java/zen/kana/app/
├── data/        # repository, lirik, cache, settings, codelyrics, island, share
├── service/     # PlaybackService (Media3), overlay island
├── ui/          # screens, components, design system, theme, island
├── viewmodel/   # MusicViewModel, CodeLyricsViewModel
├── widget/      # homescreen widgets
└── MainActivity.kt
kuro-core/       # native core (Rust)
```

---

## Kredit

- **[Kuro](https://github.com/ayashiiiyo/kuro)** oleh **ayashiiiyo** - basis proyek ini.
- **[NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor)** oleh **Team NewPipe** - ekstraksi stream audio dan metadata.
- **[InnerTube](https://github.com/TeamNewPipe/NewPipe)** - arsitektur data YouTube Music internal.
- **LRCLIB** dan komunitas open-source lirik.

## Developer

**ZennzDev** - Developer & Maintainer
GitHub: [@ZenzzXD](https://github.com/ZenzzXD)

## Lisensi

Proyek ini dilisensikan di bawah **GNU General Public License v3.0 (GPL-3.0)** - lihat file [LICENSE](LICENSE).
