package ai.saarthi.perception.eval

import java.io.File

/**
 * Phase 5b — PNG read/write for JVM unit tests.
 *
 * Android unit tests compile against android.jar, which has no `javax.imageio` / `java.awt`, but the
 * test JVM has them at run time. Reflection bridges the two. Test source only; never shipped.
 */
object PngImages {

    class Argb(val width: Int, val height: Int, val pixels: IntArray)

    private val imageIo by lazy { Class.forName("javax.imageio.ImageIO") }
    private val renderedImage by lazy { Class.forName("java.awt.image.RenderedImage") }
    private val bufferedImage by lazy { Class.forName("java.awt.image.BufferedImage") }
    private const val TYPE_INT_ARGB = 2 // java.awt.image.BufferedImage.TYPE_INT_ARGB

    private val rgbArgs by lazy {
        val i = Int::class.javaPrimitiveType
        arrayOf(i, i, i, i, IntArray::class.java, i, i)
    }

    /** Decodes [file]; throws when it cannot be read as an image. */
    fun read(file: File): Argb {
        val img = imageIo.getMethod("read", File::class.java).invoke(null, file)
            ?: throw IllegalArgumentException("unreadable image")
        val w = bufferedImage.getMethod("getWidth").invoke(img) as Int
        val h = bufferedImage.getMethod("getHeight").invoke(img) as Int
        val px = bufferedImage.getMethod("getRGB", *rgbArgs).invoke(img, 0, 0, w, h, null, 0, w) as IntArray
        return Argb(w, h, px)
    }

    /** Encodes [pixels] (row-major ARGB) as a lossless PNG at [file]. */
    fun write(file: File, width: Int, height: Int, pixels: IntArray) {
        require(pixels.size == width * height) { "pixel count does not match size" }
        val i = Int::class.javaPrimitiveType
        val img = bufferedImage.getConstructor(i, i, i).newInstance(width, height, TYPE_INT_ARGB)
        bufferedImage.getMethod("setRGB", *rgbArgs).invoke(img, 0, 0, width, height, pixels, 0, width)
        val ok = imageIo.getMethod("write", renderedImage, String::class.java, File::class.java)
            .invoke(null, img, "png", file) as Boolean
        check(ok) { "no PNG writer available" }
    }
}
