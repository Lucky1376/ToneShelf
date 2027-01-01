@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package org.toneshelf.connect

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable internal fun linkActive(hub: LinkHub): Boolean {
    val active by remember(hub) { hub.state.map { it.active }.distinctUntilChanged() }.collectAsState(hub.active)
    return active
}

@Composable internal fun canControlPlayer(hub: LinkHub): Boolean {
    val allowed by remember(hub) { hub.state.map { it.canControl }.distinctUntilChanged() }
        .collectAsState(hub.state.value.canControl)
    return allowed
}

private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography
private val shape=RoundedCornerShape(26.dp)

@Composable internal fun Symbol(icon: String, modifier: Modifier=Modifier.size(24.dp)) {
    val ink=LocalContentColor.current
    Canvas(modifier) {
        val u=size.minDimension/24f
        val pen=Stroke(1.9f*u,cap=StrokeCap.Round,join=StrokeJoin.Round)
        fun line(x:Int,y:Int,a:Int,b:Int) = drawLine(ink,Offset(x*u,y*u),Offset(a*u,b*u),pen.width,StrokeCap.Round)
        fun box(x:Int,y:Int,w:Int,h:Int) = drawRoundRect(ink,Offset(x*u,y*u),Size(w*u,h*u),CornerRadius(2*u),style=pen)
        fun person(cx:Float) {
            drawCircle(ink,3.3f*u,Offset(cx*u,8*u),style=pen)
            drawArc(ink,180f,180f,false,Offset((cx-6)*u,14*u),Size(12*u,11*u),style=pen)
        }
        when(icon) {
            "group" -> { person(8f); drawArc(ink,-70f,150f,false,Offset(12*u,5*u),Size(7*u,7*u),style=pen)
                drawArc(ink,-80f,80f,false,Offset(10*u,14*u),Size(12*u,11*u),style=pen) }
            "scan" -> { box(3,3,7,7);box(14,3,7,7);box(3,14,7,7);line(14,14,14,17);line(18,14,21,14);line(21,17,21,21);line(14,21,17,21) }
            "devices" -> { box(1,3,16,12);line(9,15,9,20);line(5,20,11,20)
                box(14,9,8,13);line(17,19,19,19) }
            "close" -> { line(6,6,18,18);line(6,18,18,6) }
            "play","next","previous" -> {
                val dir=if(icon=="previous") -1 else 1
                val x=if(dir==1) 0 else 24
                drawPath(Path().apply { moveTo((x+dir*6)*u,4*u);lineTo((x+dir*18)*u,12*u);lineTo((x+dir*6)*u,20*u);close() },ink)
                if(icon!="play") line(x+dir*19,5,x+dir*19,19)
            }
            "pause" -> {box(6,5,3,14);box(15,5,3,14)}
            "save" -> {line(12,3,12,16);line(7,11,12,16);line(12,16,17,11);line(4,20,20,20)}
            "check" -> {line(4,12,10,18);line(10,18,20,6)}
            "folder" -> {box(2,7,20,13);line(3,5,10,5);line(10,5,12,7)}
            "send" -> {line(4,3,22,12);line(4,21,22,12);line(4,3,7,12);line(4,21,7,12);line(7,12,15,12)}
            "back" -> {line(5,12,20,12);line(5,12,12,5);line(5,12,12,19)}
            "forward" -> {line(5,12,19,12);line(19,12,12,5);line(19,12,12,19)}
            else -> {line(4,10,4,14);line(9,4,9,20);line(14,7,14,17);line(19,5,19,19)}
        }
    }
}

@Composable internal fun DeviceFilter(hub: LinkHub, devices: Map<String, String>, selected: String?, change: (String?) -> Unit) {
    if (devices.keys.none { it.isNotBlank() }) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected == null, { change(null) }, label = { Text(hub.t("Все устройства", "All devices")) },
            leadingIcon = { Symbol("devices", Modifier.size(19.dp)) })
        devices.toSortedMap().forEach { (id, name) ->
            FilterChip(selected == id, { change(id) }, label = {
                Text(name.ifBlank { hub.t("Это устройство", "This device") }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            })
        }
    }
}

@Composable internal fun LinkButton(hub:LinkHub, modifier:Modifier=Modifier.size(42.dp), open: ()->Unit={hub.open()}) {
    val info by remember(hub) {
        hub.state.map { Triple(it.room || it.requests.isNotEmpty(), it.requests.size.takeIf { n -> n > 0 } ?: it.visitors.size, it.panel) }
            .distinctUntilChanged()
    }.collectAsState(Triple(false, 0, false))
    val label = hub.t("Слушать вместе", "Listen together")
    val source = remember(info.third) { MutableInteractionSource() }
    val hot = key(info.third) { source.highlighted() } && !info.third
    val pressed by source.collectIsPressedAsState()
    val motion = linkMotion()
    val selected = info.first
    val radius by animateDpAsState(when {
        pressed -> 10.dp
        hot || selected -> 15.dp
        else -> 24.dp
    }, if (motion) spring(.85f, 600f) else snap())
    val scale by animateFloatAsState(when { pressed -> .92f; hot -> 1.08f; else -> 1f },
        if (motion) spring(.82f, 650f) else snap())
    val ink by animateColorAsState(if (selected) colors.onPrimary else colors.onSurface, if (motion) tween(150) else snap())
    val base = if (selected) colors.primary else colors.surfaceContainerHigh
    val layer = when { pressed -> .16f; hot -> .1f; else -> 0f }
    val surface by animateColorAsState(ink.copy(alpha = layer).compositeOver(base), if (motion) tween(150) else snap())
    Box(modifier) {
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(radius)).background(surface)
            .pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = label }
            .clickable(source, indication = null, role = Role.Button, onClick = open), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides ink) {
                Symbol("group", Modifier.size(23.dp).graphicsLayer { scaleX = scale; scaleY = scale })
            }
        }
        val count = info.second
        if(count>0) Surface(Modifier.align(Alignment.TopEnd).offset(x=3.dp,y=(-2).dp),
            color=colors.tertiaryContainer,shape=CircleShape) {
            Text(count.toString(),Modifier.padding(horizontal=5.dp),style=type.labelSmall)
        }
    }
}

@Composable internal fun LinkSettingsRow(hub:LinkHub, modifier:Modifier=Modifier, open:()->Unit={hub.open(1)}) {
    val status by remember(hub) { hub.state.map { it.connected.size to it.requests.size }.distinctUntilChanged() }.collectAsState(0 to 0)
    val source=remember { MutableInteractionSource() }
    val hot=source.highlighted()
    val shape by animateDpAsState(if(hot) 12.dp else 23.dp, spring(.75f,440f))
    val tint by animateColorAsState(if(hot) colors.primaryContainer else colors.secondaryContainer)
    Surface(onClick=open,modifier=modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand), interactionSource=source,
        color=tint,contentColor=colors.onSurface,shape=RoundedCornerShape(shape)) {
        Row(Modifier.padding(15.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Symbol("devices")
            Column(Modifier.weight(1f)) {
                Text(hub.t("Мои устройства","My devices"),style=type.titleMedium)
                Text(when {
                    status.second>0 -> hub.t("Запросы на подключение · ","Connection requests · ")+status.second
                    status.first>0 -> hub.t("В сети · ","Online · ")+status.first
                    else -> hub.t("Передача музыки, статистика и пульт","Music transfers, stats and remote control")
                },style=type.bodySmall)
            }
        }
    }
}

@Composable private fun Avatar(index:Int,modifier:Modifier=Modifier.size(42.dp)) {
    val i=index.coerceIn(0,9)
    val hue=floatArrayOf(263f,21f,155f,339f,194f,49f,122f,228f,304f,8f)[i]
    Canvas(modifier.clip(CircleShape)) {
        val u=size.minDimension/50f
        val ink=Color(0xff35213f)
        val skin=listOf(0xffffc79c,0xffd68c68,0xff9f6456,0xfff8ab88,0xfff5cc9e)[i%5].let { Color(it) }
        val hair=Color.hsv((hue+45)%360,0.44f,if(i%3==0) .31f else .50f)
        fun dot(x:Float,y:Float,r:Float,c:Color) = drawCircle(c,r*u, Offset(u*x,u*y))
        drawRect(Color.hsv(hue,.31f,1f))
        if (i%2==0) { dot(13f,16f,8f,hair);dot(37f,16f,8f,hair) }
        dot(25f,22f,16f,hair)
        if(i==3 || i==7) drawRoundRect(hair,Offset(9*u,20*u),Size(32*u,24*u),CornerRadius(5*u))
        dot(25f,54f,18f,Color.hsv(hue,.63f,.58f))
        dot(25f,25f,13f,skin)
        dot(if(i%2==0)18f else 32f,11f,10f,hair)
        if(i%3==2) {dot(25f,11f,7f,hair);dot(35f,13f,6f,hair)}
        for(x in listOf(20f,30f)) {
            dot(x,25f,1.55f,ink)
            if(i%3==1) drawCircle(ink,4.25f*u,Offset(x*u,25*u),style=Stroke(1.45f*u))
        }
        drawArc(ink,25f,130f,false,Offset(21*u,27*u),Size(8*u,6*u),style=Stroke(1.6f*u,cap=StrokeCap.Round))
        if(i>=5) drawArc(Color.hsv(hue,.8f,.55f),180f,180f,false,Offset(8*u,6*u),Size(34*u,36*u),style=Stroke(u*3f))
        if(i>=5) for(x in listOf(8f,42f)) dot(x,25f,4f,Color.hsv(hue,.8f,.55f))
    }
}
@Composable private fun Group(content: @Composable ColumnScope.()->Unit) {
    Surface(Modifier.fillMaxWidth().animateContentSize(spring(.87f,520f)),shape=shape,color=colors.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}
@Composable private fun Heading(text:String, icon:String="") {
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        if(icon.isNotEmpty()) Symbol(icon)
        Text(text,style=type.titleMedium,fontWeight=FontWeight.Bold)
    }
}
@Composable private fun Note(text:String) {
    Text(text,style=type.bodyMedium,color=colors.onSurfaceVariant)
}
@Composable private fun Toggle(text: String, on: Boolean, change: (Boolean) -> Unit) {
    Toggle(on, change) { Text(text, Modifier.weight(1f), style = type.bodyLarge) }
}

@Composable private fun Toggle(on: Boolean, change: (Boolean) -> Unit, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hot = source.highlighted()
    val pressed by source.collectIsPressedAsState()
    val alpha by animateFloatAsState(when { pressed -> .14f; hot -> .08f; else -> 0f },
        if (linkMotion()) tween(150) else snap())
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
        .background(colors.primary.copy(alpha = alpha)).pointerHoverIcon(PointerIcon.Hand)
        .toggleable(on, interactionSource = source, indication = null, role = Role.Switch, onValueChange = change)
        .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        content()
        LinkSwitch(on)
    }
}

@Composable private fun Actions(content: @Composable FlowRowScope.()->Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
@Composable private fun MutableInteractionSource.highlighted(): Boolean {
    val hovered by collectIsHoveredAsState()
    val focused by collectIsFocusedAsState()
    return hovered || (focused && linkKeyboardFocus())
}

@Composable private fun Action(
    label: String, icon: String = "", primary: Boolean = false, modifier: Modifier = Modifier,
    busy: Boolean = false, onClick: () -> Unit,
) {
    val motion = linkMotion()
    val content:@Composable RowScope.()->Unit={
        if (busy || icon.isNotBlank()) {
            if (busy && motion) CircularProgressIndicator(Modifier.size(20.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
            else Symbol(if (busy) "devices" else icon, Modifier.size(20.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label,style=type.labelLarge)
    }
    val source=remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val hot=!busy && source.highlighted()
    val corner by animateDpAsState(if (pressed) 10.dp else if (hot) 16.dp else 27.dp,
        if (motion) spring(.82f, 600f) else snap())
    val scale by animateFloatAsState(if(pressed) .97f else 1f, if (motion) spring(.8f,600f) else snap())
    Button(onClick, enabled=!busy, modifier=modifier.heightIn(min=48.dp)
        .pointerHoverIcon(if (busy) PointerIcon.Default else PointerIcon.Hand)
        .graphicsLayer { scaleX=scale;scaleY=scale }, interactionSource=source,shape=RoundedCornerShape(corner),
        colors=if(primary) ButtonDefaults.buttonColors(
            disabledContainerColor = colors.primaryContainer, disabledContentColor = colors.onPrimaryContainer
        ) else ButtonDefaults.filledTonalButtonColors(),
        contentPadding=PaddingValues(horizontal=16.dp,vertical=11.dp),content=content)
}

@Composable private fun Field(label:String,value:String,limit:Int=36,change:(String)->Unit) {
    OutlinedTextField(value,{change(it.take(limit))},Modifier.fillMaxWidth(),label={Text(label)},
        singleLine=true,shape=RoundedCornerShape(17.dp))
}

@Composable private fun LinkHub.DuplicateDetails(copy: Duplicate, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(listOf(copy.track.title, copy.track.artist).filter(String::isNotBlank).joinToString(" · "), style = type.titleMedium)
        Note(t("На устройстве · ", "Existing · ") + copy.existing)
        Note(t("Новая копия · ", "New copy · ") + fileSummary(copy.track.ext, copy.track.bytes))
    }
}

@Composable internal fun LinkAlerts(hub: LinkHub) = with(hub) {
    val s by remember(hub) { state.map { if(it.panel) null else it.requests.firstOrNull() to it.duplicate }.distinctUntilChanged() }
        .collectAsState(null)
    val request=s?.first
    val copy=s?.second
    if(request!=null) {
        AlertDialog(onDismissRequest={answer(request.id,false)},icon={Symbol(if(request.room)"group" else "devices")},
            title={
                pixelplayer.desktop.ui.MenuPresence()
                Text(request.name)},text={
                Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    Text(if(request.room) t("Вход в комнату. Сверьте код с участником.","Room access. Compare codes with the participant.")
                        else t("Сверьте код на обоих устройствах.","Compare the code on both devices."))
                    Text(request.code.chunked(3).joinToString("  "),style=type.headlineLarge,color=colors.primary)
                }
            },
            confirmButton={Action(t("Код совпадает","Codes match"),"check",true) {answer(request.id,true)}},
            dismissButton={TextButton({answer(request.id,false)}) {Text(t("Отклонить","Decline"))}})
    } else if(copy!=null) {
        AlertDialog(onDismissRequest={confirmCopy(false)},title={
            pixelplayer.desktop.ui.MenuPresence()
            Text(t("Этот трек уже есть","Already in the library"))},
            text={DuplicateDetails(copy, Modifier.verticalScroll(rememberScrollState()))},
            confirmButton={Action(t("Сохранить копию","Save a copy"),"save",true) {confirmCopy(true)}},
            dismissButton={TextButton({confirmCopy(false)}) {Text(t("Отмена","Cancel"))}})
    }
}

@Composable internal fun sendableSong(hub: LinkHub): LocalAudio? {
    val song by remember(hub) { hub.state.map { it.sendableSong }.distinctUntilChanged() }
        .collectAsState(hub.state.value.sendableSong)
    return song
}

@Composable internal fun SendTrackButton(
    hub: LinkHub, song: LocalAudio, modifier: Modifier,
    buttonColors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors()
) = with(hub) {
    var choosing by remember(song.id) { mutableStateOf(false) }
    val label = t("Отправить на устройство","Send to device")
    FilledTonalIconButton({ choosing=true }, modifier.pointerHoverIcon(PointerIcon.Hand)
        .semantics { contentDescription=label }, colors=buttonColors) { Symbol("send") }
    if (choosing) SendTrackDialog(hub, song) { choosing=false }
}

@Composable internal fun SendTrackDialog(hub: LinkHub, song: LocalAudio, close: () -> Unit) = with(hub) {
    val label = t("Отправить на устройство","Send to device")
    val s by state.collectAsState()
    AlertDialog(
        onDismissRequest={ close() },
        title={
            pixelplayer.desktop.ui.MenuPresence()
             Text(label) },
        text={
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text(listOf(song.title,song.artist).filter(String::isNotBlank).joinToString(" · "),
                    style=type.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                for (peer in s.options.peers.filter { it.enabled }) key(peer.id) {
                    val online=peer.id in s.connected
                    val ready=online && peer.id in s.availableFiles
                    Surface(onClick={ close();sendTrack(peer.id,song) }, enabled=ready,
                        modifier=Modifier.fillMaxWidth().pointerHoverIcon(if(ready) PointerIcon.Hand else PointerIcon.Default),
                        shape=RoundedCornerShape(18.dp), color=if(ready) colors.primaryContainer else colors.surfaceContainerHigh) {
                        Row(Modifier.padding(14.dp), verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Symbol("devices")
                            Column(Modifier.weight(1f)) {
                                Text(peer.name,style=type.titleMedium)
                                if (!ready) Note(if(online) t("На другом устройстве включите приём и выберите папку","Enable receiving and select a folder on the other device")
                                    else t("Не в сети","Offline"))
                            }
                            if (ready) Symbol("send")
                        }
                    }
                }
            }
        },
        confirmButton={ TextButton({ close() }) { Text(t("Отмена","Cancel")) } },
        dismissButton={ TextButton({ close(); open(1) }) { Text(t("Мои устройства","My devices")) } }
    )
}

private enum class DownloadStep { Hidden, Ready, Waiting, Receiving, Saved }

private fun LinkUi.downloadStatus() = when {
    downloadKey != null -> if (progress == null) DownloadStep.Waiting else DownloadStep.Receiving
    !canDownload -> DownloadStep.Hidden
    savedKey == now.media?.key -> DownloadStep.Saved
    else -> DownloadStep.Ready
} to progress

@Composable private fun downloadProgress(fraction: Float, motion: Boolean): State<Float> {
    var target by remember { mutableFloatStateOf(0f) }
    SideEffect { target = fraction.coerceIn(0f, 1f) }
    return animateFloatAsState(target, if (motion) spring(1f, 500f, .001f) else snap(), label = "Download progress")
}

@Composable internal fun RoomDownloadButton(
    hub: LinkHub, modifier: Modifier = Modifier,
    buttonColors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors()
) = with(hub) {
    val status by remember(hub) { state.map { it.downloadStatus() }.distinctUntilChanged() }
        .collectAsState(state.value.downloadStatus())
    val (step, progress) = status
    if (step == DownloadStep.Hidden) return@with
    val motion = linkMotion()
    val busy = step == DownloadStep.Waiting || step == DownloadStep.Receiving
    val label = when {
        busy -> t("Отменить скачивание", "Cancel download")
        step == DownloadStep.Saved -> t("Сохранено. Скачать ещё раз", "Saved. Download again")
        else -> t("Скачать оригинал", "Save original")
    }
    val source = remember { MutableInteractionSource() }
    val showCancel = source.highlighted()
    FilledTonalIconButton(onClick = { if (busy) cancelTransfer() else download() }, interactionSource = source,
        modifier = modifier.pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription = label }, colors = buttonColors) {
        AnimatedContent(step, transitionSpec = {
            if (motion) (fadeIn(tween(160)) + scaleIn(spring(.78f, 600f), .72f)) togetherWith fadeOut(tween(100))
            else EnterTransition.None togetherWith ExitTransition.None
        }, label = "Room download") { stage ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val ring = Modifier.fillMaxSize().padding(2.dp)
                val tint = LocalContentColor.current
                when (stage) {
                    DownloadStep.Waiting -> {
                        if (motion) CircularWavyProgressIndicator(modifier = ring, color = tint)
                        Symbol("close", Modifier.size(16.dp))
                    }
                    DownloadStep.Receiving -> {
                        val arc by downloadProgress(progress ?: 1f, motion)
                        if (motion) CircularWavyProgressIndicator(progress = { arc }, modifier = ring, color = tint)
                        else CircularProgressIndicator(progress = { arc }, modifier = ring, color = tint, strokeWidth = 2.dp)
                        if (showCancel || LocalDensity.current.fontScale > 1f) Symbol("close", Modifier.size(16.dp))
                        else {
                            val percent = (arc * 100).roundToInt()
                            Text("$percent%", style = type.labelSmall, maxLines = 1, letterSpacing = 0.sp,
                                fontSize = if (percent == 100) 9.sp else 10.sp)
                        }
                    }
                    DownloadStep.Saved -> Symbol("check")
                    else -> Symbol("save")
                }
            }
        }
    }
}

@Composable internal fun RoomSource(hub: LinkHub, modifier: Modifier) = with(hub) {
    val source by remember(hub) {
        state.map { Triple(it.now.by, it.queue.firstOrNull()?.title ?: it.now.queue.firstOrNull(), it.room) }
            .distinctUntilChanged()
    }.collectAsState(Triple("",null,false))
    Surface(onClick={open()},modifier=modifier,shape=CircleShape,color=colors.secondaryContainer) {
        Row(Modifier.padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            Symbol(if(source.third) "group" else "devices")
            Column(Modifier.weight(1f)) {
                Text(source.first,style=type.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text(source.second?.let { t("Далее · ","Next · ")+it } ?: t("Очередь пуста","Queue is empty"),
                    style=type.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun RoomQueueRow(hub:LinkHub,entry:RoomEntry,canRemove:Boolean,modifier:Modifier=Modifier) = with(hub) {
    val source=remember { MutableInteractionSource() }
    val hot=source.highlighted()
    val tint by animateColorAsState(if(hot) colors.secondaryContainer else colors.surfaceContainerHigh)
    val corner by animateDpAsState(if(hot) 12.dp else 22.dp,spring(.7f,480f))
    Surface(modifier.fillMaxWidth().hoverable(source),shape=RoundedCornerShape(corner),color=tint,contentColor=colors.onSurface) {
        Row(Modifier.padding(horizontal=12.dp, vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Surface(color=colors.primaryContainer,shape=CircleShape) {
                Symbol(if(entry.by.isNotEmpty()) "group" else "sound",Modifier.padding(10.dp).size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(entry.title,maxLines=2,overflow=TextOverflow.Ellipsis,style=type.titleMedium)
                val details=listOf(entry.artist,entry.by.takeIf { it.isNotBlank() }?.let { t("Выбор · ","Picked by ")+it })
                    .filterNotNull().filter { it.isNotBlank() }.joinToString("  ·  ")
                if(details.isNotEmpty()) Note(details)
            }
            if(canRemove) {
                val label=t("Убрать из очереди · ","Remove from queue · ")+entry.title
                IconButton({withdraw(entry.key)},Modifier.pointerHoverIcon(PointerIcon.Hand).semantics { contentDescription=label }) { Symbol("close") }
            }
        }
    }
}

@Composable internal fun LinkPane(hub:LinkHub, modifier: Modifier, folder:()->Unit, copy:(String)->Unit,
    scan:(()->Unit)?=null, back:()->Unit=hub::hide, library:()->Unit=hub::hide) = with(hub) {
    val s by state.collectAsState()
    val prefs=s.options
    var picker by remember { mutableStateOf("") }
    val scroll=rememberScrollState()
    LaunchedEffect(s.tab,s.room,s.remote,picker,s.duplicate,s.requests,s.invite,s.folderIssue) { scroll.scrollTo(0) }
    Column(modifier.padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            val showBack=s.tab==1 || picker.isNotEmpty()
            if(showBack) IconButton({if(picker.isNotEmpty()) picker="" else back()},Modifier.pointerHoverIcon(PointerIcon.Hand)
                .semantics {contentDescription=t("Назад","Back")}) { Symbol("back") }
            Text(if(picker.isNotEmpty()) t("Выбрать трек","Choose a track") else
                if(s.tab==1) t("Мои устройства","My devices") else if(s.room) s.roomTitle.ifEmpty { t("Комната","Room") } else t("Слушать вместе","Listen together"),
                Modifier.weight(1f),maxLines=2,overflow=TextOverflow.Ellipsis,style=type.titleLarge,fontWeight=FontWeight.SemiBold)
            if (scan!=null && picker.isEmpty() && (s.tab==1 || !s.active) && s.invite==null && s.requests.isEmpty()) {
                val label=t("Сканировать QR","Scan QR")
                FilledTonalButton(onClick=scan,contentPadding=PaddingValues(horizontal=12.dp),
                    modifier=Modifier.padding(start=6.dp).semantics { contentDescription=label }) {
                    Symbol("scan", Modifier.size(20.dp))
                    Text("QR",Modifier.padding(start=6.dp))
                }
            }
            if(!showBack) IconButton(back,Modifier.pointerHoverIcon(PointerIcon.Hand)
                .semantics { contentDescription=if(s.room) t("Свернуть","Minimize") else t("Закрыть","Close") }) { Symbol("close") }
        }
        if(picker.isNotEmpty()) {
            LibraryPicker(hub,picker) {picker=""}
            return@Column
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            s.requests.forEach { request ->
                Group {
                    Heading(request.name,if(request.room)"group" else "devices")
                    Note(if(request.room) t("Вход в комнату. Сверьте код с участником.","Room access. Compare codes with the participant.")
                        else t("Сверьте код на обоих устройствах. Подтверждайте только свои устройства.","Compare codes on both devices. Only pair your own devices."))
                    Text(request.code.chunked(3).joinToString("  "),style=type.headlineLarge,color=colors.primary,fontWeight=FontWeight.Bold)
                    Actions {
                        Action(t("Код совпадает","Codes match"),"check",true) {answer(request.id,true)}
                        Action(t("Отклонить","Decline")) {answer(request.id,false)}
                    }
                }
            }
            s.duplicate?.let { dup ->
                Group {
                    Heading(t("Этот трек уже есть","Already in the library"))
                    DuplicateDetails(dup)
                    Actions {
                        Action(t("Отмена","Cancel"),primary=true) {confirmCopy(false)}
                        Action(t("Сохранить копию","Save a copy")) {confirmCopy(true)}
                    }
                }
            }
            if(s.ready) {
                s.invite?.let { invite ->
                    Group {
                        Heading(if(invite.room) t("Приглашение в комнату","Room invitation") else t("Связать устройства","Pair devices"),"scan")
                        Text(invite.address,style=type.titleLarge,color=colors.primary)
                        if (invite.room && prefs.nick.isBlank()) Note(t("Выберите никнейм ниже и подтвердите вход.","Choose a nickname below and confirm joining."))
                        if (!invite.room && !prefs.enabled) Note(t("При подключении включится связь с устройствами.","Connecting will enable device links."))
                        Actions {
                            Action(t("Подключиться","Connect"),"check",true) { connect(invite.address,invite.room) }
                            TextButton(::clearInvitation) { Text(t("Отмена","Cancel")) }
                        }
                    }
                }
                if(s.tab==1 && s.remote!=null) RemoteControls(hub,s)
                if(s.tab==0) RoomPane(hub,s,folder,copy,library)
                else DevicePane(hub,s,folder,copy,{picker=it})
            }
            Spacer(Modifier.height(15.dp))
        }
        if(!s.ready || s.loading || s.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(s.message.isNotEmpty() || s.reaction.isNotEmpty() || s.progress!=null) {
            Surface(color=colors.tertiaryContainer,shape=RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(start=14.dp,end=4.dp).semantics { liveRegion=LiveRegionMode.Polite }) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(s.reaction.ifBlank { s.message },Modifier.weight(1f).padding(vertical=10.dp),style=type.bodyMedium)
                        if(s.progress!=null) TextButton(::cancelTransfer) { Text(t("Отменить","Cancel")) }
                        else if(s.reaction.isEmpty()) IconButton({message("")}, Modifier.pointerHoverIcon(PointerIcon.Hand)
                            .semantics { contentDescription=t("Скрыть сообщение","Dismiss message") }) { Symbol("close", Modifier.size(19.dp)) }
                    }
                    s.progress?.let { fraction ->
                        val motion = linkMotion()
                        val arc by downloadProgress(fraction, motion)
                        val bar = Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 12.dp)
                        if (motion) LinearWavyProgressIndicator(progress = { arc }, modifier = bar, color = colors.onTertiaryContainer)
                        else LinearProgressIndicator(progress = { arc }, modifier = bar, color = colors.onTertiaryContainer)
                    }
                }
            }
        }
    }
}

@Composable private fun LinkProfile(hub:LinkHub,s:LinkUi) = with(hub) {
    val p=s.options
    var nick by remember { mutableStateOf(p.nick) }
    var room by remember { mutableStateOf(p.roomName) }
    Group {
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Avatar(p.avatar, Modifier.size(52.dp))
            Box(Modifier.weight(1f)) {
                Field(t("Ваш никнейм","Nickname"),nick,24) {
                    nick=it
                    configure(p.copy(nick=it))
                }
            }
        }
        for(line in 0..1) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            for(i in line*5 until line*5+5) {
                val picked=i==p.avatar
                val source = remember { MutableInteractionSource() }
                val hot = source.highlighted()
                val pressed by source.collectIsPressedAsState()
                val radius by animateDpAsState(if(pressed) 10.dp else if(picked || hot)14.dp else 30.dp,spring(.62f,450f))
                val tint by animateColorAsState(if(picked) colors.primary else if(hot) colors.secondaryContainer else colors.surfaceContainer)
                val label=t("Аватар ","Avatar ")+(i+1)
                Box(Modifier.weight(1f).heightIn(min=48.dp).clip(RoundedCornerShape(radius)).background(tint)
                    .pointerHoverIcon(PointerIcon.Hand).semantics {contentDescription=label;selected=picked}
                    .clickable(source, indication = null, role = Role.RadioButton) {configure(p.copy(avatar=i))}
                    .padding(5.dp),contentAlignment=Alignment.Center) {
                    Avatar(i,Modifier.size(38.dp))
                }
            }
        }
        Field(t("Название своей комнаты","Your room name"),room,40) {room=it;configure(p.copy(roomName=it))}
        Action(t("Создать комнату","Create room"),"group",true,onClick=::host)
    }
}

@Composable private fun Join(hub:LinkHub,s:LinkUi,room:Boolean) = with(hub) {
    var address by remember(room) { mutableStateOf("") }
    val nearby=s.nearby.filter { it.room==room && (room || it.id !in s.connected) }
    Group {
        Heading(if(room)t("Войти в комнату","Join a room") else t("Добавить устройство","Pair device"), if(room)"group" else "devices")
        if(nearby.isEmpty()) Note(t("Ищем в локальной сети. Можно вставить приглашение или адрес из VPN.",
            "Looking on your local network. You can paste an invitation or a VPN address."))
        for(n in nearby) key(n.id) {
            val source=remember { MutableInteractionSource() }
            val hot=source.highlighted()
            val radius by animateDpAsState(if(hot) 12.dp else 22.dp,spring(.72f,480f))
            val tint by animateColorAsState(if(hot) colors.primaryContainer else colors.secondaryContainer)
            Surface(onClick={connect(n.address,room)},color=tint,shape=RoundedCornerShape(radius),interactionSource=source,
                modifier=Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand)) {
                Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Symbol(if(room) "group" else "devices")
                    Column(Modifier.weight(1f)) {
                        Text(n.name,style=type.titleMedium)
                        Text(n.address,style=type.bodySmall)
                    }
                    Symbol("forward",Modifier.size(20.dp))
                }
            }
        }
        Field(t("Приглашение или IP и порт","Invitation or IP and port"),address,120) {address=it}
        Actions {
            Action(t("Подключиться","Connect"),primary=true) {
                if(address.isBlank() || address.startsWith("toneshelf://") &&
                    !address.startsWith(if(room)"toneshelf://room/" else "toneshelf://pair/"))
                    message(t("Проверьте адрес и тип приглашения.","Check the address and invitation type."))
                else connect(address,room)
            }
        }
    }
}

@Composable private fun Invitation(hub:LinkHub,s:LinkUi,room:Boolean,copy:(String)->Unit) = with(hub) {
    var selected by remember(s.addresses) { mutableStateOf(s.addresses.firstOrNull().orEmpty()) }
    var qr by remember {mutableStateOf(!room)}
    Group {
        Heading(t("Приглашение","Invitation"),"devices")
        if(selected.isBlank()) Note(t("Ожидаем подключения к локальной сети…","Waiting for a local network…"))
        else {
            if(s.addresses.size>1) Actions {
                s.addresses.forEach { a -> FilterChip(selected==a,{selected=a},{Text(a.substringBefore(':'))}) }
            }
            val link=(if(room)"toneshelf://room/" else "toneshelf://pair/")+selected
            SelectionContainer { Text(selected,style=type.titleMedium,color=colors.primary) }
            Actions {
                Action(t("Копировать","Copy")) {copy(link);message(t("Приглашение скопировано","Invitation copied"))}
                Action(if(qr)t("Скрыть QR","Hide QR") else t("Показать QR","Show QR")) {qr=!qr}
            }
            if(qr) {
                val matrix=remember(link) { QRCodeWriter().encode(link,BarcodeFormat.QR_CODE,1,1) }
                val desc=t("QR приглашения","Invitation QR")
                Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                    Canvas(Modifier.size(184.dp).background(Color.White,RoundedCornerShape(16.dp))
                        .semantics {contentDescription=desc}) {
                        val u=kotlin.math.floor(size.minDimension/matrix.width)
                        val pad=(size.minDimension-matrix.width*u)/2f
                        for(y in 0 until matrix.height) for(x in 0 until matrix.width) if(matrix[x,y])
                            drawRect(Color.Black,Offset(pad+x*u,pad+y*u),Size(u,u))
                    }
                }
            }
            Note(t("Сверяйте код подтверждения с человеком на другом устройстве.","Compare the confirmation code with the person on the other device."))
        }
    }
}

@Composable private fun Folder(hub:LinkHub,s:LinkUi,folder:()->Unit) = with(hub) {
    Group {
        Heading(t("Папка для приёма","Receiving folder"),"folder")
        Note(s.options.folderLabel.ifEmpty {t("Без папки нельзя получать и скачивать музыку.","Choose a folder to receive or save music.")})
        Actions {
            Action(t("Выбрать папку","Select folder"),onClick=folder)
            if(s.options.folder.isNotEmpty()) TextButton({hub.folder("","")}) {Text(t("Отключить","Disable"))}
        }
    }
}

@Composable private fun RoomPane(hub:LinkHub,s:LinkUi,folder:()->Unit,copy:(String)->Unit,library:()->Unit) = with(hub) {
    val p=s.options
    if(!s.room) {
        if(s.remote!=null || s.watching.isNotEmpty()) {
            Note(t("Завершите управление в настройках «Мои устройства».","Stop remote control in My devices settings."))
        } else {
            LinkProfile(hub,s)
            Join(hub,s,true)
        }
    } else {
        Group {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                Text(t("Участники · ","People · ")+(s.visitors.size+1),Modifier.weight(1f),style=type.titleMedium,fontWeight=FontWeight.Bold)
                var confirmEnd by remember { mutableStateOf(false) }
                TextButton({ if(s.hosting && s.visitors.isNotEmpty()) confirmEnd=true else leave() }) {
                    Text(if(s.hosting)t("Завершить","End room") else t("Выйти","Leave"),color=colors.error)
                }
                if(confirmEnd) AlertDialog(
                    onDismissRequest={confirmEnd=false},title={
                        pixelplayer.desktop.ui.MenuPresence()
                        Text(t("Завершить комнату?","End room?"))},
                    text={Text(t("Гости отключатся. Чтобы продолжить слушать вместе, просто сверните панель.",
                        "Everyone will disconnect. To keep listening together, just close the panel."))},
                    confirmButton={TextButton({ confirmEnd=false; leave() }) {Text(t("Завершить","End room"),color=colors.error)}},
                    dismissButton={TextButton({confirmEnd=false}) {Text(t("Отмена","Cancel"))}}
                )
            }
            val host = if (s.hosting) p.nick else s.hostName
            if (host.isNotBlank()) Note(t("Ведущий · ", "Host · ") + host)
            when {
                s.downloadKey != null && s.progress != null -> Row(Modifier.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoomDownloadButton(hub, Modifier.size(44.dp))
                    if (LocalDensity.current.fontScale > 1f) {
                        Note(t("Скачивание", "Downloading") + " · ${(s.progress * 100).roundToInt()}%")
                    } else Note(t("Скачивание оригинала", "Downloading original"))
                }
                s.downloadKey != null && s.duplicate == null ->
                    Action(t("Отменить скачивание", "Cancel download"), "close", onClick = ::cancelTransfer)
                s.duplicate != null -> Unit
                s.canDownload && (p.folder.isBlank() || s.folderIssue) ->
                    Action(t("Выбрать папку для скачивания", "Choose download folder"), "folder", true, onClick = folder)
                s.canDownload && s.savedKey == s.now.media?.key ->
                    Action(t("Скачать ещё раз", "Download again"), "check", onClick = ::download)
                s.canDownload -> Action(t("Скачать оригинал", "Save original"), "save", true, onClick = ::download)
            }
            if(s.hosting && s.visitors.isEmpty()) Note(t("Ждём друзей. Отправьте им приглашение.","Waiting for friends. Share your invitation."))
            s.visitors.forEach { v ->
                var expanded by remember(v.id) { mutableStateOf(false) }
                val source=remember(v.id) { MutableInteractionSource() }
                val tint by animateColorAsState(if(expanded || source.highlighted()) colors.secondaryContainer else Color.Transparent)
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(tint)
                    .then(if(s.hosting) Modifier.pointerHoverIcon(PointerIcon.Hand)
                        .clickable(source, indication = null, role = Role.Button) { expanded=!expanded } else Modifier)
                    .padding(6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Avatar(v.avatar)
                    Column(Modifier.weight(1f)) {
                        Text(v.name,style=type.titleMedium)
                        if(s.hosting) Text(if(v.permitted)t("Может ставить музыку","Can add tracks") else t("Слушатель","Listener"),style=type.bodySmall)
                    }
                    if(s.hosting) Text(if(expanded) "−" else "•••",color=colors.primary)
                }
                AnimatedVisibility(expanded && s.hosting) {
                    Column {
                        Toggle(t("Разрешить ставить музыку","Allow adding tracks"),v.permitted) {permission(v.id,it)}
                        Actions {
                            TextButton({removeGuest(v.id,false)}) { Text(t("Отключить","Remove")) }
                            TextButton({removeGuest(v.id,true)}) { Text(t("Запретить вход","Block"),color=colors.error) }
                        }
                    }
                }
            }
            if(!s.hosting) {
                if(s.allowed) {
                    Note(t("Нажмите на трек в своей медиатеке. Если уже играет музыка, трек встанет в очередь.",
                        "Pick a track in your library. If music is playing, your track will join the queue."))
                    Action(t("Открыть медиатеку","Open library"),"sound",true,onClick=library)
                }
                else Note(t("Ведущий управляет выбором музыки.","The host picks the music."))
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                LinkHub.reactions.forEach { r -> IconButton({ react(r) },Modifier.weight(1f,false).pointerHoverIcon(PointerIcon.Hand)) { Text(r,style=type.titleLarge) } }
            }
        }
        if(s.hosting) {
            Invitation(hub,s,true,copy)
            Group {
                Heading(t("Настройки комнаты","Room settings"))
                Toggle(t("Показывать комнату в сети","Show room on the network"),p.visible) {configure(p.copy(visible=it))}
                Toggle(t("Разрешить скачивать мои треки","Allow saving my tracks"),p.downloads) {configure(p.copy(downloads=it))}
                Toggle(t("Сохранять историю комнаты","Save room history"),p.showHistory) {configure(p.copy(showHistory=it))}
                Note(t("Доступны только локальные файлы. Делитесь только своей музыкой или с разрешения автора.",
                    "Local files only. Share your own music or music you have permission to share."))
            }
        } else Folder(hub,s,folder)
    }
    if(s.history.isNotEmpty()) Group {
        var expanded by remember {mutableStateOf(false)}
        TextButton({expanded=!expanded}) { Text(t("Что играло · ","Room history · ")+s.history.size,style=type.titleMedium) }
        if(expanded) {
            for(row in s.history) {
                Text(listOf(row.title,row.artist).filter(String::isNotBlank).joinToString(" · "),style=type.bodyLarge)
                Note(row.by+" · "+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(row.at)))
            }
            TextButton(::clearHistory) { Text(t("Очистить историю комнат","Clear room history")) }
        }
    }
}

@Composable private fun DevicePane(hub:LinkHub,s:LinkUi,folder:()->Unit,copy:(String)->Unit,picker:(String)->Unit) = with(hub) {
    val p=s.options
    var name by remember { mutableStateOf(p.name) }
    Group {
        Toggle(t("Связь с моими устройствами","Link my devices"),p.enabled) {configure(p.copy(enabled=it))}
        if(p.enabled) {
            Field(t("Имя этого устройства","This device name"),name,32) { name=it;configure(p.copy(name=it)) }
            Note(t("Подтверждайте только свои устройства. Гости комнаты не получают доступ к вашей истории.",
                "Pair only your own devices. Room guests cannot see your listening history."))
            Action(if(s.addressing)t("Завершить поиск","Stop pairing") else t("Добавить устройство","Pair device"),"devices",!s.addressing) {
                addressing(!s.addressing)
            }
        } else Note(t("Обменивайтесь музыкой, объединяйте статистику и управляйте плеером в одной сети.",
            "Transfer music, sync your listening history and control playback over your local network."))
    }
    if(!p.enabled) return@with
    if(s.addressing) {
        Join(hub,s,false)
        Invitation(hub,s,false,copy)
    }
    for(device in p.peers.sortedByDescending { it.id in s.connected }) key(device.id) {
        val online=device.id in s.connected
        var remove by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf(false) }
        Group {
            Toggle(device.enabled, { change(device.copy(enabled = it)) }) {
                Surface(shape=CircleShape,color=if(online)colors.primaryContainer else colors.surfaceVariant) {
                    Symbol("devices",Modifier.padding(12.dp).size(24.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(device.name,style=type.titleLarge)
                    Note(if(online) t("В сети","Online") else if(!device.enabled)t("Отключено","Disabled") else t("Не в сети","Offline"))
                }
            }
            if(device.lastSync>0) Note(t("Обмен · ","Last sync · ")+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(device.lastSync)))
            if(device.enabled && !online) Action(t("Подключиться","Reconnect")) {connect(device.address,false,device.id)}
            if(online) {
                if(device.id in s.watching) Action(t("Завершить управление","End remote control")) {stopRemote(device.id)}
                if(device.id in s.availableRemote && !s.room && s.remote!=device.id) {
                    Actions {
                        Action(t("Управлять","Control"),"play",true) {watch(device.id,false)}
                        Action(t("Слушать на обоих","Listen on both"), "devices") {watch(device.id,true)}
                    }
                }
                s.sendableSong?.let { song ->
                    Note(t("Сейчас · ","Current · ")+song.title)
                    Action(t("Отправить на устройство","Send to device"),"send",true) {sendTrack(device.id,song)}
                }
                Action(if (s.sendableSong == null) t("Выбрать трек","Choose a track") else t("Выбрать другой трек","Choose another track"),"send") {picker(device.id)}
                if(device.id !in s.availableFiles) Note(t("На втором устройстве нужно разрешить приём и выбрать папку.",
                    "Enable receiving and choose a folder on the other device."))
            }
            if(device.enabled) {
                Toggle(t("Синхронизация статистики","Sync statistics"),device.stats) {change(device.copy(stats=it))}
                if(device.stats && online) Action(t("Синхронизировать сейчас","Sync now")) {sync(device.id)}
                Toggle(t("Закрепления на главной","Home pins"),device.pins) {change(device.copy(pins=it))}
                if (device.pins) Note(t("Закрепи трек, альбом или плейлист. На другом устройстве отметка появится на главной, если запись есть и там.",
                    "Pin a track, album or playlist. It appears on the other device’s Home if that item is in its library."))
            Toggle(t("Принимать треки","Receive files"),device.files) {change(device.copy(files=it))}
                Toggle(t("Разрешить управление плеером","Allow player control"),device.remote) {change(device.copy(remote=it))}
            }
            TextButton({expanded=!expanded}) { Text(t("О подключении","About this connection")) }
            if(expanded) {
                Note(device.address)
                if(!remove) TextButton({remove=true}) { Text(t("Забыть устройство","Forget device"),color=colors.error) }
                else Actions {
                    Action(t("Отмена","Cancel")) {remove=false}
                    Action(t("Забыть","Forget")) { forget(device.id) }
                }
            }
        }
    }
    Folder(hub,s,folder)
    if(p.peers.isNotEmpty()) Note(t("История объединяется только для одинаковых локальных файлов. Итоги на разных устройствах могут отличаться.",
        "History only syncs for identical local files. Totals can vary between devices."))
}

@Composable private fun LibraryPicker(hub:LinkHub,target:String,close:()->Unit) = with(hub) {
    var query by remember {mutableStateOf("")}
    Field(t("Трек или исполнитель","Track or artist"),query,120) {query=it}
    val songs by produceState<List<LocalAudio>?>(null,query) {
        value=withContext(Dispatchers.IO) {
            platform.localTracks().filter { (it.title.contains(query,true) || it.artist.contains(query,true)) && it.available() }
        }
    }
    val tracks=songs
    when {
        tracks==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        tracks.isEmpty() -> Note(t("Локальные треки не найдены","No local tracks found"))
        else -> androidx.compose.foundation.lazy.LazyColumn(verticalArrangement=Arrangement.spacedBy(4.dp)) {
            items(tracks.size) { i ->
                val song=tracks[i]
                Surface(onClick={
                    sendTrack(target,song)
                    close()
                },modifier=Modifier.fillMaxWidth(),color=colors.surfaceContainerHigh,shape=RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Symbol("sound")
                        Column(Modifier.weight(1f)) {
                            Text(song.title,style=type.titleMedium)
                            Note(listOf(song.artist,song.file.extension.uppercase()).filter(String::isNotBlank).joinToString(" · "))
                        }
                        Symbol("send")
                    }
                }
            }
        }
    }
}

@Composable private fun RemoteControls(hub:LinkHub,s:LinkUi) = with(hub) {
    val id=s.remote ?: return@with
    Group {
        Heading(t("Плеер · ","Player · ")+s.options.peers.firstOrNull { it.id==id }?.name.orEmpty(),"devices")
        var pending by remember(id) { mutableStateOf<Float?>(null) }
        val label=t("Громкость плеера","Player volume")
        Text(label,style=type.labelMedium)
        Slider(pending ?: s.now.volume,{pending=it},Modifier.semantics {contentDescription=label},
            onValueChangeFinished={pending?.let {command("volume",(100*it).toLong())};pending=null})
        if(s.mirror) {
            val local=t("Моя громкость","My volume")
            Text(local,style=type.labelMedium)
            Slider(s.outputVolume,::volume,Modifier.semantics {contentDescription=local})
        }
        BoxWithConstraints(Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
            val count = if (s.now.media == null) 2 else 3
            val wide = maxWidth >= 200.dp * (count * LocalDensity.current.fontScale.coerceAtLeast(1f))
            val cell = if (wide) Modifier.width((maxWidth - 13.dp * (count - 1)) / count) else Modifier.fillMaxWidth()
            Actions {
                Action(if (s.mirror) t("Только пульт", "Remote only") else t("Слушать на обоих", "Listen on both"),
                    "devices", modifier = cell) { watch(id, !s.mirror) }
                if (s.now.media != null) Action(when {
                    s.handoff == null -> t("Продолжить здесь", "Continue here")
                    s.receiving -> t("Получаем трек…", "Receiving track…")
                    else -> t("Проверяем трек…", "Checking track…")
                }, "play", true, cell, busy = s.handoff != null, onClick = ::takeOver)
                Action(t("Слушать отдельно", "Listen separately"), "close", modifier = cell, onClick = ::detach)
            }
        }
    }
}
