package com.mitansh.sidea.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.mitansh.sidea.data.library.ListeningWeek
import java.io.File
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SharedImageProvider : FileProvider()

internal suspend fun shareListeningWeek(context: Context, week: ListeningWeek) {
    val image = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "shared-images").apply { mkdirs() }
        val file = File.createTempFile("Listening-week-", ".png", folder)
        val image = Bitmap.createBitmap(720, 900, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawColor(Color.rgb(23, 31, 46))
        paint.color = Color.rgb(42, 58, 80)
        canvas.drawRoundRect(44f, 210f, 676f, 770f, 28f, 28f, paint)
        fun line(text: String, x: Float, y: Float, size: Float, color: Int, weight: Int = Typeface.NORMAL) {
            paint.textSize = size
            paint.color = color
            paint.typeface = Typeface.create("sans-serif", weight)
            canvas.drawText(TextUtils.ellipsize(text, paint, 720f - x - 62f, TextUtils.TruncateAt.END).toString(), x, y, paint)
        }
        val highlight = Color.rgb(168, 232, 202)
        val muted = Color.rgb(192, 202, 217)
        val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy")
        line("Spokify", 62f, 82f, 28f, highlight, Typeface.BOLD)
        line("My listening week", 62f, 145f, 53f, Color.WHITE, Typeface.BOLD)
        line(week.start.format(dateFormat) + " – " + week.start.plusDays(6).format(dateFormat), 64f, 184f, 24f, muted)
        val metric = week.listenedMs?.let { (it / 60_000).toString() + " minutes listened" }
            ?: (week.rankings.plays.toString() + " plays")
        line(metric, 70f, 292f, 43f, highlight, Typeface.BOLD)
        week.rankings.songs.take(4).forEachIndexed { index, song ->
            val y = 402f + index * 96f
            line((index + 1).toString() + ". " + song.track.title, 72f, y, 34f, Color.WHITE, Typeface.BOLD)
            line(song.track.artist, 108f, y + 34f, 25f, muted)
        }
        line("Weekly listening stats", 64f, 846f, 24f, muted)
        file.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        image.recycle()
        FileProvider.getUriForFile(context, context.packageName + ".shared", file)
    }
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, image)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newUri(context.contentResolver, "Listening week", image) }
    context.startActivity(Intent.createChooser(send, "Share listening stats").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
