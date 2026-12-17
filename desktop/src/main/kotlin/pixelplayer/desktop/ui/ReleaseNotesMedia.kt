package pixelplayer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import org.commonmark.node.Image as NotesImage
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import pixelplayer.desktop.online.vkUnescape
import java.awt.Font
import java.awt.font.FontRenderContext
import java.awt.geom.PathIterator
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import org.w3c.dom.Element
import java.net.URI
import kotlin.math.roundToInt

internal data class ReleaseImage(val source: URI, val alt: String, val href: URI?, val height: Int?)

private val imgTag = Regex("""<img\b(?:[^<>"']++|"[^"]*"|'[^']*')*+>""", RegexOption.IGNORE_CASE)
private val aTag = Regex("""<a\b([^>]*)>(.*?)</a\s*>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val attr = Regex("""([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
private val paragraphs = Regex("""</?p\b[^>]*>""", RegexOption.IGNORE_CASE)

private fun attributes(source: String): Map<String, String> =
    attr.findAll(source).associate { it.groupValues[1].lowercase() to vkUnescape(it.groups[2]?.value ?: it.groupValues[3]) }

private fun markdownTarget(value: String): String = value.replace(" ", "%20").replace("<", "%3C").replace(">", "%3E").replace("|", "%7C")
private fun markdownLabel(value: String): String = value.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]").replace("|", "\\|")

internal fun normalizeReleaseHtml(notes: String): String {
    val paragraphsRemoved = paragraphs.replace(notes, "")
    val images = imgTag.replace(paragraphsRemoved) { match ->
        val attrs = attributes(match.value)
        val src = attrs["src"] ?: return@replace markdownLabel(attrs["alt"].orEmpty())
        val alt = markdownLabel(attrs["alt"].orEmpty())
        val hint = attrs["height"]?.toIntOrNull()?.let { " \"height=$it\"" }.orEmpty()
        "![$alt](<${markdownTarget(src)}>$hint)"
    }
    return aTag.replace(images) { match ->
        val label = match.groupValues[2].trim()
        val href = attributes(match.groupValues[1])["href"]
        if (href == null) label else "[$label](<${markdownTarget(href)}>)"
    }
}

internal fun releaseUrl(page: URI, href: String): URI? =
    runCatching { page.resolve(href) }.getOrNull()?.takeIf {
        it.host != null && it.userInfo == null && (it.scheme.equals("https", true) || it.scheme.equals("http", true))
    }

internal fun releaseImages(node: Node, page: URI, target: URI? = null): List<ReleaseImage> = when (node) {
    is NotesImage -> releaseUrl(page, node.destination)?.let { source ->
        val alt = AnnotatedString.Builder().apply { appendNode(node, page, SpanStyle(), SpanStyle()) }.toAnnotatedString().text
        listOf(ReleaseImage(source, alt, target, node.title?.removePrefix("height=")?.toIntOrNull()))
    }.orEmpty()
    is Link -> node.children().flatMap { releaseImages(it, page, releaseUrl(page, node.destination)) }.toList()
    else -> node.children().flatMap { releaseImages(it, page, target) }.toList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReleaseImages(images: List<ReleaseImage>) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        images.forEach { image -> key(image) { ReleaseArtwork(image) } }
    }
}

@Composable
private fun ReleaseArtwork(image: ReleaseImage) {
    val bitmap by produceState(releaseImageCache.get(image.source), image.source) {
        value = releaseImageCache.get(image.source) ?: runInterruptible(Dispatchers.IO) { loadReleaseImage(image.source) }
            ?.also { releaseImageCache.put(image.source, it) }
    }
    val artwork = bitmap
    val href = image.href
    val handler = LocalUriHandler.current
    if (artwork != null) {
        val size = image.height?.coerceIn(18, 56)?.let { height ->
            val width = (height * artwork.width.toFloat() / artwork.height).coerceIn(20f, 260f)
            Modifier.size(width.dp, height.dp)
        } ?: Modifier.fillMaxWidth().height(135.dp)
        Image(artwork, image.alt, if (href == null) size else size.clickable(
            onClickLabel = image.alt, role = Role.Button, onClick = { handler.openUri(href.toString()) }
        ), contentScale = ContentScale.Fit)
    } else if (image.alt.isNotBlank()) {
        val style = MaterialTheme.typography.bodyMedium
        if (href == null) Text(image.alt, style = style, color = MaterialTheme.colorScheme.onSurface)
        else Text(
            AnnotatedString.Builder().apply {
                withLink(LinkAnnotation.Url(href.toString(), TextLinkStyles(style = SpanStyle(color = MaterialTheme.colorScheme.primary)))) {
                    append(image.alt)
                }
            }.toAnnotatedString(),
            style = style,
        )
    }
}

@Composable
internal fun ReleaseTable(rows: List<List<Node>>, page: URI, link: SpanStyle, code: SpanStyle) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { cells ->
            if (cells.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    cells.forEachIndexed { index, cell ->
                        val images = remember(cell, page) { releaseImages(cell, page) }
                        Column(Modifier.weight(if (index == 0) 1f else 2f)) {
                            if (images.isEmpty()) {
                                val text = remember(cell, page, link, code) {
                                    AnnotatedString.Builder().apply { appendNode(cell, page, link, code) }.toAnnotatedString()
                                }
                                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            } else ReleaseImages(images)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

private object releaseImageCache {
    private val values = LinkedHashMap<URI, ImageBitmap>(16, .75f, true)
    fun get(uri: URI): ImageBitmap? = synchronized(values) { values[uri] }
    fun put(uri: URI, bitmap: ImageBitmap) = synchronized(values) {
        values[uri] = bitmap
        if (values.size > 24) values.remove(values.keys.first())
    }
}

private fun loadReleaseImage(uri: URI): ImageBitmap? {
    if (uri.scheme != "https" || uri.host !in setOf("raw.githubusercontent.com", "img.shields.io", "user-images.githubusercontent.com",
            "avatars.githubusercontent.com", "private-user-images.githubusercontent.com")) return null
    return runCatching {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        val (content, mime) = try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            if (connection.responseCode != 200) return null
            val limit = 1_048_576
            val bytes = connection.inputStream.use { it.readNBytes(limit + 1) }.takeIf { it.size <= limit } ?: return null
            bytes to connection.contentType
        } finally {
            connection.disconnect()
        }
        if (uri.path.endsWith(".svg", ignoreCase = true) || mime?.startsWith("image/svg+xml") == true) {
            renderReleaseSvg(content)
        } else SkiaImage.makeFromEncoded(content).let { image ->
            if (image.width <= 2400 && image.height <= 1200) image.toComposeImageBitmap() else {
                image.close()
                null
            }
        }
    }.getOrNull()
}

internal fun renderReleaseSvg(content: ByteArray): ImageBitmap? =
    Data.makeFromBytes(outlineSvgText(content)).use { svgData ->
    SVGDOM(svgData).use { svg ->
        val root = svg.root ?: return null
        val viewBox = root.viewBox
        val width = root.width.value.takeIf { it > 0 && root.width.unit.name != "PERCENTAGE" } ?: viewBox?.width ?: return null
        val height = root.height.value.takeIf { it > 0 && root.height.unit.name != "PERCENTAGE" } ?: viewBox?.height ?: return null
        if (!width.isFinite() || !height.isFinite() || width <= 0 || height <= 0) return null
        val scale = minOf(2f, 1600f / width, 460f / height)
        Surface.makeRasterN32Premul((width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1)).use { surface ->
            svg.setContainerSize(width, height)
            surface.canvas.scale(scale, scale)
            svg.render(surface.canvas)
            surface.makeImageSnapshot().toComposeImageBitmap()
        }
    }
}


// The SVG rasterizer handles paths and fills. Convert badge labels to paths using local fonts.
private fun outlineSvgText(content: ByteArray): ByteArray {
    if ("<text" !in content.decodeToString()) return content
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
    }
    val document = factory.newDocumentBuilder().parse(content.inputStream())
    val svg = document.documentElement.namespaceURI ?: return content
    val nodes = document.getElementsByTagNameNS(svg, "text")
    val labels = (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    val context = FontRenderContext(null, true, true)
    for (label in labels) {
        val x = label.getAttribute("x").toFloatOrNull() ?: continue
        val y = label.getAttribute("y").toFloatOrNull() ?: continue
        val value = label.textContent.trim().take(128)
        if (value.isBlank()) continue
        val size = label.inheritedSvgAttribute("font-size").removeSuffix("px").toFloatOrNull()?.coerceIn(1f, 512f) ?: 12f
        val weight = label.inheritedSvgAttribute("font-weight")
        val style = if (weight == "bold" || (weight.toIntOrNull() ?: 0) >= 600) Font.BOLD else Font.PLAIN
        val family = label.inheritedSvgAttribute("font-family").substringBefore(',').trim().ifBlank { Font.SANS_SERIF }
        val font = Font(family, style, 1).deriveFont(size)
        val run = font.createGlyphVector(context, value)
        val bounds = run.logicalBounds
        val alignedX = when (label.inheritedSvgAttribute("text-anchor")) {
            "middle" -> x - bounds.width.toFloat() / 2
            "end" -> x - bounds.width.toFloat()
            else -> x
        }
        val outline = document.createElementNS(svg, "path")
        for (attr in listOf("fill", "fill-opacity", "opacity", "transform", "filter", "stroke", "stroke-width")) {
            if (label.hasAttribute(attr)) outline.setAttribute(attr, label.getAttribute(attr))
        }
        outline.setAttribute("d", glyphPath(run.getOutline(alignedX, y).getPathIterator(null)))
        label.parentNode.replaceChild(outline, label)
    }
    val output = ByteArrayOutputStream()
    TransformerFactory.newInstance().apply {
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "")
    }.newTransformer().transform(DOMSource(document), StreamResult(output))
    return output.toByteArray()
}

private fun Element.inheritedSvgAttribute(name: String): String =
    generateSequence(this) { it.parentNode as? Element }
        .map { it.getAttribute(name) }.firstOrNull(String::isNotBlank).orEmpty()

private fun glyphPath(iterator: PathIterator): String = buildString {
    val points = FloatArray(6)
    while (!iterator.isDone) {
        val (command, coordinates) = when (iterator.currentSegment(points)) {
            PathIterator.SEG_MOVETO -> 'M' to 2
            PathIterator.SEG_LINETO -> 'L' to 2
            PathIterator.SEG_QUADTO -> 'Q' to 4
            PathIterator.SEG_CUBICTO -> 'C' to 6
            else -> 'Z' to 0
        }
        append(command)
        repeat(coordinates) { append(' ').append(points[it]) }
        iterator.next()
    }
}
