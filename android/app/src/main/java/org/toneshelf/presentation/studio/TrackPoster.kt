@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.model.Song
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as Argb
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.*
import org.toneshelf.data.model.Lyrics
import org.toneshelf.presentation.components.rememberArtworkModelWithCacheVersion
import java.io.File
import kotlin.math.*

internal enum class CardRatio(val ratio: String, val w: Int, val h: Int) {
    Square("1:1",1080,1080), Portrait("4:5",1080,1350), Story("9:16",1080,1920), Wide("16:9",1920,1080)
}

private data class CardLook(
    val ratio: CardRatio = CardRatio.Portrait, val layout: Int = 0, val hue: Int = 0,
    val dark: Boolean = true, val quotes: Boolean = true, val artSize: Float = .8f, val typeSize: Float = .72f
)

private data class CardArt(val bitmap: Bitmap?, val primary: Int, val secondary: Int)

private fun mix(first: Int, second: Int, fraction: Float) = ColorUtils.blendARGB(first, second, fraction)

private fun AndroidCanvas.flower(cx: Float, cy: Float, radius: Float, color: Int) {
    val path = Path()
    for (index in 0 until 180) {
        val angle = index * PI / 90
        val r = radius * (.94 + .06 * cos(angle*10))
        val x = cx + (r * cos(angle)).toFloat()
        val y = cy + (r * sin(angle)).toFloat()
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
}

private fun AndroidCanvas.cover(bitmap: Bitmap?, bounds: RectF, rounding: Float, a: Int, b: Int) {
    save()
    clipPath(Path().apply { addRoundRect(bounds, rounding, rounding, Path.Direction.CW) })
    if (bitmap == null) {
        drawRect(bounds, Paint().apply { shader = LinearGradient(bounds.left, bounds.top, bounds.right,
            bounds.bottom, a, b, Shader.TileMode.CLAMP) })
        flower(bounds.centerX(),bounds.centerY(),bounds.width()*.22f,mix(a,Argb.WHITE,.47f))
        drawCircle(bounds.centerX(),bounds.centerY(),bounds.width()*.065f,Paint(Paint.ANTI_ALIAS_FLAG).apply { color=b })
    } else {
        val scale = max(bounds.width() / bitmap.width, bounds.height() / bitmap.height)
        val w = (bounds.width() / scale).roundToInt().coerceIn(1,bitmap.width)
        val h = (bounds.height() / scale).roundToInt().coerceIn(1,bitmap.height)
        val x = (bitmap.width-w)/2
        val y = (bitmap.height-h)/2
        drawBitmap(bitmap, Rect(x,y,x+w,y+h), bounds, Paint(Paint.FILTER_BITMAP_FLAG))
    }
    restore()
}

private fun AndroidCanvas.poster(song: Song, appearance: CardLook, art: CardArt, lines: List<String>) {
    val w = appearance.ratio.w.toFloat()
    val h = appearance.ratio.h.toFloat()
    val wide = w > h
    val hasWords = lines.isNotEmpty()
    val paper = if (appearance.dark) 0xFF100F12.toInt() else 0xFFFFFBF7.toInt()
    val fg = if (appearance.dark) 0xFFFEFAF8.toInt() else 0xFF1D191D.toInt()
    val a = when (appearance.hue) {
        1 -> art.secondary
        2 -> mix(art.primary, 0xFFFF9361.toInt(), .64f)
        3 -> mix(art.primary, 0xFFCDACFD.toInt(), .65f)
        else -> art.primary
    }
    val b = if (appearance.hue == 1) art.primary else art.secondary
    val top = mix(paper, a, if (appearance.dark) .35f else .24f)
    val bottom = mix(paper, b, .11f)
    val accent = mix(a, fg, .59f)
    val photo = appearance.layout == 2
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    if (photo) {
        cover(art.bitmap,RectF(0f,0f,w,h),0f,a,b)
        paint.shader = LinearGradient(0f,0f,if(wide)w else 0f,if(wide)0f else h,
            ColorUtils.setAlphaComponent(top,128), ColorUtils.setAlphaComponent(bottom,250), Shader.TileMode.CLAMP)
    } else {
        paint.shader = LinearGradient(0f,0f,w*.82f,h,top,bottom,Shader.TileMode.CLAMP)
    }
    drawRect(0f,0f,w,h,paint)
    paint.shader = null
    val edgeLimit = when {
        wide -> 792f
        hasWords -> min(818f, h * if (h == 1080f && lines.sumOf { it.length } > 95) .37f else .46f)
        else -> min(848f,h*.63f)
    }
    val edge = edgeLimit * (.54f + .46f*appearance.artSize)
    val centerX = if (wide) 488f else w / 2
    val centerY = if (wide) 490f else if (hasWords) max(h*.055f + edge/2, edge*.64f + 12f) else (h-236f)*.48f
    if (appearance.layout == 0) {
        flower(centerX,centerY,edge*.636f, mix(top,fg,.26f))
        flower(centerX,centerY,edge*.61f, mix(mix(b,top,.62f),fg,.17f))
    }
    val coverRect = RectF(centerX-edge/2,centerY-edge/2,centerX+edge/2,centerY+edge/2)
    if (appearance.layout == 1) {
        val frame = RectF(coverRect).apply { inset(-15f,-15f) }
        paint.color = mix(top,fg,.18f)
        drawRoundRect(frame,46f,46f,paint)
    }
    cover(art.bitmap,coverRect,if (appearance.layout == 1) 34f else edge*.135f, a,b)
    val x = if (wide) 986f else 68f
    val span = (w - x - 68f).toInt()
    fun layout(value: String, textSize: Float, color: Int, maxLines: Int, bold: Boolean, centered: Boolean): StaticLayout {
        val type = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            this.textSize = textSize
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) 750 else 500, false)
            if (photo) setShadowLayer(7f,0f,1f,paper)
        }
        return StaticLayout.Builder.obtain(value,0,value.length,type,span)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
    }
    fun display(block: StaticLayout, y: Float) { save(); translate(x,y); block.draw(this); restore() }
    val titleY = if (wide) { if (hasWords) 102f else 396f } else coverRect.bottom +
        if (appearance.layout == 0) edge*.108f else 40f
    val title = layout(song.title, if (wide) 74f else 59f,fg,1,true,!wide)
    display(title,titleY)
    val by = layout(song.displayArtist,41f,mix(fg,bottom,.20f),1,false,!wide)
    display(by, titleY + title.height + 8)
    if (hasWords) {
        val upper = titleY + title.height + by.height + 34f
        val reserve = if (appearance.quotes) 49f else 0f
        val free = h - upper - 112f - reserve
        var px = (40f + appearance.typeSize * 40f).coerceAtMost(free / (lines.size * 1.16f)).coerceAtLeast(20f)
        val text = lines.joinToString("\n")
        var quote = layout(text, px, fg, 12, true,false)
        while (quote.height > free && px > 23f) {
            px = (px * free / quote.height).coerceIn(22f, px - 1f)
            quote = layout(text, px, fg, 12, true,false)
        }
        if (quote.height > free) quote = layout(text,px,fg,(free/(px*1.25f)).toInt().coerceAtLeast(1),true,false)
        val qy = upper + reserve + (free - quote.height).coerceAtLeast(0f) * .5f
        if (appearance.quotes) {
            paint.color = accent
            paint.textSize = 125f
            paint.typeface = Typeface.DEFAULT_BOLD
            drawText("“",x-3f,qy+29f,paint)
        }
        display(quote,qy)
    }
    flower(92f,h-66f,28f,accent)
    paint.color = paper
    drawCircle(92f,h-66f,8f,paint)
    paint.color = fg
    paint.typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
    paint.textSize = 31f
    drawText("ToneShelf",134f,h-54f,paint)
    listOf(accent,mix(b,fg,.24f),mix(a,fg,.25f)).forEachIndexed { index,color ->
        paint.color = color
        drawCircle(w-85f-index*50f,h-66f,21f,paint)
    }
}

private suspend fun exportPoster(
    context: Context, song: Song, style: CardLook, art: CardArt, lines: List<String>, share: Boolean
) {
    val uri = withContext(Dispatchers.IO) {
        val bitmap = Bitmap.createBitmap(style.ratio.w, style.ratio.h, Bitmap.Config.ARGB_8888)
        try {
            AndroidCanvas(bitmap).poster(song,style,art,lines)
            if (share) {
                val dir = File(context.cacheDir,"track-cards").apply { mkdirs() }
                dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }?.forEach { it.delete() }
                val file = File.createTempFile("ToneShelf_", ".png", dir)
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
                FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            } else {
                val resolver = context.contentResolver
                val meta = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME,"ToneShelf_${System.currentTimeMillis()}.png")
                    put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/ToneShelf")
                    put(MediaStore.Images.Media.IS_PENDING,1)
                }
                val result = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, meta))
                try {
                    checkNotNull(resolver.openOutputStream(result)).use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                    meta.clear()
                    meta.put(MediaStore.Images.Media.IS_PENDING,0)
                    check(resolver.update(result,meta,null,null) > 0)
                    result
                } catch (e: Exception) {
                    resolver.delete(result,null,null)
                    throw e
                }
            }
        } finally { bitmap.recycle() }
    }
    if (share) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("ToneShelf", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send,null))
    } else Toast.makeText(context,R.string.studio_poster_saved,Toast.LENGTH_SHORT).show()
}

@Composable
internal fun TrackPoster(
    song: Song, lyrics: Lyrics?, close: () -> Unit, initial: String? = null,
    wrapped: Boolean = false, copy: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val fallback = MaterialTheme.colorScheme.primary.toArgb()
    val secondary = MaterialTheme.colorScheme.tertiary.toArgb()
    val uri = rememberArtworkModelWithCacheVersion(song.albumArtUriString)
    val cover by produceState<CardArt?>(null, song.id, uri) {
        value = null
        value = withContext(Dispatchers.IO) {
            val art = uri?.let {
                context.imageLoader.execute(ImageRequest.Builder(context).data(it).size(1080)
                    .allowHardware(false).build()).drawable?.toBitmap()
            }
            val palette = art?.let { Palette.from(it).resizeBitmapArea(96*96).maximumColorCount(12).generate() }
            val primary = palette?.getVibrantColor(palette.getDominantColor(fallback)) ?: fallback
            CardArt(art, primary, palette?.getLightMutedColor(palette.getMutedColor(secondary)) ?: secondary)
        }
    }
    val lines = remember(lyrics,initial) {
        val synced = lyrics?.synced.orEmpty().map { it.line.trim() }.filter(String::isNotEmpty)
        val items = synced.ifEmpty { lyrics?.plain.orEmpty().flatMap { it.lines() }.map { it.trim() }.filter(String::isNotEmpty) }
        if (initial != null && initial.trim() !in items) listOf(initial.trim()) + items else items
    }
    var selected by remember(lines, initial) { mutableStateOf(lines.indexOf(initial?.trim()).takeIf { it>=0 }?.let { setOf(it) }.orEmpty()) }
    val picked = selected.sorted().map(lines::get)
    var look by remember { mutableStateOf(CardLook(quotes = !wrapped)) }
    var page by remember { mutableIntStateOf(if (initial == null || wrapped) 0 else 1) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val list = rememberLazyListState(selected.firstOrNull() ?: 0)
    fun write(share: Boolean) {
        val art = cover ?: return
        if (saving) return
        saving = true
        scope.launch {
            try { exportPoster(context,song,look,art,picked,share) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { Toast.makeText(context,R.string.studio_poster_error,Toast.LENGTH_SHORT).show() }
            finally { saving = false }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (wrapped) R.string.studio_card_slides else R.string.studio_card), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (copy != null) IconButton({ copy(); close() }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.studio_copy_text)) }
                    IconButton(close) { Icon(Icons.Rounded.Close, stringResource(R.string.studio_close)) }
                }
                val preview: @Composable (Modifier) -> Unit = { bounds ->
                    Box(bounds.clip(RoundedCornerShape(28.dp)).background(colors.surfaceContainerLowest).padding(10.dp),
                        contentAlignment = Alignment.Center) {
                        val art = cover
                        if (art == null) CircularProgressIndicator() else {
                            val style = look
                            val image by produceState<Bitmap?>(null,art,style,picked) {
                                delay(28)
                                value = withContext(Dispatchers.Default) {
                                    val b = Bitmap.createBitmap(style.ratio.w/2,style.ratio.h/2,Bitmap.Config.ARGB_8888)
                                    AndroidCanvas(b).apply { scale(.5f,.5f); poster(song,style,art,picked) }
                                    b
                                }
                            }
                            image?.let { Image(it.asImageBitmap(), song.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                        }
                    }
                }
                val options: @Composable (Modifier) -> Unit = { bounds ->
                    Column(bounds, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!wrapped) StudioSegments(listOf(stringResource(R.string.studio_settings), stringResource(R.string.studio_poster_lines) + " · ${picked.size}/4"),page) { page=it }
                        if (page == 0) {
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                StudioSegments(CardRatio.entries.map { it.ratio },look.ratio.ordinal) {
                                    look = look.copy(ratio = CardRatio.entries[it])
                                }
                                StudioSegments(listOf(stringResource(R.string.studio_flower),stringResource(R.string.studio_poster_album),stringResource(R.string.studio_poster_photo)),look.layout) {
                                    look = look.copy(layout=it)
                                }
                                StudioSegments(listOf(stringResource(R.string.studio_album_color),stringResource(R.string.studio_poster_duo),stringResource(R.string.studio_poster_warm),stringResource(R.string.studio_poster_soft)),look.hue) {
                                    look = look.copy(hue=it)
                                }
                                StudioToggle(stringResource(R.string.studio_poster_theme),look.dark) { look=look.copy(dark=it) }
                                StudioSetting(stringResource(R.string.studio_cover_size),look.artSize) { look=look.copy(artSize=it) }
                                StudioToggle(stringResource(R.string.studio_poster_quote),look.quotes) { look=look.copy(quotes=it) }
                                StudioSetting(stringResource(R.string.studio_size),look.typeSize) { look=look.copy(typeSize=it) }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(if (lines.isEmpty()) stringResource(R.string.studio_poster_no_lines) else stringResource(R.string.studio_poster_note),
                                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                TextButton({ selected = emptySet() },enabled = selected.isNotEmpty()) { Text(stringResource(R.string.studio_poster_none)) }
                            }
                            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                itemsIndexed(lines) { i, line ->
                                    val chosen = i in selected
                                    Surface({
                                        selected = if (chosen) selected - i else selected + i
                                    }, Modifier.fillMaxWidth(), enabled = chosen || selected.size < 4,
                                        shape = RoundedCornerShape(if (chosen) 24.dp else 12.dp),
                                        color = if (chosen) colors.primaryContainer else colors.surfaceContainerHigh) {
                                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(line,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                                            Box(Modifier.size(24.dp)) {
                                                if (chosen) Icon(Icons.Rounded.Check, stringResource(R.string.studio_active))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (landscape) Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    preview(Modifier.weight(.88f).fillMaxHeight())
                    options(Modifier.weight(1f).fillMaxHeight())
                } else Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    preview(Modifier.weight(.49f).fillMaxWidth())
                    options(Modifier.weight(.51f).fillMaxWidth())
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${look.ratio.w} × ${look.ratio.h}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    FilledTonalIconButton({ write(true) },enabled=cover!=null && !saving) { Icon(Icons.Rounded.Share,stringResource(R.string.studio_share)) }
                    Button({ write(false) }, enabled=cover!=null && !saving) { Text(stringResource(R.string.studio_poster_export)) }
                }
            }
        }
    }
}
