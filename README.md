# BARSiL STUDIO
Editor video Android (Kotlin + Jetpack Compose).

## Arsitektur
Satu modul dulu, dipisah per paket (project, media, ui). Engine dipisah jadi modul saat dibuat.
- Model timeline murni Kotlin sebagai satu sumber kebenaran; undo/redo lewat snapshot.
- Preview: Media3 CompositionPlayer/efek OpenGL. Export: Media3 Transformer (MediaCodec, H.264+AAC).
- Preview dan export memakai rantai efek yang sama. FFmpeg dihindari (ukuran dan lisensi).
- CompositionPlayer masih perlu diuji untuk kebutuhan multi-layer sebelum dipakai.

## Roadmap
1. Fondasi: home, impor, daftar proyek, preview (tahap ini)
2. Model timeline, thumbnail, trim, split, undo/redo, autosave
3. Export MP4 awal (agar preview = export diuji sejak dini)
4. Multi-track, teks, overlay
5. Keyframe dan animasi
6. Transisi
7. Audio dan waveform
8. Efek, filter, color grading
9. Chroma key, mask, blend
10. Speed curve, reverse, template

## Struktur
    .github/workflows/build.yml
    app/src/main/java/com/barsil/studio/{project,media,ui}
    app/src/test/

## Library (Apache 2.0)
Compose, AndroidX Activity/Lifecycle, Media3. JUnit (EPL) hanya untuk tes.

## Build
Push ke main = rilis baru di GitHub Releases. Aplikasi memeriksa rilis terbaru dan menawarkan pembaruan.
