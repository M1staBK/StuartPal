package com.stuartpal

import android.content.res.AssetManager
import android.graphics.*
import android.util.LruCache

/** The 3D wardrobe: frames pre-rendered by tools/sprite_builder/wardrobe.py into assets/wear. */
internal object Wardrobe {
    /** id to sleeve colour and trouser colour. */
    val CLOTHES = mapOf(
        "tux" to (0x22222C to 0x22222C), "hoodie" to (0x3A7ADA to 0x2C4C80), "jersey" to (0x1A8850 to 0xF0F0EC),
        "space" to (0xE6E9F0 to 0xD2D6E0), "cowboy" to (0xB62E2A to 0x406492), "labcoat" to (0xF0F2F6 to 0x3C4658),
        "ninja" to (0x282A36 to 0x282A36), "sailor" to (0xF2F4F8 to 0x203470), "pyjama" to (0x94C4F2 to 0x94C4F2),
        "varsity" to (0xF0E8D2 to 0x32405C))
    private val EXTRAS = setOf("wizard", "chef", "chain", "cape", "shades")

    fun has(id: String) = id in CLOTHES || id in EXTRAS

    private val cache = object : LruCache<String, Bitmap>(28 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val box = RectF(0f, -120f, 324f, 510f)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun draw(c: Canvas, assets: AssetManager, id: String, fi: Int) {
        val mirrored = fi >= 38                                   // frames 38..45 mirror 28..21
        val name = "${id}_${if (mirrored) 28 - (fi - 38) else fi}"
        val b = cache.get(name) ?: runCatching {
            assets.open("wear/$name.webp").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.also { cache.put(name, it) } ?: return
        c.save()
        if (mirrored) c.scale(-1f, 1f, Spec.AXIS, 0f)
        c.drawBitmap(b, null, box, paint)
        c.restore()
    }
}
