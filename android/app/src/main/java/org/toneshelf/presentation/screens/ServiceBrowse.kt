@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.toneshelf.presentation.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.toneshelf.R

@Composable
internal fun ServiceSearch(
    query: String, hint: Int, onInput: (String) -> Unit, onSubmit: () -> Unit,
    choices: @Composable (searching: Boolean) -> Unit,
) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TextField(
            value = query, onValueChange = { onInput(it.take(200)) },
            modifier = Modifier.fillMaxWidth(), placeholder = { Text(stringResource(hint), maxLines = 1) },
            singleLine = true, shape = CircleShape,
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = colors.surfaceContainerHighest, unfocusedContainerColor = colors.surfaceContainerHigh,
            ),
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = colors.primary) },
            trailingIcon = if (query.isBlank()) null else ({
                FilledTonalIconButton(onClick = { onInput(""); focus.clearFocus() }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_clear_search_query), Modifier.size(19.dp))
                }
            }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit(); focus.clearFocus() }),
        )
        AnimatedContent(query.isNotBlank(), label = "Browse or search", transitionSpec = {
            (fadeIn(tween(190)) + slideInVertically { it / 5 }) togetherWith fadeOut(tween(120))
        }) { searching -> choices(searching) }
    }
    Spacer(Modifier.height(6.dp))
}

internal data class ServiceChoice<out T>(val value: T, val label: Int, val icon: ImageVector)

@Composable
internal fun <T> ServiceChoices(
    choices: List<ServiceChoice<T>>, selected: T, compact: Boolean = false, onSelect: (T) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in choices.chunked(if (compact) 3 else choices.size)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (choice in row) {
                    val active = choice.value == selected
                    val source = remember { MutableInteractionSource() }
                    val down by source.collectIsPressedAsState()
                    val scale by animateFloatAsState(if (down) .92f else 1f,
                        spring(dampingRatio = .56f, stiffness = 520f), label = "Section press")
                    val corner by animateDpAsState(if (down) 12.dp else if (active) 28.dp else 18.dp,
                        spring(dampingRatio = .65f), label = "Section shape")
                    val background by animateColorAsState(if (active) colors.primaryContainer else colors.surfaceContainerHigh)
                    val ink by animateColorAsState(if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)
                    val zoom by animateFloatAsState(if (active) 1.16f else 1f,
                        spring(dampingRatio = .45f, stiffness = 420f), label = "Section icon")
                    Surface(
                        selected = active, onClick = {
                            focus.clearFocus()
                            if (!active) {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(choice.value)
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleX = scale; scaleY = scale },
                        shape = RoundedCornerShape(corner), color = background, contentColor = ink, interactionSource = source,
                    ) {
                        Column(Modifier.padding(horizontal = 3.dp, vertical = if (compact) 5.dp else 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                            Icon(choice.icon, null, Modifier.size(if (compact) 18.dp else 22.dp).graphicsLayer {
                                scaleX = zoom; scaleY = zoom
                            }, tint = if (active) colors.primary else ink)
                            Text(stringResource(choice.label), style = MaterialTheme.typography.labelLarge,
                                maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 13.sp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ServiceResults(
    page: Any, state: LazyListState, bottom: Dp, loading: Boolean, refreshing: Boolean,
    returning: Boolean = false, content: LazyListScope.() -> Unit,
) {
    AnimatedVisibility(refreshing && !loading) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    Box(Modifier.fillMaxSize()) {
        if (loading) {
            ContainedLoadingIndicator(Modifier.align(Alignment.TopCenter).padding(top = 34.dp))
        } else key(page) {
            val progress = remember { Animatable(0f) }
            LaunchedEffect(progress) { progress.animateTo(1f, spring(dampingRatio = .84f, stiffness = 410f)) }
            LazyColumn(
                state = state, modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = progress.value.coerceIn(0f, 1f)
                    translationX = (1f - progress.value) * (if (returning) -22.dp else 22.dp).toPx()
                },
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom, top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
            )
        }
    }
}

@Composable
internal fun ServiceMore(loading: Boolean, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    FilledTonalButton(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), shapes = ButtonDefaults.shapes(),
        enabled = !loading, onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            onClick()
        },
    ) {
        if (loading) LoadingIndicator(Modifier.size(24.dp)) else Icon(Icons.Rounded.ExpandMore, null)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.yandex_music_load_more))
    }
}

internal fun LazyListScope.serviceFooter(
    error: Int?, busy: Boolean, empty: Boolean, hasMore: Boolean, query: String?,
    onRetry: () -> Unit, onMore: () -> Unit,
) {
    if (error == null && hasMore) {
        item("more") { ServiceMore(busy, onMore) }
    } else if (error != null || (!busy && empty)) item("status") {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
            color = if (error == null) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.errorContainer) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(when {
                    error != null -> Icons.Rounded.CloudOff
                    query != null -> Icons.Rounded.SearchOff
                    else -> Icons.Rounded.LibraryMusic
                }, null, Modifier.size(32.dp))
                Text(when {
                    error != null -> stringResource(error)
                    query != null -> stringResource(R.string.search_no_results_for_query, query)
                    else -> stringResource(R.string.yandex_music_empty)
                }, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                if (error != null) FilledTonalButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.yandex_music_retry))
                }
            }
        }
    }
}
