package com.barsil.studio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barsil.studio.media.FONTS
import com.barsil.studio.media.typeface

@Composable
fun fontFamily(file: String): FontFamily {
    val context = LocalContext.current
    return remember(file) { FontFamily(typeface(context, file)) }
}

/** Daftar font per tema; setiap nama ditampilkan dengan fontnya sendiri. */
@Composable
fun FontPicker(selected: String, sample: String, onSelect: (String) -> Unit) {
    var theme by remember { mutableStateOf(FONTS.find { it.file == selected }?.theme ?: FONTS.first().theme) }
    Column {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            FONTS.map { it.theme }.distinct().forEach {
                TextButton({ theme = it }) { Text(if (theme == it) "● $it" else it) }
            }
        }
        LazyColumn(Modifier.height(180.dp)) {
            items(FONTS.filter { it.theme == theme }) { font ->
                Column(Modifier.fillMaxWidth().clickable { onSelect(font.file) }.padding(vertical = 6.dp)) {
                    Text(sample.ifBlank { font.name }, fontFamily = fontFamily(font.file), fontSize = 20.sp, maxLines = 1)
                    Text((if (selected == font.file) "● " else "") + font.name, fontSize = 11.sp)
                }
            }
        }
    }
}
