package com.zero.dashflow

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONArray
import java.io.File
import java.util.Locale

data class Car(
    val id: String,
    val make: String,
    val name: String,
    val years: String,
    val factoryColor: Int,
    /** x, y, width, height of each headlight, as fractions of the picture. */
    val lamps: List<Float>,
) {
    val title get() = "$make $name"
    val picture get() = "library/$id/car.webp"
    val mask get() = "library/$id/paint.png"
}

/** Car pictures and brand logos from assets. All loading belongs off the main thread. */
object CarLibrary {
    private var cached: List<Car>? = null

    @Synchronized
    fun cars(context: Context): List<Car> = cached ?: run {
        val all = JSONArray(text(context, "library/index.json"))
        List(all.length()) { i ->
            val json = all.getJSONObject(i)
            val lamps = json.getJSONArray("lamps")
            Car(
                id = json.getString("id"),
                make = json.getString("make"),
                name = json.getString("name"),
                years = json.getString("years"),
                factoryColor = Color.parseColor(json.getString("color")),
                lamps = List(lamps.length()) { lamps.getDouble(it).toFloat() },
            )
        }.also { cached = it }
    }

    fun selected(context: Context, settings: Settings): Car {
        val all = cars(context)
        return all.firstOrNull { it.id == settings.carId }
            // Until a car is picked, a nickname such as "Suzuki Cultus" is a good hint.
            ?: all.lastOrNull { it.title.equals(settings.carName, ignoreCase = true) }
            ?: all.first { it.id == DEFAULT }
    }

    /** The driver's own picture if set, else the chosen car in the chosen paint. */
    fun art(context: Context, settings: Settings): CarArt {
        if (settings.ownPicture) {
            BitmapFactory.decodeFile(ownPictureFile(context).path)
                ?.let { return CarArt(it, emptyList()) }
        }
        val car = selected(context, settings)
        return CarArt(picture(context, car, settings.carColor, 1), car.lamps)
    }

    fun picture(context: Context, car: Car, color: Int, sample: Int): Bitmap {
        val image = decode(context, car.picture, sample)
        if (color == 0 || color == car.factoryColor) return image
        return paint(image, decode(context, car.mask, sample), color)
    }

    fun ownPictureFile(context: Context) = File(context.filesDir, "car.png")

    fun brandKey(car: Car, settings: Settings) =
        settings.brand.ifEmpty { car.make.lowercase(Locale.ROOT) }

    /** Null for brands without artwork. */
    fun logo(context: Context, brand: String): Bitmap? =
        runCatching { decode(context, "logos/$brand.webp", 1) }.getOrNull()

    fun brands(context: Context): List<String> =
        context.assets.list("welcome/airline").orEmpty()
            .map { it.removeSuffix(".mp3") }.filter { it != "none" }.sorted()

    fun brandLabel(key: String) = when (key) {
        "landrover" -> "Land Rover"
        "rangerover" -> "Range Rover"
        "mercedes" -> "Mercedes-Benz"
        "baic", "bmw", "byd", "dfsk", "faw", "gwm", "jac", "mg" -> key.uppercase(Locale.ROOT)
        else -> key.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    /** Recolours the masked bodywork, keeping highlights and shadows. */
    private fun paint(image: Bitmap, mask: Bitmap, color: Int): Bitmap {
        val w = image.width
        val h = image.height
        val pixels = IntArray(w * h).also { image.getPixels(it, 0, w, 0, 0, w, h) }
        val fitted = if (mask.width == w && mask.height == h) mask
        else Bitmap.createScaledBitmap(mask, w, h, true)
        val weights = IntArray(w * h).also { fitted.getPixels(it, 0, w, 0, 0, w, h) }

        var sum = 0L
        var total = 0L
        for (i in pixels.indices) {
            val weight = Color.red(weights[i]) * Color.alpha(pixels[i]) / 255
            sum += luminance(pixels[i]).toLong() * weight
            total += weight
        }
        val reference = if (total > 0) maxOf(sum.toFloat() / total, 16f) else 128f
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        for (i in pixels.indices) {
            val p = pixels[i]
            val weight = Color.red(weights[i]) / 255f
            if (weight == 0f || Color.alpha(p) == 0) continue
            val shade = luminance(p) / reference
            pixels[i] = Color.argb(
                Color.alpha(p),
                channel(shade, weight, red, Color.red(p)),
                channel(shade, weight, green, Color.green(p)),
                channel(shade, weight, blue, Color.blue(p)),
            )
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun luminance(p: Int) =
        (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000

    private fun channel(shade: Float, weight: Float, target: Int, original: Int): Int {
        val tinted = if (shade <= 1f) target * shade
        else target + (255 - target) * ((shade - 1f) / shade)
        return (original * (1f - weight) + tinted * weight).toInt().coerceIn(0, 255)
    }

    private fun decode(context: Context, path: String, sample: Int): Bitmap =
        context.assets.open(path).use {
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            checkNotNull(BitmapFactory.decodeStream(it, null, options)) { "Cannot decode $path" }
        }

    private fun text(context: Context, path: String) =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private const val DEFAULT = "civic_2022"
}
