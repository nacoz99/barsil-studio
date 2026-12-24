package com.barsil.studio.media

import android.content.Context
import android.graphics.Typeface

/** Font bawaan di assets/fonts. Lisensinya ada di assets/font-licenses. */
data class AppFont(val file: String, val name: String, val theme: String)

val FONTS = listOf(
    AppFont("Poppins-Regular.ttf", "Poppins", "Modern"),
    AppFont("Poppins-Bold.ttf", "Poppins Tebal", "Modern"),
    AppFont("Righteous-Regular.ttf", "Righteous", "Modern"),
    AppFont("Anton-Regular.ttf", "Anton", "Judul"),
    AppFont("BebasNeue-Regular.ttf", "Bebas Neue", "Judul"),
    AppFont("ArchivoBlack-Regular.ttf", "Archivo Black", "Judul"),
    AppFont("BlackOpsOne-Regular.ttf", "Black Ops", "Judul"),
    AppFont("AbrilFatface-Regular.ttf", "Abril", "Elegan"),
    AppFont("CinzelDecorative-Bold.ttf", "Cinzel", "Elegan"),
    AppFont("GreatVibes-Regular.ttf", "Great Vibes", "Elegan"),
    AppFont("Sacramento-Regular.ttf", "Sacramento", "Elegan"),
    AppFont("Lobster-Regular.ttf", "Lobster", "Santai"),
    AppFont("Pacifico-Regular.ttf", "Pacifico", "Santai"),
    AppFont("Satisfy-Regular.ttf", "Satisfy", "Santai"),
    AppFont("IndieFlower-Regular.ttf", "Indie Flower", "Santai"),
    AppFont("PatrickHand-Regular.ttf", "Patrick Hand", "Santai"),
    AppFont("PermanentMarker-Regular.ttf", "Spidol", "Santai"),
    AppFont("Bangers-Regular.ttf", "Komik", "Ceria"),
    AppFont("LuckiestGuy-Regular.ttf", "Luckiest Guy", "Ceria"),
    AppFont("Chewy-Regular.ttf", "Chewy", "Ceria"),
    AppFont("MountainsofChristmas-Bold.ttf", "Natal", "Ceria"),
    AppFont("Creepster-Regular.ttf", "Creepster", "Horor"),
    AppFont("Nosifer-Regular.ttf", "Darah", "Horor"),
    AppFont("Butcherman-Regular.ttf", "Butcherman", "Horor"),
    AppFont("PressStart2P-Regular.ttf", "Game 8-bit", "Retro"),
    AppFont("VT323-Regular.ttf", "Terminal", "Retro"),
    AppFont("Monoton-Regular.ttf", "Neon", "Retro"),
    AppFont("Audiowide-Regular.ttf", "Futuristik", "Retro"),
    AppFont("Rye-Regular.ttf", "Koboi", "Retro"),
    AppFont("SpecialElite-Regular.ttf", "Mesin Tik", "Retro"),
    AppFont("UnifrakturMaguntia-Book.ttf", "Gotik", "Retro"),
    AppFont("Amiri-Regular.ttf", "Amiri", "Arab")
)

private val cache = mutableMapOf<String, Typeface>()

/** File kosong atau tidak ditemukan = font bawaan perangkat. */
@Synchronized
fun typeface(context: Context, file: String): Typeface = cache.getOrPut(file) {
    if (file.isEmpty()) Typeface.DEFAULT
    else runCatching { Typeface.createFromAsset(context.assets, "fonts/$file") }.getOrDefault(Typeface.DEFAULT)
}
