package com.zuraruldev.mikusongstracker.ui.wrapped

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.ColorInt
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.zuraruldev.mikusongstracker.R
import com.zuraruldev.mikusongstracker.data.db.AppBreakdownRow
import com.zuraruldev.mikusongstracker.data.db.RankedSong
import com.zuraruldev.mikusongstracker.data.wrapped.WrappedData
import com.zuraruldev.mikusongstracker.ui.home.formatListeningHours
import com.zuraruldev.mikusongstracker.ui.stats.appSegmentColor
import com.zuraruldev.mikusongstracker.ui.stats.formatSharePercent
import com.zuraruldev.mikusongstracker.ui.theme.MikuColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Renders the 1080×1920 Miku-themed Wrapped poster PNG on [Canvas] and handles
 * gallery export and [FileProvider] share URI creation.
 */
object PosterRenderer {
    const val POSTER_WIDTH = 1080
    const val POSTER_HEIGHT = 1920

    private const val GALLERY_SUBDIR = "MikuSongsTracker"
    private const val SHARE_CACHE_SUBDIR = "shared_posters"
    private const val MAX_BANNER_DECODE_PX = 960
    private const val HORIZONTAL_MARGIN = 56f
    private const val CONTENT_WIDTH = POSTER_WIDTH - (HORIZONTAL_MARGIN * 2f)

    private val bgColor = MikuColors.Background.toArgb()
    private val cardColor = MikuColors.Card.toArgb()
    private val cardElevatedColor = MikuColors.CardElevated.toArgb()
    private val chipSurfaceColor = MikuColors.ChipSurface.toArgb()
    private val secondaryContainerColor = MikuColors.SecondaryContainer.toArgb()
    private val primaryColor = MikuColors.Primary.toArgb()
    private val brandTealColor = MikuColors.BrandTeal.toArgb()
    private val onPrimaryColor = MikuColors.OnPrimary.toArgb()
    private val primaryContainerColor = MikuColors.PrimaryContainer.toArgb()
    private val onPrimaryContainerColor = MikuColors.OnPrimaryContainer.toArgb()
    private val onSurfaceColor = MikuColors.OnSurface.toArgb()
    private val onSurfaceVariantColor = MikuColors.OnSurfaceVariant.toArgb()
    private val outlineColor = MikuColors.Outline.toArgb()

    /**
     * Draws a crisp 1080×1920 `ARGB_8888` Wrapped poster onto an offscreen [Canvas].
     *
     * Never recycles [mikuBanner]; callers that decoded a temporary banner should recycle it
     * once rendering and compression complete.
     */
    fun renderPosterBitmap(data: WrappedData, mikuBanner: Bitmap?): Bitmap {
        val bitmap = Bitmap.createBitmap(POSTER_WIDTH, POSTER_HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(bgColor)
        val canvas = Canvas(bitmap)

        drawBackground(canvas)
        drawHeroHeader(canvas, data.year, mikuBanner)
        drawTotalsRow(canvas, data)
        drawTopFiveSongsCard(canvas, data)
        drawTopArtistAndAlbumRow(canvas, data)
        drawAppBreakdownCard(canvas, data.appBreakdown)
        drawFooter(canvas)

        return bitmap
    }

    /**
     * Saves [bitmap] as a PNG in `Pictures/MikuSongsTracker` via [MediaStore] on API 29+, or
     * inside app-scoped `Pictures/MikuSongsTracker` exposed via [FileProvider] on API 26–28
     * so saving works without `WRITE_EXTERNAL_STORAGE`.
     */
    suspend fun savePosterToGallery(context: Context, bitmap: Bitmap, year: Int): Uri =
        withContext(Dispatchers.IO) {
            require(!bitmap.isRecycled) { "Cannot save recycled poster bitmap" }
            val fileName = "MikuSongsTracker_${year}_Wrapped_${System.currentTimeMillis()}.png"

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/$GALLERY_SUBDIR",
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Failed to create MediaStore entry for Wrapped poster")
                try {
                    val stream = resolver.openOutputStream(uri)
                        ?: throw IOException("Failed to open output stream for $uri")
                    stream.use { out ->
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                            throw IOException("Failed to compress Wrapped poster PNG")
                        }
                    }
                    val readyValues = ContentValues().apply {
                        put(MediaStore.Images.Media.IS_PENDING, 0)
                    }
                    resolver.update(uri, readyValues, null, null)
                    uri
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: File(context.filesDir, Environment.DIRECTORY_PICTURES)
                val targetDir = File(baseDir, GALLERY_SUBDIR).apply { mkdirs() }
                val targetFile = File(targetDir, fileName)
                writePngFile(bitmap, targetFile)
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile,
                )
            }
        }

    /**
     * Writes [bitmap] as a PNG inside `cacheDir/shared_posters/` and returns a [FileProvider] URI
     * matching `res/xml/file_paths.xml`.
     */
    suspend fun createSharePosterUri(context: Context, bitmap: Bitmap, year: Int): Uri =
        withContext(Dispatchers.IO) {
            require(!bitmap.isRecycled) { "Cannot share recycled poster bitmap" }
            val shareDir = File(context.cacheDir, SHARE_CACHE_SUBDIR).apply { mkdirs() }
            val targetFile = File(shareDir, "MikuSongsTracker_${year}_Wrapped.png")
            shareDir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.name != targetFile.name) {
                    existing.delete()
                }
            }
            writePngFile(bitmap, targetFile)
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile,
            )
        }

    /**
     * Decodes `R.drawable.uwu_banner_theme` downsampled for low-RAM safety when rendering exports.
     */
    internal fun decodeSampledMikuBanner(context: Context): Bitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(context.resources, R.drawable.uwu_banner_theme, bounds)
            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_BANNER_DECODE_PX)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(context.resources, R.drawable.uwu_banner_theme, decodeOpts)
        }.getOrNull()

    private fun writePngFile(bitmap: Bitmap, targetFile: File) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        try {
            FileOutputStream(tempFile).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IOException("Failed to compress Wrapped poster PNG")
                }
                out.flush()
            }
            if (targetFile.exists() && !targetFile.delete()) {
                throw IOException("Failed to replace existing poster file ${targetFile.name}")
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sampleSize = 1
        val maxEdge = maxOf(width, height)
        while (maxEdge / sampleSize > maxEdgePx * 2) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun drawBackground(canvas: Canvas) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
        }
        canvas.drawRect(0f, 0f, POSTER_WIDTH.toFloat(), POSTER_HEIGHT.toFloat(), bgPaint)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                POSTER_WIDTH.toFloat(),
                760f,
                intArrayOf(
                    withAlpha(primaryContainerColor, 90),
                    withAlpha(brandTealColor, 26),
                    withAlpha(bgColor, 0),
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, POSTER_WIDTH.toFloat(), 760f, glowPaint)
    }

    private fun drawHeroHeader(canvas: Canvas, year: Int, mikuBanner: Bitmap?) {
        val heroRect = RectF(HORIZONTAL_MARGIN, 52f, HORIZONTAL_MARGIN + CONTENT_WIDTH, 472f)
        val heroRadius = 36f
        val clipPath = Path().apply {
            addRoundRect(heroRect, heroRadius, heroRadius, Path.Direction.CW)
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                heroRect.left,
                heroRect.top,
                heroRect.right,
                heroRect.bottom,
                intArrayOf(cardElevatedColor, cardColor),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRoundRect(heroRect, heroRadius, heroRadius, fillPaint)

        canvas.save()
        canvas.clipPath(clipPath)

        if (mikuBanner != null && !mikuBanner.isRecycled && mikuBanner.width > 0 && mikuBanner.height > 0) {
            val panelRect = RectF(heroRect.left + 530f, heroRect.top, heroRect.right, heroRect.bottom)
            val panelAspect = panelRect.width() / panelRect.height()
            val bannerAspect = mikuBanner.width.toFloat() / mikuBanner.height.toFloat()
            val srcRect = if (bannerAspect > panelAspect) {
                val srcHeight = mikuBanner.height
                val srcWidth = (srcHeight * panelAspect).roundToInt().coerceIn(1, mikuBanner.width)
                val srcLeft = (mikuBanner.width - srcWidth) / 2
                Rect(srcLeft, 0, srcLeft + srcWidth, srcHeight)
            } else {
                val srcWidth = mikuBanner.width
                val srcHeight = (srcWidth / panelAspect).roundToInt().coerceIn(1, mikuBanner.height)
                Rect(0, 0, srcWidth, srcHeight)
            }
            val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(mikuBanner, srcRect, panelRect, bitmapPaint)

            // Blend bright artwork edge into dark-teal hero surface without obscuring Miku's face.
            val horizontalScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    panelRect.left,
                    0f,
                    panelRect.right,
                    0f,
                    intArrayOf(
                        cardColor,
                        withAlpha(cardColor, 180),
                        withAlpha(cardColor, 20),
                        withAlpha(cardColor, 0),
                    ),
                    floatArrayOf(0f, 0.28f, 0.65f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(panelRect, horizontalScrim)

            val bottomScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    panelRect.bottom - 110f,
                    0f,
                    panelRect.bottom,
                    intArrayOf(withAlpha(cardColor, 0), withAlpha(cardColor, 170)),
                    null,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(panelRect, bottomScrim)
        } else {
            val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = withAlpha(brandTealColor, 42)
            }
            canvas.drawCircle(heroRect.right - 130f, heroRect.centerY(), 170f, orbPaint)
            orbPaint.color = withAlpha(primaryColor, 34)
            canvas.drawCircle(heroRect.right - 220f, heroRect.top + 110f, 95f, orbPaint)
        }

        val leftX = heroRect.left + 44f
        val pillRect = RectF(leftX, heroRect.top + 46f, leftX + 292f, heroRect.top + 96f)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryContainerColor }
        canvas.drawRoundRect(pillRect, 25f, 25f, pillPaint)

        val pillTextPaint = createTextPaint(22f, onPrimaryContainerColor, bold = true)
        canvas.drawText("MIKUSONGSTRACKER", pillRect.left + 24f, pillRect.top + 33f, pillTextPaint)

        val yearPaint = createTextPaint(108f, primaryColor, bold = true)
        canvas.drawText(year.toString(), leftX, heroRect.top + 226f, yearPaint)

        val wrappedPaint = createTextPaint(52f, onSurfaceColor, bold = true)
        canvas.drawText("WRAPPED", leftX, heroRect.top + 296f, wrappedPaint)

        val subtitlePaint = createTextPaint(28f, onSurfaceVariantColor, bold = false)
        canvas.drawText("Your Year in Music", leftX, heroRect.top + 356f, subtitlePaint)

        canvas.restore()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = brandTealColor
        }
        canvas.drawRoundRect(heroRect, heroRadius, heroRadius, borderPaint)
    }

    private fun drawTotalsRow(canvas: Canvas, data: WrappedData) {
        val top = 500f
        val bottom = 676f
        val gap = 24f
        val cardWidth = (CONTENT_WIDTH - gap) / 2f

        val hoursRect = RectF(HORIZONTAL_MARGIN, top, HORIZONTAL_MARGIN + cardWidth, bottom)
        val songsRect = RectF(hoursRect.right + gap, top, hoursRect.right + gap + cardWidth, bottom)

        drawCardSurface(canvas, hoursRect, 28f)
        drawCardSurface(canvas, songsRect, 28f)

        val labelPaint = createTextPaint(22f, primaryColor, bold = true)
        val valuePaint = createTextPaint(54f, onSurfaceColor, bold = true)
        val subPaint = createTextPaint(22f, onSurfaceVariantColor, bold = false)
        val maxTextWidth = cardWidth - 64f

        canvas.drawText("LISTENING TIME", hoursRect.left + 32f, hoursRect.top + 52f, labelPaint)
        val hoursText = ellipsizeText(formatListeningHours(data.totalDurationMs), valuePaint, maxTextWidth)
        canvas.drawText(hoursText, hoursRect.left + 32f, hoursRect.top + 114f, valuePaint)
        canvas.drawText(
            ellipsizeText("across ${data.year}", subPaint, maxTextWidth),
            hoursRect.left + 32f,
            hoursRect.top + 148f,
            subPaint,
        )

        canvas.drawText("SONGS PLAYED", songsRect.left + 32f, songsRect.top + 52f, labelPaint)
        val songsText = ellipsizeText(data.totalSongs.toString(), valuePaint, maxTextWidth)
        canvas.drawText(songsText, songsRect.left + 32f, songsRect.top + 114f, valuePaint)
        val uniqueLabel = "${data.uniqueSongs} unique • ${data.uniqueArtists} artists"
        canvas.drawText(
            ellipsizeText(uniqueLabel, subPaint, maxTextWidth),
            songsRect.left + 32f,
            songsRect.top + 148f,
            subPaint,
        )
    }

    private fun drawTopFiveSongsCard(canvas: Canvas, data: WrappedData) {
        val cardRect = RectF(HORIZONTAL_MARGIN, 704f, HORIZONTAL_MARGIN + CONTENT_WIDTH, 1274f)
        drawCardSurface(canvas, cardRect, 28f)

        val headerPaint = createTextPaint(24f, primaryColor, bold = true)
        val rightLabelPaint = createTextPaint(20f, outlineColor, bold = true).apply {
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("TOP 5 SONGS", cardRect.left + 36f, cardRect.top + 54f, headerPaint)
        canvas.drawText("MOST PLAYED", cardRect.right - 36f, cardRect.top + 54f, rightLabelPaint)

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(secondaryContainerColor, 140)
            strokeWidth = 2f
        }
        canvas.drawLine(cardRect.left + 36f, cardRect.top + 76f, cardRect.right - 36f, cardRect.top + 76f, dividerPaint)

        val songs = data.topFiveSongs.take(5)
        if (songs.isEmpty()) {
            val emptyPaint = createTextPaint(28f, onSurfaceVariantColor, bold = false)
            canvas.drawText(
                "No ranked songs recorded for ${data.year} yet.",
                cardRect.left + 36f,
                cardRect.top + 170f,
                emptyPaint,
            )
            return
        }

        val rowStartY = cardRect.top + 96f
        val rowHeight = 90f
        songs.forEachIndexed { index, song ->
            drawTopSongRow(
                canvas = canvas,
                cardRect = cardRect,
                rowTop = rowStartY + index * rowHeight,
                rank = index + 1,
                song = song,
            )
        }
    }

    private fun drawTopSongRow(
        canvas: Canvas,
        cardRect: RectF,
        rowTop: Float,
        rank: Int,
        song: RankedSong,
    ) {
        val badgeRect = RectF(cardRect.left + 36f, rowTop + 10f, cardRect.left + 102f, rowTop + 62f)
        val (badgeBg, badgeFg) = when (rank) {
            1 -> primaryColor to onPrimaryColor
            2 -> brandTealColor to onPrimaryColor
            3 -> secondaryContainerColor to onPrimaryContainerColor
            else -> chipSurfaceColor to onSurfaceVariantColor
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeBg }
        canvas.drawRoundRect(badgeRect, 18f, 18f, badgePaint)

        val rankPaint = createTextPaint(24f, badgeFg, bold = true).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("#$rank", badgeRect.centerX(), badgeRect.top + 35f, rankPaint)

        val playLabel = "${song.playCount}×"
        val pillTextPaint = createTextPaint(24f, onPrimaryContainerColor, bold = true).apply {
            textAlign = Paint.Align.CENTER
        }
        val pillWidth = maxOf(88f, pillTextPaint.measureText(playLabel) + 34f)
        val pillRect = RectF(
            cardRect.right - 36f - pillWidth,
            rowTop + 12f,
            cardRect.right - 36f,
            rowTop + 60f,
        )
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryContainerColor }
        canvas.drawRoundRect(pillRect, 24f, 24f, pillPaint)
        canvas.drawText(playLabel, pillRect.centerX(), pillRect.top + 33f, pillTextPaint)

        val textLeft = badgeRect.right + 22f
        val maxTextWidth = (pillRect.left - 20f) - textLeft

        val titlePaint = createTextPaint(30f, onSurfaceColor, bold = true)
        val safeTitle = song.title.ifBlank { "Untitled Track" }
        canvas.drawText(
            ellipsizeText(safeTitle, titlePaint, maxTextWidth),
            textLeft,
            rowTop + 33f,
            titlePaint,
        )

        val artistPaint = createTextPaint(22f, onSurfaceVariantColor, bold = false)
        val safeArtist = song.artist.ifBlank { "Unknown Artist" }
        val subtitle = "$safeArtist • ${formatListeningHours(song.totalDurationMs)}"
        canvas.drawText(
            ellipsizeText(subtitle, artistPaint, maxTextWidth),
            textLeft,
            rowTop + 64f,
            artistPaint,
        )
    }

    private fun drawTopArtistAndAlbumRow(canvas: Canvas, data: WrappedData) {
        val top = 1302f
        val bottom = 1502f
        val gap = 24f
        val cardWidth = (CONTENT_WIDTH - gap) / 2f

        val artistRect = RectF(HORIZONTAL_MARGIN, top, HORIZONTAL_MARGIN + cardWidth, bottom)
        val albumRect = RectF(artistRect.right + gap, top, artistRect.right + gap + cardWidth, bottom)

        drawCardSurface(canvas, artistRect, 28f)
        drawCardSurface(canvas, albumRect, 28f)

        val maxTextWidth = cardWidth - 64f
        val labelPaint = createTextPaint(22f, primaryColor, bold = true)
        val titlePaint = createTextPaint(34f, onSurfaceColor, bold = true)
        val subPaint = createTextPaint(22f, onSurfaceVariantColor, bold = false)

        // #1 Artist card
        canvas.drawText("#1 ARTIST", artistRect.left + 32f, artistRect.top + 52f, labelPaint)
        val topArtist = data.topArtist
        val artistName = topArtist?.artist?.ifBlank { "Unknown Artist" } ?: "No artist data"
        val artistSub = if (topArtist != null) {
            "${topArtist.playCount} plays • ${formatListeningHours(topArtist.totalDurationMs)}"
        } else {
            "Play music to unlock"
        }
        canvas.drawText(
            ellipsizeText(artistName, titlePaint, maxTextWidth),
            artistRect.left + 32f,
            artistRect.top + 112f,
            titlePaint,
        )
        canvas.drawText(
            ellipsizeText(artistSub, subPaint, maxTextWidth),
            artistRect.left + 32f,
            artistRect.top + 154f,
            subPaint,
        )

        // #1 Album card
        val albumLabelPaint = createTextPaint(22f, brandTealColor, bold = true)
        canvas.drawText("#1 ALBUM", albumRect.left + 32f, albumRect.top + 52f, albumLabelPaint)
        val topAlbum = data.topAlbum
        if (topAlbum != null) {
            val albumName = topAlbum.album.ifBlank { "Untitled Album" }
            val albumArtist = topAlbum.artist.ifBlank { "Unknown Artist" }
            val albumSub = "$albumArtist • ${topAlbum.playCount} plays"
            canvas.drawText(
                ellipsizeText(albumName, titlePaint, maxTextWidth),
                albumRect.left + 32f,
                albumRect.top + 112f,
                titlePaint,
            )
            canvas.drawText(
                ellipsizeText(albumSub, subPaint, maxTextWidth),
                albumRect.left + 32f,
                albumRect.top + 154f,
                subPaint,
            )
        } else {
            val mutedTitlePaint = createTextPaint(30f, onSurfaceVariantColor, bold = true)
            val mutedSubPaint = createTextPaint(22f, outlineColor, bold = false)
            canvas.drawText(
                ellipsizeText("Singles & Tracks", mutedTitlePaint, maxTextWidth),
                albumRect.left + 32f,
                albumRect.top + 112f,
                mutedTitlePaint,
            )
            canvas.drawText(
                ellipsizeText("No tagged album plays", mutedSubPaint, maxTextWidth),
                albumRect.left + 32f,
                albumRect.top + 154f,
                mutedSubPaint,
            )
        }
    }

    private fun drawAppBreakdownCard(canvas: Canvas, apps: List<AppBreakdownRow>) {
        val cardRect = RectF(HORIZONTAL_MARGIN, 1530f, HORIZONTAL_MARGIN + CONTENT_WIDTH, 1808f)
        drawCardSurface(canvas, cardRect, 28f)

        val headerPaint = createTextPaint(24f, primaryColor, bold = true)
        canvas.drawText("WHERE YOU LISTENED", cardRect.left + 36f, cardRect.top + 52f, headerPaint)

        val totalPlays = apps.sumOf { it.playCount }
        if (apps.isEmpty() || totalPlays <= 0) {
            val emptyPaint = createTextPaint(26f, onSurfaceVariantColor, bold = false)
            canvas.drawText(
                "No music app breakdown recorded yet.",
                cardRect.left + 36f,
                cardRect.top + 134f,
                emptyPaint,
            )
            return
        }

        val barRect = RectF(cardRect.left + 36f, cardRect.top + 78f, cardRect.right - 36f, cardRect.top + 106f)
        val barPath = Path().apply {
            addRoundRect(barRect, 14f, 14f, Path.Direction.CW)
        }
        val barBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipSurfaceColor }
        canvas.drawRoundRect(barRect, 14f, 14f, barBgPaint)

        canvas.save()
        canvas.clipPath(barPath)
        val totalBarWidth = barRect.width()
        var currentLeft = barRect.left
        val visibleApps = apps.take(5)
        val visibleTotal = visibleApps.sumOf { it.playCount.coerceAtLeast(1) }.toFloat()
        visibleApps.forEachIndexed { index, row ->
            val fraction = row.playCount.coerceAtLeast(1).toFloat() / visibleTotal
            val segWidth = if (index == visibleApps.lastIndex) {
                barRect.right - currentLeft
            } else {
                totalBarWidth * fraction
            }
            val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = appSegmentColor(index).toArgb()
            }
            canvas.drawRect(currentLeft, barRect.top, currentLeft + segWidth, barRect.bottom, segPaint)
            currentLeft += segWidth
        }
        canvas.restore()

        val legendApps = apps.take(4)
        val colWidth = (cardRect.width() - 96f) / 2f
        val namePaint = createTextPaint(24f, onSurfaceColor, bold = true)
        val metaPaint = createTextPaint(21f, onSurfaceVariantColor, bold = false)
        legendApps.forEachIndexed { index, row ->
            val col = index % 2
            val rowIdx = index / 2
            val cellLeft = cardRect.left + 36f + col * (colWidth + 24f)
            val cellTop = cardRect.top + 132f + rowIdx * 66f

            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = appSegmentColor(index).toArgb()
            }
            canvas.drawCircle(cellLeft + 8f, cellTop + 14f, 8f, dotPaint)

            val appName = row.sourceAppName.ifBlank { row.sourcePackage }.ifBlank { "Music App" }
            val textLeft = cellLeft + 26f
            val maxColTextWidth = colWidth - 26f
            canvas.drawText(
                ellipsizeText(appName, namePaint, maxColTextWidth),
                textLeft,
                cellTop + 22f,
                namePaint,
            )
            val meta = "${formatSharePercent(row.playCount, totalPlays)} • ${formatListeningHours(row.totalDurationMs)}"
            canvas.drawText(
                ellipsizeText(meta, metaPaint, maxColTextWidth),
                textLeft,
                cellTop + 50f,
                metaPaint,
            )
        }
    }

    private fun drawFooter(canvas: Canvas) {
        val footerPaint = createTextPaint(22f, outlineColor, bold = false).apply {
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "MikuSongsTracker • Offline Music Stats",
            POSTER_WIDTH / 2f,
            1874f,
            footerPaint,
        )
    }

    private fun drawCardSurface(canvas: Canvas, rect: RectF, radius: Float) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardColor
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = withAlpha(secondaryContainerColor, 170)
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private fun createTextPaint(
        sizePx: Float,
        @ColorInt color: Int,
        bold: Boolean,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.textSize = sizePx
        this.typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun ellipsizeText(text: String, paint: TextPaint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return ""
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    @ColorInt
    private fun withAlpha(@ColorInt color: Int, alpha: Int): Int =
        android.graphics.Color.argb(
            alpha.coerceIn(0, 255),
            android.graphics.Color.red(color),
            android.graphics.Color.green(color),
            android.graphics.Color.blue(color),
        )
}
