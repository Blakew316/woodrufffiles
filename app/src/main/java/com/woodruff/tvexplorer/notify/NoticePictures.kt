package com.woodruff.tvexplorer.notify

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * The family's Mac's picture of a camera alert as it came (a JPEG, 720 px at most), kept for the last few camera
 * notices so OK on one in Notifications shows it again: the card's own copy is small and gone with the card. In the
 * cache (Android may clear it: it's only a look back), a file per notice, written and removed off the main thread.
 */
internal object NoticePictures {
    /** How many camera notices keep their picture: the newest ([pictureKeepers]). */
    const val MAX = 10

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "notice-pictures").apply { isDaemon = true } }
    /** How good the picture kept for each notice is (the Mac's word): only a better one takes its place. */
    private val ranks = HashMap<Long, Int>()

    private fun dir(context: Context) = File(context.cacheDir, "alert-pictures")
    private fun fileOf(context: Context, id: Long) = File(dir(context), "$id.jpg")

    /** The picture kept for the notice [id], or null. */
    fun file(context: Context, id: Long): File? = fileOf(context, id).takeIf { it.isFile && it.length() > 0 }

    /**
     * Keeps [jpeg] for the notice [id] (over one kept already unless that one is better, by [rank]), then drops every
     * picture whose notice [keepers] no longer names: one that left the list, or isn't among the newest any more.
     */
    fun keep(context: Context, id: Long, jpeg: ByteArray, rank: Int, keepers: () -> Set<Long>): Future<*> {
        val app = context.applicationContext
        return io.submit {
            runCatching {
                val had = synchronized(ranks) { ranks[id] }
                if (had == null || rank >= had || file(app, id) == null) {
                    val d = dir(app)
                    d.mkdirs()
                    val tmp = File(d, "$id.tmp")
                    tmp.writeBytes(jpeg)
                    if (tmp.renameTo(fileOf(app, id))) synchronized(ranks) { ranks[id] = rank } else tmp.delete()
                }
                val keep = keepers()
                dir(app).listFiles()?.forEach { f -> if (f.name.substringBefore('.').toLongOrNull()?.let { it in keep } != true) f.delete() }
                synchronized(ranks) { ranks.keys.retainAll(keep) }
            }
        }
    }

    /** Every picture goes (Notifications was cleared). */
    fun clear(context: Context): Future<*> {
        val app = context.applicationContext
        return io.submit {
            runCatching { dir(app).listFiles()?.forEach { it.delete() } }
            synchronized(ranks) { ranks.clear() }
        }
    }

    /** Waits for what was asked so far (tests). */
    internal fun settle() { io.submit { }.get() }
}

/** The notices whose pictures are kept: the newest [max] that tell of a camera ([items] newest first). */
internal fun pictureKeepers(items: List<Notice>, max: Int = NoticePictures.MAX): Set<Long> =
    items.asSequence().filter { it.camera != null }.take(max).map { it.id }.toSet()
