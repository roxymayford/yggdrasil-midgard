package com.roxymayford.roxterm.ui.world.hud

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.roxymayford.roxterm.core.common.SafeLogger
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Koordinat potongan satu ikon piksel di dalam sprite sheet [DriveUiIconAtlas].
 */
@Immutable
data class DriveUiIconSpec(
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

/**
 * Atlas ikon UI piksel 16x16 dari paket `Controllers and Keyboard.zip`.
 * Semua sprite digambar dengan [FilterQuality.None] agar tetap tajam di semua skala.
 */
@Immutable
class DriveUiIconAtlas(
    val bitmap: ImageBitmap,
    val iconSize: Int,
    val icons: Map<String, DriveUiIconSpec>
) {
    /** Mengembalikan `true` jika kunci ikon tersedia dan berukuran valid. */
    fun has(name: String): Boolean {
        val spec = icons[name] ?: return false
        return spec.w > 0 && spec.h > 0
    }

    /** Mengembalikan spesifikasi region ikon, atau `null` bila kunci tidak ditemukan. */
    fun spec(name: String): DriveUiIconSpec? = icons[name]
}

/**
 * Pemuat aman untuk [DriveUiIconAtlas] dari `assets/ui/icons/`.
 * Mengembalikan `null` tanpa melempar exception pada Compose Preview atau unit test JVM.
 */
object DriveUiIconLoader {
    private const val TAG = "DriveUiIconLoader"
    const val ATLAS_DIR = "ui/icons"
    const val META_ASSET_PATH = "$ATLAS_DIR/drive_ui_icons.json"
    private const val DEFAULT_SHEET_FILE = "drive_ui_icons.png"

    @Volatile
    private var cachedAtlas: DriveUiIconAtlas? = null

    /**
     * Memuat dan meng-cache [DriveUiIconAtlas] memakai `applicationContext` bila tersedia.
     */
    fun load(context: Context): DriveUiIconAtlas? {
        cachedAtlas?.let { return it }
        return synchronized(this) {
            cachedAtlas?.let { return it }
            val appContext = context.applicationContext ?: context
            val loaded = decodeFromAssets(appContext)
            if (loaded != null) {
                cachedAtlas = loaded
            }
            loaded
        }
    }

    private fun decodeFromAssets(context: Context): DriveUiIconAtlas? {
        return try {
            val assets = context.assets
            val rawJson = assets.open(META_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(rawJson)
            val iconSize = root.optInt("iconSize", 16).coerceAtLeast(1)
            val sheetFile = root.optString("sheet", DEFAULT_SHEET_FILE).ifBlank { DEFAULT_SHEET_FILE }
            val iconsObj = root.optJSONObject("icons") ?: return null
            val parsedIcons = buildMap<String, DriveUiIconSpec> {
                val keys = iconsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val entry = iconsObj.optJSONObject(key) ?: continue
                    val x = entry.optInt("x", -1)
                    val y = entry.optInt("y", -1)
                    val w = entry.optInt("w", 0)
                    val h = entry.optInt("h", 0)
                    if (x >= 0 && y >= 0 && w > 0 && h > 0) {
                        put(key, DriveUiIconSpec(x = x, y = y, w = w, h = h))
                    }
                }
            }
            if (parsedIcons.isEmpty()) {
                SafeLogger.w(TAG, "Metadata drive_ui_icons.json tidak memuat ikon valid")
                return null
            }
            val decodeOptions = BitmapFactory.Options().apply {
                inScaled = false
            }
            val decodedBitmap = assets.open("$ATLAS_DIR/$sheetFile").use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: run {
                SafeLogger.w(TAG, "Gagal mendekode sprite sheet ikon UI: $sheetFile")
                return null
            }
            val sheetW = decodedBitmap.width
            val sheetH = decodedBitmap.height
            val safeIcons = parsedIcons.filterValues { spec ->
                spec.x + spec.w <= sheetW && spec.y + spec.h <= sheetH
            }
            if (safeIcons.isEmpty()) {
                SafeLogger.w(TAG, "Seluruh region drive_ui_icons.json berada di luar ukuran sheet ${sheetW}x$sheetH")
                return null
            }
            DriveUiIconAtlas(
                bitmap = decodedBitmap.asImageBitmap(),
                iconSize = iconSize,
                icons = safeIcons
            )
        } catch (error: Exception) {
            SafeLogger.w(TAG, "Gagal memuat DriveUiIconAtlas", error)
            null
        }
    }
}

/**
 * Mengembalikan [DriveUiIconAtlas] ter-cache yang aman untuk Preview (`LocalInspectionMode`).
 */
@Composable
fun rememberDriveUiIconAtlas(): DriveUiIconAtlas? {
    if (LocalInspectionMode.current) return null
    val context = LocalContext.current
    return remember(context) { DriveUiIconLoader.load(context) }
}

/**
 * Menggambar ikon piksel dari [atlas] ke dalam [DrawScope] tanpa alokasi objek tambahan.
 * Mengembalikan `true` jika ikon berhasil digambar, atau `false` jika kunci tidak ada.
 */
fun DrawScope.drawDriveUiIcon(
    atlas: DriveUiIconAtlas,
    name: String,
    dstOffset: IntOffset,
    dstSize: IntSize,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null
): Boolean {
    val spec = atlas.icons[name] ?: return false
    if (dstSize.width <= 0 || dstSize.height <= 0) return false
    drawImage(
        image = atlas.bitmap,
        srcOffset = IntOffset(spec.x, spec.y),
        srcSize = IntSize(spec.w, spec.h),
        dstOffset = dstOffset,
        dstSize = dstSize,
        alpha = alpha.coerceIn(0f, 1f),
        colorFilter = colorFilter,
        filterQuality = FilterQuality.None
    )
    return true
}

/**
 * Composable ikon piksel tajam berbasis [Canvas] + [FilterQuality.None].
 * Mengembalikan `true` jika ikon tersedia dan dirender, atau `false` agar pemanggil dapat fallback.
 */
@Composable
fun DrivePixelIcon(
    atlas: DriveUiIconAtlas?,
    name: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    contentDescription: String? = null
): Boolean {
    if (atlas == null || !atlas.has(name)) return false
    val colorFilter = remember(tint) { tint?.let { ColorFilter.tint(it) } }
    val semanticsModifier = if (contentDescription != null) {
        modifier.semantics {
            this.contentDescription = contentDescription
            this.role = Role.Image
        }
    } else {
        modifier
    }
    Canvas(modifier = semanticsModifier) {
        val dstW = size.width.roundToInt().coerceAtLeast(1)
        val dstH = size.height.roundToInt().coerceAtLeast(1)
        drawDriveUiIcon(
            atlas = atlas,
            name = name,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(dstW, dstH),
            colorFilter = colorFilter
        )
    }
    return true
}
