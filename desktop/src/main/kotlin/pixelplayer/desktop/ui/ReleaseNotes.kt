package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.*
import org.commonmark.node.Text as MarkdownText
import org.commonmark.parser.Parser
import pixelplayer.desktop.i18n.tr

private val releaseNotesParser = Parser.builder().extensions(
    listOf(TablesExtension.create(), StrikethroughExtension.create()),
).build()

@Composable
internal fun ReleaseNotes(markdown: String, page: URI) {
    val colors = MaterialTheme.colorScheme
    val link = SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline)
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHighest)
    val text = remember(markdown, page, link, code) { formatReleaseNotes(markdown, page, link, code) }
    if (text.isBlank()) return

    val motion = LocalPixelMotion.current
    var expanded by remember(markdown, page) { mutableStateOf(false) }
    var canExpand by remember(markdown, page) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Что нового"), style = MaterialTheme.typography.titleSmall)
        SelectionContainer {
            AnimatedContent(
                targetState = expanded,
                modifier = Modifier.fillMaxWidth(),
                transitionSpec = {
                    if (motion) {
                        (fadeIn(tween(190, delayMillis = 65)) togetherWith fadeOut(tween(95)))
                            .using(SizeTransform { _, _ -> tween(300) })
                    } else {
                        (fadeIn(snap()) togetherWith fadeOut(snap())).using(SizeTransform { _, _ -> snap() })
                    }
                },
                label = "Release notes",
            ) { full ->
                Text(
                    text,
                    maxLines = if (full) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    onTextLayout = { if (!full) canExpand = it.hasVisualOverflow },
                )
            }
        }
        if (canExpand || expanded) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) tr("Скрыть описание") else tr("Показать полностью"))
            }
        }
    }
}

internal fun formatReleaseNotes(
    markdown: String,
    page: URI,
    link: SpanStyle = SpanStyle(textDecoration = TextDecoration.Underline),
    code: SpanStyle = SpanStyle(fontFamily = FontFamily.Monospace),
): AnnotatedString {
    val document = releaseNotesParser.parse(markdown.trim())
    return AnnotatedString.Builder().apply {
        appendBlocks(document, page, link, code)
    }.toAnnotatedString()
}

private fun AnnotatedString.Builder.appendBlocks(parent: Node, page: URI, link: SpanStyle, code: SpanStyle) {
    val blocks = parent.children().filterNot { it is LinkReferenceDefinition || it is HtmlBlock }
    blocks.forEachIndexed { index, node ->
        if (index != 0) append("\n\n")
        appendNode(node, page, link, code)
    }
}

private fun AnnotatedString.Builder.appendNode(node: Node, page: URI, link: SpanStyle, code: SpanStyle) {
    fun AnnotatedString.Builder.inline() = node.children().forEach { appendNode(it, page, link, code) }
    when (node) {
        is MarkdownText -> append(node.literal)
        is SoftLineBreak -> append(' ')
        is HardLineBreak -> append('\n')
        is Heading -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = (if (node.level < 3) 18 else 15).sp)) { inline() }
        is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inline() }
        is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { inline() }
        is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { inline() }
        is Code -> withStyle(code) { append(node.literal) }
        is FencedCodeBlock -> withStyle(code) { append(node.literal.trimEnd()) }
        is IndentedCodeBlock -> withStyle(code) { append(node.literal.trimEnd()) }
        is Link -> {
            val url = runCatching { page.resolve(node.destination) }.getOrNull()
            if (url?.scheme.equals("https", true) || url?.scheme.equals("http", true)) {
                withLink(LinkAnnotation.Url(url.toString(), TextLinkStyles(style = link))) { inline() }
            } else inline()
        }
        is ListBlock -> {
            node.children().forEachIndexed { index, item ->
                if (index != 0) append('\n')
                append(if (node is OrderedList) "${(node.markerStartNumber ?: 1) + index}.  " else "•  ")
                appendBlocks(item, page, link, code)
            }
        }
        is BlockQuote -> {
            append("│  ")
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendBlocks(node, page, link, code) }
        }
        is ThematicBreak -> append("────────")
        is TableRow -> {
            node.children().forEachIndexed { index, cell ->
                if (index != 0) append("  ·  ")
                appendNode(cell, page, link, code)
            }
            append('\n')
        }
        is TableCell -> if (node.isHeader) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { inline() } else inline()
        is HtmlInline -> if (node.literal.matches(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE))) append('\n')
        else -> inline()
    }
}

private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }
