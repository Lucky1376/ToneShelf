package org.toneshelf.presentation.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.toneshelf.R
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

private val releaseNotesParser = Parser.builder().extensions(
    listOf(TablesExtension.create(), StrikethroughExtension.create()),
).build()

@Composable
internal fun ReleaseNotes(markdown: String, pageUrl: String, preview: Boolean = false) {
    if (markdown.isBlank()) return
    val colors = MaterialTheme.colorScheme
    val text = remember(markdown, pageUrl, colors) {
        formatReleaseNotes(
            markdown,
            runCatching { URI(pageUrl) }.getOrNull() ?: URI("https://github.com/Lucky1376/ToneShelf/releases"),
            SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline),
            SpanStyle(fontFamily = FontFamily.Monospace, background = colors.surfaceContainerHighest),
        )
    }
    if (text.isBlank()) return
    var expanded by rememberSaveable(pageUrl, markdown) { mutableStateOf(false) }
    var overflow by remember(text) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(if (preview) R.string.release_notes_preview else R.string.release_notes_heading),
            style = MaterialTheme.typography.titleSmall,
            color = colors.primary,
        )
        SelectionContainer {
            Text(
                text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 5,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
            )
        }
        if (expanded || overflow) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.release_notes_less else R.string.release_notes_more))
            }
        }
    }
}

private fun releaseUrl(page: URI, href: String): URI? =
    runCatching { page.resolve(href) }.getOrNull()?.takeIf {
        it.host != null && it.userInfo == null && (it.scheme.equals("https", true) || it.scheme.equals("http", true))
    }

internal fun formatReleaseNotes(
    markdown: String,
    page: URI,
    link: SpanStyle = SpanStyle(textDecoration = TextDecoration.Underline),
    code: SpanStyle = SpanStyle(fontFamily = FontFamily.Monospace),
): AnnotatedString {
    val document = releaseNotesParser.parse(markdown.trim())
    return formatReleaseNodes(document, page, link, code)
}

private fun formatReleaseNodes(document: Node, page: URI, link: SpanStyle, code: SpanStyle): AnnotatedString =
    AnnotatedString.Builder().apply { appendBlocks(document, page, link, code) }.toAnnotatedString()

private fun AnnotatedString.Builder.appendBlocks(parent: Node, page: URI, link: SpanStyle, code: SpanStyle) {
    val blocks = parent.children().filterNot { it is LinkReferenceDefinition || it is HtmlBlock }
    blocks.forEachIndexed { index, node ->
        if (index != 0) append("\n\n")
        appendNode(node, page, link, code)
    }
}

private fun AnnotatedString.Builder.appendNode(node: Node, page: URI, link: SpanStyle, code: SpanStyle) {
    if (generateSequence(node) { it.parent }.drop(64).firstOrNull() != null) return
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
        is Image -> inline()
        is Link -> {
            val url = releaseUrl(page, node.destination)
            if (url != null) {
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
