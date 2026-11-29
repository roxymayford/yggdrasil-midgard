package com.roxymayford.roxterm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.R

/** Warna dasar latar belakang ruang hampa obsidian (dipertahankan untuk kompatibilitas layar eksisting). */
val RoxBgVoid = Color(0xFF13131A)

/** Warna permukaan kartu standar RoxTerm. */
val RoxSurface = Color(0xFF1D1D28)

/** Warna permukaan kartu terangkat RoxTerm. */
val RoxSurfaceElevated = Color(0xFF262635)

/** Warna garis pembatas halus antar komponen. */
val RoxBorderSubtle = Color(0xFF34344A)

/** Warna aksen kirmizi utama RoxTerm. */
val RoxAccentCrimson = Color(0xFFE94560)

/** Warna status agen sedang bekerja. */
val RoxStatusWorking = Color(0xFF4ECCA3)

/** Warna status agen menunggu konfirmasi pengguna. */
val RoxStatusApproval = Color(0xFFF59E0B)

/** Warna status kesalahan atau kegagalan koneksi. */
val RoxStatusError = Color(0xFFEF4444)

/** Warna status agen siaga atau terputus. */
val RoxStatusIdle = Color(0xFF6B7280)

/** Warna teks utama terang. */
val RoxTextPrimary = Color(0xFFF3F4F6)

/** Warna teks sekunder redup. */
val RoxTextSecondary = Color(0xFF9CA3AF)

/** Garis tepi piksel gelap utama Hell Kingdom (`#120D18`) untuk outline panel, tombol, dan teks HUD. */
val GrowtopiaOutline = Color(0xFF120D18)

/** Isi panel gelap HUD obsidian-ungu (`#211A2E`) selaras dengan `ui_sample.json`. */
val GrowtopiaPanelBg = Color(0xFF211A2E)

/** Latar HUD semi-transparan di atas kanvas dunia agar teks tetap terbaca kontras. */
val GrowtopiaHudScrim = Color(0xEB211A2E)

/** Bingkai bevel luar panel obsidian (`#352C47`). */
val GrowtopiaPanelBevel = Color(0xFF352C47)

/** Sorotan bevel kiri-atas pada panel obsidian (`#584E6E`). */
val GrowtopiaPanelHighlight = Color(0xFF584E6E)

/** Isi slot inventaris / ranah batu dungeon (`#2B1D42`). */
val GrowtopiaSlotBg = Color(0xFF2B1D42)

/** Aksen ungu arkana untuk sorotan slot atau portal (`#8F5CE6`). */
val GrowtopiaArcanaPurple = Color(0xFF8F5CE6)

/** Bayangan kayu gelap bingkai/tombol Growtopia (`#6A4131`). */
val GrowtopiaWoodDark = Color(0xFF6A4131)

/** Isi kayu hangat tombol & dialog Growtopia (`#966246`). */
val GrowtopiaWoodMid = Color(0xFF966246)

/** Sorotan bevel kiri-atas kayu hangat (`#C99D6F`). */
val GrowtopiaWoodLight = Color(0xFFC99D6F)

/** Bingkai & paku keling sudut emas Growtopia (`#FFC82E`). */
val GrowtopiaGoldBorder = Color(0xFFFFC82E)

/** Sorotan emas terang untuk judul & kilau permata (`#FFF394`). */
val GrowtopiaGoldTrim = Color(0xFFFFF394)

/** Warna tombol aksi oranye api (`#FF6A1A`) selaras tombol `ACT`. */
val GrowtopiaAmberAction = Color(0xFFFF6A1A)

/** Warna bahaya/kirmizi terang (`#E6253A`). */
val GrowtopiaCrimson = Color(0xFFE6253A)

/** Warna kirmizi gelap bayangan/header (`#9E1638`, kontras tinggi di atas putih). */
val GrowtopiaCrimsonDark = Color(0xFF9E1638)

/** Warna biru safir tombol `JUMP` / terminal (`#265BB8`). */
val GrowtopiaSapphire = Color(0xFF265BB8)

/** Sorotan biru safir terang (`#54A8FF`). */
val GrowtopiaSapphireLight = Color(0xFF54A8FF)

/** Warna hijau fosfor permata online (`#7BF08C`). */
val GrowtopiaEmeraldOnline = Color(0xFF7BF08C)

/** Warna hijau zamrud pekat ber-kontras >= 4.5:1 di atas gelembung putih. */
val GrowtopiaEmeraldDeep = Color(0xFF0E4D36)

/** Warna oranye-amber pekat ber-kontras >= 4.5:1 di atas gelembung putih. */
val GrowtopiaAmberDeep = Color(0xFFB45309)

/** Warna teal gelap CRT Sloth (`#1C3D42`). */
val GrowtopiaTealDark = Color(0xFF1C3D42)

/** Warna teal cerah bingkai layar (`#52999B`). */
val GrowtopiaTealTrim = Color(0xFF52999B)

/** Aksen kulit kayu gelap Midgard (`#442818`) dari palet resmi. */
val MidgardEarthBark = Color(0xFF442818)

/** Latar hutan zamrud pekat header Midgard (`#265C3B`) dari palet resmi. */
val MidgardForestDeep = Color(0xFF265C3B)

/** Aksen lumut hijau alami Midgard (`#499E3D`) dari palet resmi. */
val MidgardMossGreen = Color(0xFF499E3D)

/** Sorotan daun hijau cerah Midgard (`#9AE04B`) dari palet resmi. */
val MidgardLeafBright = Color(0xFF9AE04B)

/** Latar putih cerah gelembung percakapan Growtopia (`#F7F8FC`). */
val GrowtopiaBubbleWhite = Color(0xFFF7F8FC)

/** Bayangan tepi kanan-bawah gelembung putih (`#AAB6C8`). */
val GrowtopiaBubbleShadow = Color(0xFFAAB6C8)

/**
 * Keluarga huruf piksel *Pixelify Sans* (lisensi OFL) untuk judul, HUD, lencana, dan tombol Growtopia.
 * Cuplikan output terminal dan input kode tetap memakai [FontFamily.Monospace].
 */
val RoxPixelDisplayFamily = FontFamily(
    Font(R.font.pixelify_sans, FontWeight.Normal),
    Font(R.font.pixelify_sans, FontWeight.Medium),
    Font(R.font.pixelify_sans, FontWeight.SemiBold),
    Font(R.font.pixelify_sans, FontWeight.Bold)
)

private val RoxDarkColorScheme = darkColorScheme(
    primary = RoxAccentCrimson,
    onPrimary = Color.White,
    secondary = GrowtopiaEmeraldOnline,
    onSecondary = GrowtopiaOutline,
    tertiary = GrowtopiaGoldBorder,
    onTertiary = GrowtopiaOutline,
    background = RoxBgVoid,
    onBackground = RoxTextPrimary,
    surface = GrowtopiaPanelBg,
    onSurface = RoxTextPrimary,
    surfaceVariant = GrowtopiaPanelBevel,
    onSurfaceVariant = RoxTextSecondary,
    error = RoxStatusError,
    onError = Color.White,
    outline = GrowtopiaPanelHighlight
)

private val RoxTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = RoxPixelDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = RoxTextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = RoxPixelDisplayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        color = RoxTextPrimary
    ),
    labelLarge = TextStyle(
        fontFamily = RoxPixelDisplayFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        color = RoxTextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = RoxTextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = RoxTextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

/**
 * Tema Material 3 *Hell Kingdom* bergaya Growtopia dengan palet obsidian-emas dan tipografi *Pixelify Sans*.
 */
@Composable
fun RoxTermTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RoxDarkColorScheme,
        typography = RoxTypography,
        content = content
    )
}
