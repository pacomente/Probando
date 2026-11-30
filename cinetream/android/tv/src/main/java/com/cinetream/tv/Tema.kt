package com.cinetream.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme

/** Colores de Cinetream (los mismos que la web). */
object Colores {
    val fondo = Color(0xFF0C0D12)
    val superficie = Color(0xFF15171F)
    val superficie2 = Color(0xFF1F222D)
    val linea = Color(0xFF2A2D3A)
    val texto = Color(0xFFF4F1EA)
    val suave = Color(0xFFA7A9B4)
    val acento = Color(0xFFFFB547)
    val acentoTinta = Color(0xFF1A1205)
}

private val condensada = FontFamily.SansSerif

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TemaCinetream(contenido: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Colores.acento, onPrimary = Colores.acentoTinta, background = Colores.fondo, onBackground = Colores.texto,
            surface = Colores.superficie, onSurface = Colores.texto, surfaceVariant = Colores.superficie2, onSurfaceVariant = Colores.suave,
        ),
        typography = Typography(
            displayLarge = TextStyle(fontFamily = condensada, fontWeight = FontWeight.Black, fontSize = 54.sp, letterSpacing = 0.sp),
            headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp),
            titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 20.sp),
            titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
            labelLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp),
        ),
        content = contenido,
    )
}
