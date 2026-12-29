package app.carlauncher

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.ui.unit.IntRect

/** The HR-Vs to choose from. The pictures show the first; the others share its body and have only what differs, in a folder called [key]. */
enum class CarModel(val key: String, val title: String) { RS25("rs25", "RS 2025"), RS22("rs22", "RS 2022"), EL22("el22", "EL 2022") }

/** Where pictures go in the scene: a line for each, its name and its left, top, right and bottom edge. */
internal fun places(lines: Sequence<String>) =
    lines.map { it.split(' ') }.associate { (n, x0, y0, x1, y1) -> n to IntRect(x0.toInt(), y0.toInt(), x1.toInt(), y1.toInt()) }

internal fun AssetManager.places(folder: String) = open("$folder/index.txt").bufferedReader().useLines { places(it) }

internal fun AssetManager.picture(name: String): Bitmap = open("$name.webp").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = true })!! }

/** What [model] has of its own: whole pictures, and patches called like the picture they go into with a number after it. */
internal class OwnParts(private val assets: AssetManager, val model: CarModel) {
    private val places by lazy { if (model == CarModel.RS25) emptyMap() else assets.places(model.key) }
    private val patches by lazy { places.keys.filter { '-' in it }.groupBy { it.substringBefore('-') } }

    fun place(name: String) = places[name]

    /** The picture [name] as this model has it: [shared] is that of the first model, which covers [at]. */
    fun picture(name: String, at: IntRect, shared: () -> Bitmap): Bitmap {
        if (name in places) return assets.picture("${model.key}/$name")
        val whole = shared()
        val own = patches[name] ?: return whole
        val scale = if (whole.width < at.width) 2 else 1 // soft pictures are kept at half the size
        val canvas = Canvas(whole).apply { density = Bitmap.DENSITY_NONE }
        val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        own.forEach { n ->
            val to = places.getValue(n)
            canvas.drawBitmap(assets.picture("${model.key}/$n").apply { density = Bitmap.DENSITY_NONE }, ((to.left - at.left) / scale).toFloat(), ((to.top - at.top) / scale).toFloat(), replace)
        }
        return whole
    }
}
