package org.toneshelf.connect

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import pixelplayer.desktop.ui.PixelTheme
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlin.io.path.createTempDirectory
import org.toneshelf.library.*
import kotlin.test.*
import kotlinx.coroutines.*
import pixelplayer.desktop.ui.presentLink
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.Track

class LinkHubTest {
    private class Deck : LinkDeck {
        var url=""
        var time=DeckTime(0,false)
        val seeks = mutableListOf<Long>()
        override fun open(url:String,ms:Long,play:Boolean,duration:Long) { this.url=url;time=DeckTime(ms,play) }
        override fun sample()=time
        override fun seek(ms:Long) { seeks+=ms; time=time.copy(position=ms) }
        override fun play(on:Boolean) { time=time.copy(playing=on) }
        override fun volume(value:Float) {}
        val rates=mutableListOf<Float>()
        override fun rate(value:Float) { rates+=value }
        override fun stop() { time=DeckTime(0,false);url="" }
        override fun close()=stop()
    }

    private class Node(override val name:String, override val ru:Boolean = false) : LinkPlatform {
        override val root=createTempDirectory("toneshelf-link-").toFile()
        var pins = emptyList<HomePin>()
        override fun homePins() = pins
        override fun mergePins(entries: List<HomePin>) { pins = pins.mergePins(entries) }
        var folderBytes: Long? = null
        override fun existingSize(folder:String, device:String, song:Media) = folderBytes
        val player=Deck()
        var beforeWrite: (suspend () -> Unit)? = null
        var beforeLookup: (() -> Unit)? = null
        val files=mutableListOf<LocalAudio>()
        var playing=Sample(null,0,false)
        val rows=mutableListOf<LocalListen>()
        val hub=LinkHub(this)
        fun track(title:String,seed:Int):LocalAudio {
            val f=File(root,title+".wav").apply { writeBytes(ByteArray(310845) { (it+seed).toByte() }) }
            return LocalAudio(f.path,f,title,"artist","",90000).also { files+=it }
        }
        override fun identity()=desktopIdentity(root)
        override fun snapshot()=playing
        override fun localTracks(): List<LocalAudio> {
            beforeLookup?.invoke()
            return files.toList()
        }
        override fun command(name:String,value:Long) {
            when(name) {
                "seek" -> playing=playing.copy(position=value)
                "play","pause" -> playing=playing.copy(playing=name=="play")
                "advanceAndPlay" -> playing=Sample(files.single { it.title==playing.queue.first() },0,true)
            }
        }
        override fun startHere(track:LocalAudio,position:Long) { playing=Sample(track,position,true) }
        var lastNotice = ""
        override fun feedback(message:String) { lastNotice=message }
        override fun deck()=player
        override suspend fun details(local:LocalAudio,media:Media)=media.copy(lines=listOf(Line(200,"test lyric")))
        override suspend fun history()=rows.toList()
        override fun updated() {}
        override fun checkFolder(folder:String,size:Long)=folder==root.path
        override suspend fun save(folder:String,device:String,song:Media,write:suspend (OutputStream)->Unit):LocalAudio {
            beforeWrite?.invoke()
            val f=File(root,device).apply { mkdirs() }.resolve(song.filename)
            assertFalse(f.exists())
            f.outputStream().use { write(it) }
            return LocalAudio(f.path,f,song.title,song.artist,song.album,song.duration).also { files+=it }
        }
        val state get()=hub.state.value
        suspend fun until(f: (LinkUi)->Boolean) {
            repeat(180) { if(f(state))return;delay(55) }
            fail(name+" timed out "+state.toString().take(1400))
        }
        suspend fun ready() {
            hub.open()
            until { it.ready && it.addresses.isNotEmpty() }
            hub.configure(state.options.copy(nick=name,enabled=true))
        }
        suspend fun link(host:Node,room:Boolean) {
            if(!room) host.hub.addressing(true)
            hub.connect("127.0.0.1:"+host.state.addresses.first().substringAfter(':'),room)
            until { it.requests.size==1 };host.until { it.requests.isNotEmpty() }
            val request=state.requests.single()
            val other=host.state.requests.single { it.name==name }
            assertEquals(other.code,request.code)
            assertTrue(state.connected.isEmpty())
            hub.answer(request.id,true)
            host.hub.answer(other.id,true)
            until { if(room) it.host!=null else it.connected.isNotEmpty() }
        }
        suspend fun control(source:Node) {
            source.ready();ready();link(source,false)
            source.until { it.connected.isNotEmpty() }
            source.hub.change(source.state.options.peers.single().copy(remote=true))
            until { it.availableRemote.isNotEmpty() }
            hub.watch(state.connected.single(),false)
            until { it.now.media!=null }
        }
        fun done() { hub.close() }
    }

    @Test fun roomUsesPlayerWithoutChangingPersonalTrack() {
        val personal = PlayerState(current=Track("local.wav","mine"))
        val shared = Media("guest", "room song", "artist", duration=60000, lines=listOf(Line(200,"word",listOf(Word(200, "word")))))
        val host = LinkUi(LinkOptions("PC"),hosting=true,hasOverride=true,now=Playback(shared,8000,true))
        for (link in listOf(host, host.copy(hosting=false,hasOverride=false,host="phone"))) {
            val shown = personal.presentLink(link)
            assertEquals("room song",shown.current?.title)
            assertEquals("word",shown.lyrics.single().words.single().text)
            assertEquals(8000L,shown.audio.positionMs)
            assertEquals(shown.current?.path,shown.audio.source)
            assertTrue(shown.audio.playing)
        }
        assertSame(personal,personal.presentLink(host.copy(hasOverride=false)))
        assertEquals("mine",personal.current?.title)
    }

    @Test fun personalPauseAndWithdrawalLeaveHostPlaying() = runBlocking(Dispatchers.Main) {
        val h=Node("Host");val g=Node("Guest")
        try {
            h.ready();g.ready()
            h.playing=Sample(h.track("Current", 1),1000,true)
            h.hub.host()
            h.until { it.hosting }
            g.link(h,true)
            h.hub.permission(h.state.visitors.single().id,true)
            g.until { it.allowed && it.now.playing }
            g.hub.togglePlayback()
            h.playing=h.playing.copy(position=6000)
            g.until { it.now.position>=6000 }
            assertFalse(g.player.time.playing)
            assertTrue(h.playing.playing)
            g.hub.togglePlayback()
            assertTrue(g.player.time.playing)
            assertTrue(g.player.time.position>=6000)
            g.hub.offer(g.track("One", 2))
            g.hub.offer(g.track("Two", 3))
            g.until { it.ownQueue.size==2 }
            assertEquals(listOf("One","Two"),h.state.queue.map { it.title })
            g.hub.withdraw(g.state.ownQueue.first())
            h.until { it.queue.singleOrNull()?.title=="Two" }
            assertEquals("Current",h.state.now.media?.title)
            assertTrue(h.hub.hostNext())
            assertEquals("Two",h.state.now.media?.title)
            assertTrue(h.hub.hostNext())
            assertFalse(h.playing.playing)
            h.track("Personal next",4)
            h.playing=h.playing.copy(playing=true,queue=listOf("Personal next"))
            h.until { it.now.playing && it.now.queue.isNotEmpty() }
            g.hub.offer(g.files.first())
            h.until { it.queue.isNotEmpty() }
            assertTrue(h.hub.hostNext())
            h.until { it.hasOverride && it.now.queue==listOf("Personal next") }
            assertFalse(h.playing.playing)
            assertEquals("Current",h.playing.track?.title)
            assertTrue(h.hub.hostNext())
            h.until { it.now.media?.title=="Personal next" && it.now.playing }
            assertEquals(0L,h.playing.position)
        } finally { g.done();h.done() }
    }

    @Test fun roomQueuesAndRangeRelay() = runBlocking(Dispatchers.Main) {
        val h=Node("Host");val a=Node("Guest A");val b=Node("Guest B")
        try {
            h.ready();a.ready();b.ready()
            h.hub.host()
            h.until { it.hosting }
            a.link(h,true);b.link(h,true)
            val one=a.track("one",7);val two=b.track("two",4)
            assertTrue(a.state.options.peers.isEmpty())
            a.hub.offer(one)
            assertTrue(h.state.queue.isEmpty())
            h.state.visitors.forEach { h.hub.permission(it.id,true) }
            a.until { it.allowed };b.until { it.allowed }
            a.hub.offer(one);b.hub.offer(two)
            h.until { it.queue.size==1 && it.now.media!=null }
            val first=h.state.now.media!!.title
            val other=if(first=="one") two else one
            val source=if(first=="one") one else two
            assertEquals(other.title,h.state.queue.single().title)
            assertEquals(other.artist,h.state.queue.single().artist)
            assertTrue(h.state.takesPlayback)
            a.until { it.queue==h.state.queue }
            assertFalse(a.state.panel)
            b.until { it.now.media?.title==first && b.player.url.isNotBlank() }
            assertEquals("test lyric",b.state.now.media!!.lines.first().text)
            val media = b.state.now.media!!
            val author = if (first == "one") a else b
            val listener = if (author === a) b else a
            assertEquals(source, author.hub.ownTrack(media))
            assertNull(listener.hub.ownTrack(media))
            assertNull(h.hub.ownTrack(media))
            assertNull(author.hub.ownTrack(media.copy(key = "unknown")))
            assertFalse(author.state.canControl)
            assertTrue(h.state.canControl)
            assertFalse(b.state.now.download)
            withContext(Dispatchers.IO) {
                val http=URI(b.player.url).toURL().openConnection() as HttpURLConnection
                http.setRequestProperty("Range","bytes=230000-295000")
                http.readTimeout=10000
                assertEquals(206,http.responseCode)
                assertContentEquals(source.file.readBytes().copyOfRange(230000,295001),http.inputStream.use { it.readBytes() })
                http.disconnect()
            }
            assertTrue(h.hub.hostNext())
            a.until { it.now.media?.title==other.title }
            h.hub.leave()
            a.until { !it.room }
            delay(300)
            assertEquals("Room closed", a.state.message)
            assertTrue(a.files.size==1)
        } finally { a.done();b.done();h.done() }
    }

    @Test fun pinChangesRequireConsentAtBothEndsAndDoNotSendFiles() = runBlocking(Dispatchers.Main) {
        val pc = Node("computer")
        val phone = Node("mobile")
        val key = homeKey("album", "Лето", "Тест")
        try {
            pc.ready(); phone.ready(); phone.link(pc, false)
            pc.until { it.connected.isNotEmpty() }
            pc.pins = pc.pins.togglePin("album", key)
            pc.hub.change(pc.state.options.peers.single().copy(pins = true))
            delay(950)
            assertTrue(phone.pins.isEmpty())
            phone.hub.change(phone.state.options.peers.single().copy(pins = true))
            phone.until { phone.pins.isPinned(key) }
            phone.pins = phone.pins.togglePin("album", key)
            pc.until { !pc.pins.isPinned(key) }
            phone.hub.change(phone.state.options.peers.single().copy(pins = false))
            pc.pins = pc.pins.togglePin("album", key)
            delay(950)
            assertFalse(phone.pins.isPinned(key))
            assertTrue(phone.files.isEmpty() && pc.files.isEmpty())
        } finally {
            pc.done(); phone.done()
        }
    }

    @Test fun personalTransferMatchingSyncAndControl() = runBlocking(Dispatchers.Main) {
        val h=Node("Computer");val a=Node("Phone")
        try {
            val one=h.track("A",1);val two=h.track("B",2)
            a.track("B",2)
            h.rows+=LocalListen(one.id,1234567L,50000,true)
            h.rows+=LocalListen(two.id,1234568L,50000,true)
            h.playing=Sample(one,2500,true)
            h.ready();a.ready();a.link(h,false)
            h.until { it.connected.isNotEmpty() }
            val phone=h.state.connected.single()
            val pc=a.state.connected.single()
            assertFalse(phone in h.state.availableFiles)
            h.hub.change(h.state.options.peers.single().copy(stats=true,remote=true))
            a.hub.folder(a.root.path,"Music")
            a.hub.change(a.state.options.peers.single().copy(files=true,stats=true))
            a.until { importedListens(a.root).size==1 }
            assertEquals("B.wav",File(importedListens(a.root).single().track).name)
            a.hub.watch(pc,false)
            a.until { it.now.media?.title=="A" }
            assertEquals("",a.player.url)
            a.hub.command("seek",15000)
            h.until { h.playing.position==15000L }
            a.hub.detach()
            h.hub.sendTrack(phone,two)
            h.until { it.duplicate!=null }
            h.hub.confirmCopy(false)
            assertEquals(1,a.files.size)
            h.hub.hide()
            h.hub.sendTrack(phone,one)
            a.until { a.files.size==2 && !it.receiving }
            assertContentEquals(one.file.readBytes(),a.files.last().file.readBytes())
            h.until { it.message=="Delivered to Phone" }
            assertEquals("Delivered to Phone",h.lastNotice)
            a.hub.sync(pc)
            a.until { importedListens(a.root).size==2 && !it.syncing }
            a.hub.sync(pc)
            a.until { !it.syncing }
            assertEquals(2,importedListens(a.root).size)
            a.hub.forget(pc)
            h.until { it.connected.isEmpty() }
        } finally { a.done();h.done() }
    }

    @Test fun hostDownloadRequiresPermissionAndAnExistingFolder() = runBlocking(Dispatchers.Main) {
        val host=Node("Host")
        val guest=Node("Guest")
        try {
            host.ready();guest.ready()
            val song=host.track("First",42)
            host.playing=Sample(song,7500,true)
            host.hub.host()
            host.until { it.hosting }
            guest.link(host,true)
            guest.until { it.now.media?.title=="First" }
            assertTrue(host.hub.blockService())
            assertTrue(guest.hub.blockService())
            assertTrue(guest.hub.blockPersonal())
            assertFalse(guest.state.now.download)
            guest.hub.download()
            assertTrue(guest.files.isEmpty())
            host.hub.configure(host.state.options.copy(downloads=true))
            guest.until { it.now.download }
            guest.hub.download()
            assertTrue(guest.state.message.contains("folder"))
            assertNull(guest.state.savedKey)
            guest.hub.folder(guest.root.resolve("missing").path,"Deleted")
            guest.hub.hide()
            guest.hub.download()
            guest.until { it.panel && it.folderIssue && it.downloadKey==null }
            assertTrue(guest.files.isEmpty())
            guest.hub.folder(guest.root.path,"Music")
            guest.hub.download()
            guest.until { guest.files.size==1 && !it.receiving }
            val saved=guest.files.single().file
            assertFalse(guest.state.folderIssue)
            assertEquals(guest.state.now.media!!.key, guest.state.savedKey)
            assertEquals("Host",saved.parentFile.name)
            assertContentEquals(song.file.readBytes(),saved.readBytes())
            host.hub.configure(host.state.options.copy(downloads=false))
            guest.until { !it.now.download }
            guest.hub.leave()
            assertFalse(guest.hub.blockService())
        } finally { host.done();guest.done() }
    }

    @Test fun cancellingDuplicateLookupAllowsImmediateRetryWithoutFolderWarning() = runBlocking(Dispatchers.Main) {
        val host=Node("PC")
        val guest=Node("Phone")
        val started=CompletableDeferred<Unit>()
        val release=java.util.concurrent.CountDownLatch(1)
        try {
            host.playing=Sample(host.track("Original",9),500,true)
            host.ready();guest.ready()
            host.hub.configure(host.state.options.copy(downloads=true))
            guest.hub.folder(guest.root.path,"Inbox")
            host.hub.host();host.until { it.hosting }
            guest.link(host,true);guest.until { it.now.download }
            guest.beforeLookup={
                started.complete(Unit)
                check(release.await(8,java.util.concurrent.TimeUnit.SECONDS))
            }
            guest.hub.download()
            withTimeout(8000) { started.await() }
            guest.lastNotice=""
            guest.hub.cancelTransfer()
            assertNull(guest.state.downloadKey)
            assertEquals("",guest.lastNotice)
            guest.beforeLookup=null
            guest.hub.download()
            assertFalse(guest.state.message.contains("cancelled"))
            assertEquals(guest.state.now.media!!.key,guest.state.downloadKey)
            release.countDown()
            guest.until { it.savedKey!=null && !it.receiving }
            assertFalse(guest.state.folderIssue || guest.state.panel)
            guest.hub.download()
            guest.until { it.duplicate!=null }
            assertEquals("WAV · 303.6 KiB", guest.state.duplicate!!.existing)
            guest.hub.confirmCopy(false)
            assertEquals(guest.state.now.media!!.key,guest.state.savedKey)
            assertNull(guest.state.downloadKey)
            assertEquals(1,guest.files.size)
        } finally { release.countDown();guest.done();host.done() }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    @Test fun roomCancelWhileWritingAndFolderOnlyDuplicates() = runBlocking(Dispatchers.Main) {
        val source = Node("PC")
        val guest = Node("Phone", ru = true)
        val writing = CompletableDeferred<Unit>()
        try {
            source.playing = Sample(source.track("Retry", 8), 500, true)
            source.ready(); guest.ready()
            source.hub.configure(source.state.options.copy(downloads = true))
            guest.hub.folder(guest.root.path, "Inbox")
            source.hub.host(); source.until { it.hosting }
            guest.link(source, true); guest.until { it.now.download }
            guest.beforeWrite = { writing.complete(Unit); awaitCancellation() }
            guest.hub.download()
            withTimeout(8000) { writing.await() }
            val scene = ImageComposeScene(360, 740, Density(1f, 1.6f), coroutineContext = Dispatchers.Main) {
                PixelTheme(false, 252f) { LinkPane(guest.hub, Modifier.fillMaxSize(), {}, {}) }
            }
            try {
                scene.render(System.nanoTime()).close()
                val percentages = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                    .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                    .map { it.text }.filter { it.endsWith("%") }
                assertEquals(listOf("Скачивание · 0%"), percentages)
            } finally { scene.close() }
            guest.lastNotice = ""
            guest.hub.cancelTransfer()
            guest.until { !it.receiving }
            assertEquals("", guest.lastNotice)
            assertNull(guest.state.downloadKey)
            assertNull(guest.state.progress)
            guest.beforeWrite = null
            guest.folderBytes = 25_983_859L
            guest.hub.download()
            guest.until { it.duplicate != null }
            assertEquals("WAV · 24,8 МиБ", guest.state.duplicate!!.existing)
            guest.hub.confirmCopy(false)
            guest.folderBytes = -1
            guest.hub.download()
            guest.until { it.duplicate != null }
            assertFalse(guest.state.duplicate!!.existing.contains("-1"))
            guest.hub.confirmCopy(false)
            assertTrue(guest.files.isEmpty())
        } finally { guest.done(); source.done() }
    }

    @Test fun interruptedAndDuplicateWritesKeepOriginals(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) = runBlocking {
        val media=Media("file","Example","A",bytes=4,ext="wav")
        val one=pixelplayer.desktop.ui.saveSharedFile(dir.toString(),"My phone",media) { it.write(byteArrayOf(1,2,3,4)) }
        assertFails {
            pixelplayer.desktop.ui.saveSharedFile(dir.toString(),"My phone",media) { it.write(5);error("interrupted") }
        }
        assertEquals(1,one.file.parentFile.listFiles()!!.size)
        val copy=pixelplayer.desktop.ui.saveSharedFile(dir.toString(),"My phone",media) { it.write(byteArrayOf(5,6,7,8)) }
        assertNotEquals(one.file,copy.file)
        assertContentEquals(byteArrayOf(1,2,3,4),one.file.readBytes())
        assertContentEquals(byteArrayOf(5,6,7,8),copy.file.readBytes())
    }

    @Test fun handoffUsesExistingTrackAndClearsCheckAfterPlaybackStarts() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val listener=Node("Phone")
        try {
            source.playing=Sample(source.track("One",5),42000,false)
            val local=listener.track("Local copy",5)
            listener.control(source)
            listener.hub.takeOver()
            assertNotNull(listener.state.handoff)
            listener.until { it.remote==null }
            source.until { it.watching.isEmpty() }
            assertEquals(Sample(local,42000,true),listener.playing)
            assertEquals("",listener.state.message)
            assertNull(listener.state.handoff)
            assertEquals(1,listener.files.size)
        } finally {source.done();listener.done()}
    }

    @Test fun leavingRemoteDuringHandoffKeepsPersonalQueueAndClearsCheck() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val listener=Node("Phone")
        val started=CompletableDeferred<Unit>()
        val release=java.util.concurrent.CountDownLatch(1)
        try {
            source.playing=Sample(source.track("One",5),19000,true)
            listener.track("One",5)
            val personal=Sample(listener.track("My track",3),5100,false)
            listener.playing=personal
            listener.control(source)
            listener.beforeLookup={
                started.complete(Unit)
                check(release.await(8,java.util.concurrent.TimeUnit.SECONDS))
            }
            listener.hub.takeOver()
            withTimeout(8000) { started.await() }
            val request=assertNotNull(listener.state.handoff)
            listener.hub.takeOver()
            assertSame(request,listener.state.handoff)
            listener.hub.detach()
            release.countDown()
            source.until { it.watching.isEmpty() }
            assertEquals("",listener.state.message)
            assertNull(listener.state.handoff)
            assertEquals(personal,listener.playing)
            assertTrue(source.playing.playing)
        } finally {release.countDown();source.done();listener.done()}
    }

    @Test fun handoffAfterMissingFolderCanRetryWithoutAnExtraCopy() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val listener=Node("Phone")
        try {
            val song=source.track("One",5)
            source.playing=Sample(song,16000,false)
            listener.control(source)
            listener.hub.takeOver()
            listener.until { it.handoff==null && it.message.contains("folder") }
            assertNotNull(listener.state.remote)
            assertTrue(listener.files.isEmpty())
            listener.hub.folder(listener.root.path,"Inbox")
            listener.hub.change(listener.state.options.peers.single().copy(files=true))
            source.until { it.availableFiles.isNotEmpty() }
            listener.hub.takeOver()
            listener.until { it.remote==null && !it.receiving }
            source.until { it.watching.isEmpty() }
            assertNull(listener.state.handoff)
            assertEquals(16000L,listener.playing.position)
            assertContentEquals(song.file.readBytes(),listener.files.single().file.readBytes())
        } finally {source.done();listener.done()}
    }

    @Test fun changedOrUnavailableSourceCancelsHandoffWithoutLeavingRemoteMode() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val listener=Node("Phone")
        val started=CompletableDeferred<Unit>()
        val release=java.util.concurrent.CountDownLatch(1)
        try {
            source.playing=Sample(source.track("One",5),15000,false)
            val next=source.track("Two",7)
            listener.track("One",5)
            listener.control(source)
            listener.beforeLookup={
                started.complete(Unit)
                check(release.await(8,java.util.concurrent.TimeUnit.SECONDS))
            }
            listener.hub.takeOver()
            withTimeout(8000) { started.await() }
            source.playing=Sample(next,3000,false)
            listener.until { it.now.media?.title=="Two" && it.handoff==null }
            release.countDown()
            assertTrue(next.file.delete())
            listener.hub.takeOver()
            listener.until { it.handoff==null && it.message.startsWith("File unavailable") }
            assertNotNull(listener.state.remote)
            assertFalse(listener.playing.playing)
            assertEquals(1,listener.files.size)
        } finally {release.countDown();source.done();listener.done()}
    }

    @Test fun remoteLossReleasesBothPlayers() = runBlocking(Dispatchers.Main) {
        val source=Node("Computer")
        val phone=Node("Phone")
        try {
            source.playing=Sample(source.track("Demo",3),4567,true)
            source.ready();phone.ready();phone.link(source,false)
            source.until { it.connected.isNotEmpty() }
            source.hub.change(source.state.options.peers.single().copy(remote=true))
            phone.until { it.availableRemote.isNotEmpty() }
            phone.hub.watch(phone.state.connected.single(),true)
            phone.until { it.now.media!=null && phone.player.url.isNotEmpty() }
            source.hub.forget(source.state.connected.single())
            phone.until { it.connected.isEmpty() }
            assertNull(phone.state.remote)
            assertFalse(phone.hub.active)
            assertEquals("",phone.player.url)
        } finally {source.done();phone.done()}
    }

    @Test fun pairedDeviceCanJoinButDoesNotCarryControlOrFilePermissionsIntoARoom() = runBlocking(Dispatchers.Main) {
        val host=Node("Desktop")
        val mobile=Node("Mobile")
        try {
            host.ready();mobile.ready();mobile.link(host,false)
            host.until { it.connected.isNotEmpty() }
            host.hub.folder(host.root.path,"Inbox")
            host.hub.change(host.state.options.peers.single().copy(remote=true,files=true))
            mobile.until { it.availableRemote.isNotEmpty() && it.availableFiles.isNotEmpty() }
            host.hub.host()
            host.until { it.hosting }
            mobile.link(host,true)
            mobile.until { it.host!=null && it.connected.isEmpty() }
            assertTrue(mobile.state.availableRemote.isEmpty())
            assertTrue(mobile.state.availableFiles.isEmpty())
            assertFalse(mobile.state.allowed)
            assertEquals(1,mobile.state.options.peers.size)
        } finally { mobile.done();host.done() }
    }

    @Test fun historyCommitIsAtomicAndContentMatched() {
        val device=Node("Phone")
        try {
            val sameSize=device.track("Different",10)
            val file=device.track("Shared",20)
            val hash=file.sha()
            val origin="desktop".digest()
            val at=System.currentTimeMillis()-100000
            val id=listOf(origin,hash,at,50000,false).joinToString("|").digest()
            val event=ListenEvent(id,origin,"Desktop",hash,at,50000,true)
            val sync=LinkHistory(device).begin()
            sync.accept("me",sameSize.file.length(),listOf(event,event,event.copy(start=at+1)))
            sync.commit { false }
            assertTrue(importedListens(device.root).isEmpty())
            sync.commit { true }
            sync.commit { true }
            assertEquals(file.id,importedListens(device.root).single().track)
            assertTrue(verifiedListen(file.file,hash))
            file.file.writeText("a different recording")
            assertFalse(verifiedListen(file.file,hash))
        } finally { device.done() }
    }

    @Test fun pausedNetworkDecoderCanResume() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val listener=Node("Other")
        try {
            source.playing=Sample(source.track("Waiting",12),2222,false)
            source.ready();listener.ready();source.hub.host()
            source.until { it.hosting }
            listener.link(source,true)
            listener.until { listener.player.url.isNotBlank() }
            listener.player.time=DeckTime(2222,false,buffering=true)
            source.playing=source.playing.copy(playing=true)
            listener.until { it.now.playing }
            assertTrue(listener.player.time.playing)
        } finally {source.done(); listener.done()}
    }

    @Test fun revokingDownloadsCancelsPendingConfirmation() = runBlocking(Dispatchers.Main) {
        val source=Node("PC")
        val phone=Node("Phone")
        try {
            source.playing=Sample(source.track("Duplicate",12),2222,true)
            phone.track("Duplicate",12)
            source.ready();phone.ready()
            phone.hub.folder(phone.root.path,"Inbox")
            source.hub.configure(source.state.options.copy(downloads=true))
            source.hub.host()
            source.until { it.hosting }
            phone.link(source,true)
            phone.until { it.now.download }
            phone.hub.download()
            phone.until { it.duplicate!=null }
            source.hub.configure(source.state.options.copy(downloads=false))
            phone.until { !it.now.download }
            assertNull(phone.state.duplicate)
            source.hub.configure(source.state.options.copy(downloads=true))
            phone.until { it.now.download }
            phone.hub.download()
            phone.until { it.duplicate!=null }
        } finally {source.done();phone.done()}
    }

    @Test fun networkDriftDoesNotSeekButHostScrubDoes() = runBlocking(Dispatchers.Main) {
        val source=Node("Desktop")
        val listener=Node("Phone")
        try {
            source.playing=Sample(source.track("Long",37),7000,true)
            source.ready();listener.ready();source.hub.host()
            source.until { it.hosting }
            listener.link(source,true)
            listener.until { listener.player.url.isNotBlank() }
            val started=System.nanoTime()
            repeat(36) {
                val pos=7000+(System.nanoTime()-started)/1_000_000L
                source.playing=source.playing.copy(position=pos)
                listener.player.time=DeckTime(pos-1250,true)
                delay(110)
            }
            assertTrue(listener.player.seeks.isEmpty(), "Audio was interrupted: "+listener.player.seeks)
            assertTrue(listener.player.rates.any { it>1f })
            assertTrue(listener.player.rates.all { it in .985f..1.015f })
            source.playing=source.playing.copy(position=45000)
            listener.until { listener.player.seeks.any { it in 45000L..46000L } }
            delay(700)
            assertEquals(1,listener.player.seeks.size)
        } finally { listener.done();source.done() }
    }

    @Test fun acceptedDownloadSurvivesEndOfPlayback() = runBlocking(Dispatchers.Main) {
        val h=Node("Desktop");val a=Node("Phone")
        val release=CompletableDeferred<Unit>()
        try {
            val f=h.track("End",55)
            h.playing=Sample(f,80000,true)
            h.ready();a.ready()
            h.hub.configure(h.state.options.copy(downloads=true))
            a.hub.folder(a.root.path,"Inbox")
            h.hub.host();h.until { it.hosting }
            a.link(h,true);a.until { it.now.download }
            a.beforeWrite={release.await()}
            a.hub.download()
            a.until { it.receiving }
            h.playing=Sample(null,0,false)
            a.until { it.now.media==null }
            release.complete(Unit)
            a.until { !it.receiving }
            assertEquals(1,a.files.size,a.state.message)
            assertContentEquals(f.file.readBytes(),a.files.single().file.readBytes())
        } finally { release.complete(Unit);a.done();h.done() }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    @Test fun compactProfileExposesQrAndAllAvatarsWithMouseFeedback() = runBlocking(Dispatchers.Main) {
        val n=Node("Phone")
        var scans=0
        val scene=ImageComposeScene(330,690,Density(1f,1.25f),coroutineContext=Dispatchers.Main) {
            PixelTheme(true,252f) { LinkPane(n.hub,Modifier.fillMaxSize(),{},{},scan={ scans++ }) }
        }
        try {
            n.until { it.ready }
            var time=System.nanoTime()
            suspend fun frame(): ByteArray {
                repeat(9) { yield(); time+=60_000_000L; scene.render(time).close() }
                return scene.render(time).use { it.encodeToData()!!.use { data -> data.bytes } }
            }
            fun target(label:String) = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled=true) }
                .single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label)==true }
                .boundsInWindow.center
            suspend fun click(label:String) {
                val point=target(label)
                scene.sendPointerEvent(PointerEventType.Press,point,button=PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release,point,button=PointerButton.Primary)
                frame()
            }
            val initial=frame()
            val avatars=(1..10).map { target("Avatar $it") }
            assertEquals(10,avatars.distinct().size)
            assertTrue(avatars.all { it.x in 1f..329f && it.y in 1f..689f })
            scene.sendPointerEvent(PointerEventType.Move,avatars.last())
            assertFalse(initial.contentEquals(frame()))
            click("Avatar 10")
            assertEquals(9,n.state.options.avatar)
            click("Scan QR")
            assertEquals(1,scans)
        } finally { scene.close(); n.done() }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Suppress("DEPRECATION", "DEPRECATION_ERROR")
    @Test fun roomIconLosesHoverAfterMouseClickAndExit() = runBlocking(Dispatchers.Main) {
        val n = Node("Desk")
        var clicks = 0
        val scene = ImageComposeScene(120, 80, Density(1f), coroutineContext = Dispatchers.Main) {
            PixelTheme(true, 252f) { LinkButton(n.hub) { clicks++ } }
        }
        try {
            n.until { it.ready }
            var stamp = System.nanoTime()
            suspend fun pixels(): ByteArray {
                repeat(12) {
                    yield()
                    stamp += 50_000_000L
                    scene.render(stamp).close()
                }
                return scene.render(stamp).use { it.encodeToData()!!.use { data -> data.bytes } }
            }
            val idle = pixels()
            val center = androidx.compose.ui.geometry.Offset(20f,20f)
            scene.sendPointerEvent(PointerEventType.Move, center)
            assertFalse(idle.contentEquals(pixels()))
            scene.sendPointerEvent(PointerEventType.Press, center, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, center, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Exit, androidx.compose.ui.geometry.Offset(125f, 20f))
            assertContentEquals(idle, pixels())
            assertEquals(1, clicks)
        } finally { scene.close(); n.done() }
    }

    @Test fun sharedArtworkKeepsDetailAndFitsTheWireBudget() {
        fun encode(size: Int, noisy: Boolean): Int {
            val src = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val r = java.util.Random(721)
            for (x in 0 until size) for (y in 0 until size) {
                src.setRGB(x, y, if (noisy) r.nextInt() else ((x * 255 / size) shl 16) or (y * 255 / size))
            }
            val buffer = java.io.ByteArrayOutputStream()
            javax.imageio.ImageIO.write(src, "png", buffer)
            val cover = pixelplayer.desktop.ui.linkCover(buffer.toByteArray())
            assertTrue(cover.length in 1..MAX_COVER_CHARS)
            val received = javax.imageio.ImageIO.read(java.util.Base64.getDecoder().decode(cover).inputStream())
            assertEquals(received.width, received.height)
            return received.width
        }
        assertEquals(1536, encode(1536, false))
        assertEquals(180, encode(180, false))
        assertTrue(encode(1024, true) in 512..1024)
        assertTrue(pixelplayer.desktop.ui.linkCover(byteArrayOf(1,2,3)).isEmpty())
    }

    @Test fun playerCanSendOnlyTheVisibleLocalTrackToPairedDevices() {
        val audio = LocalAudio("1", File("one.wav"), "one", "artist", "", 12000)
        val phone = PeerSettings("one","Phone","192.168.1.12:42157")
        val opts = LinkOptions("PC", enabled=true, peers=listOf(phone))
        val s = LinkUi(opts, local=audio)
        assertSame(audio,s.sendableSong)
        assertSame(audio,s.copy(hosting=true).sendableSong)
        assertNull(s.copy(options=opts.copy(enabled=false)).sendableSong)
        assertNull(s.copy(options=opts.copy(peers=listOf(phone.copy(enabled=false)))).sendableSong)
        assertNull(s.copy(localService=true).sendableSong)
        assertNull(s.copy(host="guest").sendableSong)
        assertNull(s.copy(hasOverride=true).sendableSong)
        assertNull(s.copy(remote="paired").sendableSong)
    }

    @Test fun disabledDeviceSettingsDoNotOpenTheNetwork() = runBlocking(Dispatchers.Main) {
        val n=Node("PC")
        try {
            n.hub.open(1)
            n.until { it.ready }
            assertFalse(n.state.options.enabled)
            n.hub.configure(n.state.options.copy(enabled=true))
            n.until { it.addresses.isNotEmpty() }
            n.hub.configure(n.state.options.copy(enabled=false))
            assertTrue(n.state.addresses.isEmpty())
            assertFalse(n.state.addressing)
            n.hub.open(0)
            n.until { it.addresses.isNotEmpty() }
            n.hub.open(1)
            assertTrue(n.state.addresses.isEmpty())
        } finally { n.done() }
    }

    @Test fun devicesVisibleWithoutStartingASecondSearch() = runBlocking(Dispatchers.Main) {
        val h=Node("PC");val a=Node("Android")
        try {
            h.ready();a.ready()
            h.hub.open(1);a.hub.open(1)
            assertTrue(h.state.addressing)
            a.hub.connect("toneshelf://pair/127.0.0.1:"+h.state.addresses.first().substringAfter(':'),false)
            a.until { it.requests.size==1 };h.until { it.requests.size==1 }
            assertEquals(h.state.requests.single().code,a.state.requests.single().code)
            h.hub.answer(h.state.requests.single().id,true)
            a.hub.answer(a.state.requests.single().id,true)
            a.until { it.connected.size==1 };h.until { it.connected.size==1 }
            assertFalse(h.state.addressing)
            h.hub.hide()
            assertFalse(h.state.addressing)
            h.hub.open(1)
            assertFalse(h.state.addressing)
            h.hub.addressing(true)
            assertTrue(h.state.addressing)
        } finally { a.done();h.done() }
    }

    @Test fun compensatesWithoutSeekingOnJitterOrBuffering() {
        val player=Deck()
        val clock=RoomClock()
        clock.reset(player,0)
        repeat(300) { i ->
            val t=3000L+i*500L
            val offset=when(i) { in 0..79 -> 440; in 80..159 -> -920; 160 -> 7100; else -> if(i%2==0) 105 else -100 }
            clock.follow(player,DeckTime(t-offset,true,buffering=i in 33..43),Playback(position=t,playing=true),false,t)
        }
        assertTrue(player.seeks.isEmpty())
        assertTrue(player.rates.any { it<1f })
        assertTrue(player.rates.any { it>1f })
        assertEquals(1f,player.rates.last())
        repeat(12) {
            clock.follow(player,DeckTime(151000,false),Playback(position=153000,playing=false),false,154000L+it*500L)
        }
        assertEquals(listOf(153000L),player.seeks)
    }

    @Test fun untrustedInput() {
        for(value in listOf("127.1:5000","https://website","8.8.8.8:8080","192.168.1.1:80","256.0.0.0:1234","1.2.3.4:99999")) {
            assertFails { lanEndpoint(value) }
        }
        assertEquals(4040,lanEndpoint("toneshelf://pair/100.100.10.8:4040").port)
        assertEquals(LAN_PORT,lanEndpoint("192.168.10.20").port)
        assertEquals(Invitation(false,"192.168.10.20:42157"),invitation("toneshelf://pair/192.168.10.20:42157"))
        assertEquals(Invitation(true,"100.100.10.8:4040"),invitation("toneshelf://room/100.100.10.8:4040"))
        listOf("room/192.168.1.1", "room/8.8.8.8:9000", "pair/192.168.1.1:5132?x", "room/toneshelf://pair/192.168.1.1:5132",
            "device/192.168.1.1:5132", "room/192.168.1.1:5132#x").forEach { assertNull(invitation("toneshelf://"+it)) }
        assertFalse(safeName("../bad/../x").contains('/'))
        assertEquals("ToneShelf",safeName("NUL"))
    }
}
