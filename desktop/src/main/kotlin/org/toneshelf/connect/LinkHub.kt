package org.toneshelf.connect

import java.io.*
import java.net.*
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import javax.net.ssl.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

internal class LinkHub(val platform: LinkPlatform) : Closeable {
    private val errorHandler = CoroutineExceptionHandler { _, _ ->
        message(t("Не удалось выполнить действие. Проверьте подключение и доступ к файлу.",
            "Could not complete the action. Check the connection and file access."))
    }
    private val main = Dispatchers.Main.immediate
    private val scope = CoroutineScope(SupervisorJob() + main + errorHandler)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val settings = File(platform.root,"options.json")
    private val historyFile = File(platform.root,"room-history.json")
    private val defaults = LinkOptions(platform.name.label())
    private val mutable = MutableStateFlow(LinkUi(defaults))
    val state = mutable.asStateFlow()
    private val ui get() = mutable.value
    private val options get() = ui.options
    private var identity: Identity? = null
    private var server: SSLServerSocket? = null
    private var discovery: Discovery? = null
    private val startup = Mutex()
    private val admission = Semaphore(16)
    private val peers = ConcurrentHashMap<String,Peer>()
    private val requests = mutableMapOf<String,CompletableDeferred<Boolean>>()
    private val blocked = mutableSetOf<String>()
    private val previousGuests = mutableSetOf<String>()
    private val reconnectAt = mutableMapOf<String,Long>()
    private val stats = LinkHistory(platform)
    private val pinPeers = mutableSetOf<String>()
    private val sentPins = mutableMapOf<String, List<org.toneshelf.library.HomePin>>()
    private val writeLock = Mutex()
    private val syncing = mutableSetOf<String>()
    private val syncAt = mutableMapOf<String, Long>()
    private var ticker: Job? = null
    private var lastAddresses = 0L
    private var selected: LocalAudio? = null
    private var published: Media? = null
    private var detailsJob: Job? = null
    private var lastLyrics: List<Line> = emptyList()
    private val bridge by lazy { StreamBridge(scope) }
    private var bridgeUsed = false
    private var deck: LinkDeck? = null
    private var feedKey: String? = null
    private val clock = RoomClock()
    private var openedAt = 0L
    private var seekTarget: Long? = null
    private var seekUntil = 0L
    private var lastPlayedKey: String? = null
    private val offerLock = Mutex()
    private var roomSource: GuestTrack? = null
    private var afterGuests: String? = null
    private var personalId: String? = null
    private var personalPlaying = false
    private var lastPosition = 0L
    private var hostRetry: Peer? = null
    private val guests = mutableListOf<GuestTrack>()
    private data class GuestTrack(val peer: Peer, val media: Media)
    private val transferGrants = ConcurrentHashMap<String, Pair<Peer, LocalAudio>>()
    private val receiving = ConcurrentHashMap<String, Media>()
    private val awaiting = mutableMapOf<String,Media>()
    private var transfer: Job? = null
    private var reactionJob: Job? = null

    fun t(ru: String, en: String) = if (platform.ru) ru else en
    private inline fun edit(transform: (LinkUi) -> LinkUi) { mutable.update(transform) }
    fun message(text: String) { edit { it.copy(message=text) } }
    fun notice(text: String) {
        message(text)
        if (!ui.panel) platform.feedback(text)
    }
    val serviceNotice get() = when {
        ui.room -> t("Музыкальные сервисы недоступны, пока вы в комнате.",
            "Music services are unavailable while you’re in a room.")
        ui.remote != null || ui.watching.isNotEmpty() -> t("Музыкальные сервисы недоступны, пока работает пульт.",
            "Music services are unavailable while remote control is active.")
        else -> t("Музыкальные сервисы недоступны, пока идёт обмен с устройством.",
            "Music services are unavailable during device transfer.")
    }
    val active get() = ui.active
    val takesPlayback get() = ui.takesPlayback
    fun blockService(): Boolean {
        if (!active) return false
        notice(serviceNotice)
        return true
    }
    fun blockPersonal(): Boolean {
        if (!takesPlayback) return false
        notice(when {
            ui.host != null -> t("Чтобы слушать свою музыку, выйдите из комнаты.", "Leave the room to play your own music.")
            ui.hasOverride -> t("Сначала пропустите трек гостя.", "Skip the guest track first.")
            else -> t("Выберите «Слушать отдельно», чтобы включить свою музыку.", "Choose “Listen separately” to start your own music.")
        })
        return true
    }
    private val loaded = scope.launch(disk) {
        val prefs = runCatching { settings.readLink(defaults) }.getOrElse { defaults }
        val past = runCatching { historyFile.readLink(emptyList<Played>()) }.getOrDefault(emptyList())
        withContext(main) {
            edit { it.copy(options=prefs,ready=true,history=past,addressing=it.panel && it.tab==1 && prefs.enabled && prefs.peers.none { p -> p.enabled }) }
            if (prefs.enabled) start()
        }
    }

    private val networkNeeded get() = options.enabled || ui.room || (ui.panel && ui.tab == 0) ||
        hostRetry != null || ui.requests.any { it.room }

    fun open(tab: Int = if (ui.remote != null) 1 else 0, invite: Invitation? = null) {
        edit { it.copy(panel=true,tab=tab,message="",invite=invite,addressing=tab==1 && it.options.enabled && it.options.peers.none { p -> p.enabled }) }
        scope.launch {
            loaded.join()
            if (networkNeeded) start() else if (server != null) shutdownNetwork()
        }
    }
    fun hide() {
        edit { it.copy(panel=false,addressing=false,invite=null) }
        if (!networkNeeded) shutdownNetwork()
    }
    fun openInvitation(invite: Invitation) = open(if (invite.room) 0 else 1, invite)
    fun clearInvitation() = edit { it.copy(invite=null) }
    fun addressing(on: Boolean) { edit { it.copy(addressing=on) }; if (on) start() }
    fun configure(value: LinkOptions) {
        if (!ui.ready) return
        val old = options
        val next = value.copy(name=value.name.label(32).ifBlank { defaults.name },nick=value.nick.label(24),
            avatar=value.avatar.coerceIn(0,9),roomName=value.roomName.label(40))
        edit { it.copy(options=next,addressing=next.enabled && (it.addressing || !old.enabled && it.panel && it.tab==1 && next.peers.none { p -> p.enabled })) }
        scope.launch(disk) { settings.writeLink(next) }
        if (!next.enabled && old.enabled) {
            detach()
            peers.values.filterNot { it.room }.forEach { it.close() }
            if (!networkNeeded) shutdownNetwork()
        } else if (next.enabled && !old.enabled) start()
        if (ui.hosting && (old.showHistory != next.showHistory || old.roomName != next.roomName)) roster()
        if (!next.downloads && old.downloads) {
            transferGrants.entries.removeIf { it.value.first.room }
            peers.values.filter { it.room }.forEach { p ->
                awaiting.remove(p.id)?.let { p.send(Packet("cancelFile",key=it.key)) }
            }
        }
        if (next.folder != old.folder) {
            cancelHandoff()
            receiving.forEach { (id,song) -> peers[id]?.send(Packet("failed",key=song.key)) }
            receiving.clear()
            edit { it.copy(duplicate=null,downloadKey=null,savedKey=null) }
            transfer?.cancel()
            peers.values.filterNot { it.room }.forEach(::sendRights)
        }
    }
    fun folder(value: String, label: String) {
        configure(options.copy(folder=value,folderLabel=label))
        edit { it.copy(folderIssue=false,message="") }
    }
    private fun saved(id: String) = options.peers.firstOrNull { it.id==id }
    private fun access(p: Peer) = saved(p.id)?.takeIf { !p.room && options.enabled && it.enabled && peers[p.id]===p && p.admitted }
    fun change(device: PeerSettings) {
        configure(options.copy(peers=options.peers.map { if(it.id==device.id) device else it }))
        peers[device.id]?.takeUnless { it.room }?.let { p ->
            if (!device.enabled) { p.close(); return }
            if (!device.remote) stopWatching(p)
            if (!device.stats) { p.syncJob?.cancel(); finishSync(p,false) }
            sendRights(p)
            if(device.stats) sync(p.id)
        }
    }
    fun forget(id: String) {
        configure(options.copy(peers=options.peers.filterNot { it.id==id }))
        peers[id]?.takeUnless { it.room }?.close()
        if (ui.remote == id) detach()
    }
    private fun sendRights(p: Peer) {
        val policy = access(p) ?: return
        p.send(Packet("rights",flag=policy.remote,number=if(policy.files && options.folder.isNotEmpty()) 1 else 0,
            text=if(policy.stats) "sync" else "",pinSync=policy.pins))
        sentPins.remove(p.id)
    }

    private fun start() = scope.launch {
        runCatching { ensureNetwork() }.onFailure {
            message(t("Не удалось открыть локальную сеть. Проверьте разрешение и повторите.",
                "Could not open the local network. Check permission and retry."))
        }
    }
    private suspend fun ensureNetwork() = startup.withLock {
        if (server != null || !networkNeeded) return@withLock
        val keys = identity ?: withContext(Dispatchers.IO) { Identity(platform.identity()) }.also { identity=it }
        val listener = withContext(Dispatchers.IO) { keys.listen() }
        if (!networkNeeded) {
            listener.close()
            return@withLock
        }
        lastAddresses = 0L
        server=listener
        scope.launch(Dispatchers.IO) {
            while (isActive && !listener.isClosed) {
                val socket = try { listener.accept() as SSLSocket } catch (_: IOException) { break }
                if (!socket.inetAddress.isLan() || !admission.tryAcquire()) { socket.close(); continue }
                scope.launch(Dispatchers.IO) {
                    try { socket.use { handshake(it,keys,null,null,listener.localPort) } }
                    catch (_: Exception) { } finally { admission.release() }
                }
            }
        }
        runCatching { platform.multicast(true) }
        discovery = withContext(Dispatchers.IO) {
            runCatching {
                Discovery(scope,listener.localPort,keys.id,{
                    when {
                        ui.hosting && options.visible -> roomTitle() to true
                        options.enabled && (ui.addressing || options.peers.any { it.enabled }) -> options.name to false
                        else -> null
                    }
                }) { nearby -> scope.launch {
                    if (server===listener) {
                        edit { it.copy(nearby=(it.nearby.filterNot { n -> n.id==nearby.id } + nearby).takeLast(40)) }
                        if (!nearby.room) autoConnect(nearby)
                    }
                } }
            }.getOrNull()
        }
        if (server !== listener) { discovery?.close(); return@withLock }
        ticker = scope.launch {
            while (isActive) {
                tick()
                delay(if (ui.active) 260L else 900L)
            }
        }
    }
    private fun autoConnect(n: Nearby) {
        val cfg=saved(n.id) ?: return
        if (!options.enabled || !cfg.enabled || peers.containsKey(n.id) || ui.room ||
            identity!!.id > n.id || System.currentTimeMillis() < (reconnectAt[n.id] ?: 0L)) return
        reconnectAt[n.id]=System.currentTimeMillis()+12_000
        connect(n.address,false,n.id)
    }
    fun connect(address: String, room: Boolean, pin: String? = null) {
        if (!ui.ready || (pin == null && ui.loading)) return
        if (room && (ui.room || ui.remote != null || ui.watching.isNotEmpty()))
            return notice(t("Сначала выйдите из комнаты или завершите управление.", "Leave the room or stop remote control first."))
        if (runCatching { lanEndpoint(address) }.isFailure || address.startsWith("toneshelf://") && invitation(address)?.room != room)
            return message(t("Проверьте локальный IP, порт и тип приглашения.", "Check the local IP, port and invitation type."))
        if (!room && !options.enabled) configure(options.copy(enabled=true))
        if (room && options.nick.isBlank()) return message(t("Введите никнейм","Choose a nickname"))
        if (pin==null) edit { it.copy(loading=true,message="",invite=null) }
        scope.launch(Dispatchers.IO) {
            try {
                withContext(main) { ensureNetwork() }
                val keys=identity ?: return@launch
                val port=server?.localPort ?: return@launch
                keys.connect(address).use { handshake(it,keys,room,pin,port) }
            } catch (_: Exception) {
                if (pin==null && ui.loading) message(if (room)
                    t("Комната недоступна. Проверьте адрес и убедитесь, что ведущий открыл комнату.",
                        "Room unavailable. Check the address and ask the host to open the room.")
                else t("Откройте «Мои устройства» на втором устройстве и включите добавление. Проверьте сеть и IP.",
                    "Open My devices and enable pairing on the other device. Check the network and IP."))
            } finally { if (pin==null) edit { it.copy(loading=false) } }
        }
    }
    private fun hello(room: Boolean, port: Int) = Packet(LINK_VERSION, id=newToken(), number=port.toLong(),flag=room,
        text=if(room) options.nick.ifBlank { options.name } else options.name,key=options.avatar.toString())
    private suspend fun handshake(socket: SSLSocket, keys: Identity, requestedRoom: Boolean?, pin: String?, port: Int) {
        val remoteId=keys.identify(socket)
        require(pin == null || pin == remoteId)
        val output=DataOutputStream(socket.getOutputStream().buffered())
        val input=DataInputStream(socket.getInputStream().buffered())
        val incoming=requestedRoom==null
        val mine = hello(requestedRoom==true,port)
        if (!incoming) output.writeFrame(mine)
        val theirs = input.readFrame()
        require(theirs.type==LINK_VERSION && theirs.number in 1024..65535 && theirs.id.length==36)
        val room=theirs.flag
        require(incoming || room==requestedRoom)
        if (incoming) {
            require(if(room) ui.hosting else options.enabled && (ui.addressing || saved(remoteId)?.enabled==true))
            output.writeFrame(hello(room,port).copy(id=mine.id))
        }
        val p=Peer(socket,remoteId,incoming,room,theirs.text.label(32).ifEmpty { "ToneShelf" },
            theirs.key.toIntOrNull()?.coerceIn(0,9) ?: 0, socket.inetAddress.hostAddress.orEmpty() + ":" + theirs.number)
        val match = listOf(remoteId+theirs.id,keys.id+mine.id).sorted().joinToString("").digest()
        val code = (match.take(12).toLong(16)%1_000_000L).toString().padStart(6,'0')
        val decision = CompletableDeferred<Boolean>()
        var joined = false
        try {
            withContext(main) {
                if (room) {
                    require(remoteId !in blocked && (if(incoming) ui.hosting else !ui.room && ui.remote==null && ui.watching.isEmpty()))
                    // A previously paired device can join as a guest. Suspend its personal channel and privileges.
                    val old = peers[remoteId]
                    // The other end can close its personal socket before our main-thread cleanup runs.
                    if (old != null && !old.room && remoteId in ui.connected && remoteId !in awaiting && !receiving.containsKey(remoteId) &&
                        peers.remove(remoteId, old)) {
                        old.close()
                        disconnected(old)
                    }
                }
                require(peers.size < 16 && peers.putIfAbsent(remoteId,p)==null)
                val previous = saved(remoteId)
                if (!room && previous?.enabled==false) {
                    if (!incoming) {
                        edit { it.copy(loading=false) }
                        notice(t("Устройство отключено. Включите его в списке «Мои устройства».",
                            "This device is disabled. Enable it in My devices."))
                    }
                    error("device disabled")
                }
                val remembered = if (room) (incoming && remoteId in previousGuests || !incoming && hostRetry?.id==remoteId)
                    else previous?.enabled==true
                if (remembered) decision.complete(true)
                else {
                    requests[remoteId]=decision
                    val request=Pending(remoteId,p.name,code,room,incoming)
                    edit { it.copy(requests=it.requests+request, loading=false,message="") }
                    if(!ui.panel) platform.feedback(t("Запрос на подключение от ","Connection request from ")+p.name)
                }
            }
            socket.soTimeout=65_000
            require(withTimeout(60_000) { decision.await() })
            output.writeFrame(Packet("accept"))
            require(input.readFrame().type=="accept")
            withContext(main) {
                require(server!=null && peers[p.id]===p && !socket.isClosed)
                if(room) require(if(incoming) ui.hosting && p.id !in blocked else !ui.room && ui.remote==null && ui.watching.isEmpty())
                else require(options.enabled && saved(remoteId)?.enabled != false)
                p.admitted=true
                joined=true
                admitted(p)
            }
            p.pump(input,output) { m ->
                when (m.type) {
                    "listens" -> if (access(p)?.stats==true) p.history?.accept(keys.id, m.number, m.events)
                    "synced" -> p.history?.let { incoming ->
                        incoming.commit { access(p)?.stats==true && p.history === incoming }
                        withContext(main) {
                            if (p.history === incoming && access(p)?.stats==true) finishSync(p,true)
                        }
                    }
                    else -> withContext(main) { if(p.admitted && peers[p.id]===p) receive(p,m) }
                }
            }
        } finally {
            p.close()
            withContext(NonCancellable+main) {
                if (peers.remove(p.id,p)) {
                    if (!joined && decision.isCompleted && !decision.isCancelled && decision.await()) {
                        notice(t("Подключение не подтверждено на втором устройстве. Повторите попытку.",
                            "The other device didn’t confirm the connection. Try again."))
                    } else if (!joined && !decision.isCompleted && p.id in requests) {
                        notice(t("Время подтверждения истекло. Повторите попытку.", "Confirmation timed out. Try again."))
                    }
                    requests.remove(p.id)
                    edit { it.copy(requests=it.requests.filterNot { r -> r.id==p.id }) }
                    disconnected(p)
                }
            }
        }
    }
    fun answer(id: String, yes: Boolean) {
        requests.remove(id)?.complete(yes)
        edit { it.copy(requests=it.requests.filterNot { r -> r.id==id },
            message=if (yes) t("Ждём подтверждения на втором устройстве…","Waiting for confirmation on the other device…") else "") }
    }

    private fun admitted(p: Peer) {
        edit { it.copy(loading=false,message="",invite=null,addressing=it.addressing && saved(p.id) != null && !p.room) }
        if (p.room) {
            if (p.incoming) {
                previousGuests += p.id
                edit { it.copy(visitors=it.visitors+Visitor(p.id,p.name,p.avatar)) }
                roster()
            } else {
                hostRetry=null
                if (platform.snapshot().playing) platform.command("pause",0)
                edit { it.copy(host=p.id,hostName=p.name,tab=0,panel=false,now=Playback(),allowed=false,listeningPaused=false) }
            }
        } else {
            val device = (saved(p.id) ?: PeerSettings(p.id,p.name,p.address)).copy(address=p.address,name=p.name)
            configure(options.copy(peers=options.peers.filterNot { it.id==p.id }+device))
            edit { it.copy(connected=it.connected+p.id) }
            sendRights(p)
            if (device.stats) sync(p.id)
        }
    }
    private fun disconnected(p: Peer) {
        transferGrants.entries.removeIf { it.value.first===p }
        awaiting.remove(p.id)
        cancelIncoming(p)
        if(ui.duplicate?.peer==p.id) edit { it.copy(duplicate=null) }
        if (ui.remote==p.id) {
            detach()
            notice(t("Плеер отключился. Можно слушать отдельно.", "Player disconnected. You can listen here."))
        }
        if (ui.host==p.id) {
            stopDeck()
            edit { it.copy(host=null,allowed=false,listeningPaused=false,hostName="",visitors=emptyList(),queue=emptyList(),ownQueue=emptyList(),now=Playback()) }
            hostRetry=p
            message(t("Связь с ведущим потеряна. Повторяем подключение…","Host disconnected. Reconnecting…"))
            scope.launch {
                repeat(3) {
                    delay(3000)
                    if(hostRetry!==p || ui.room || server==null) return@launch
                    if(!peers.containsKey(p.id)) connect(p.address,true,p.id)
                }
                delay(5000)
                if (hostRetry===p) {
                    hostRetry=null
                    if(!networkNeeded) shutdownNetwork()
                    message(t("Комната недоступна. Личная очередь сохранена.","Room unavailable. Your personal queue is safe."))
                }
            }
        }
        if (p.room && ui.hosting) {
            guests.removeAll { it.peer===p }
            edit { it.copy(visitors=it.visitors.filterNot { v -> v.id==p.id }) }
            if (roomSource?.peer===p) nextGuest()
            roster()
        }
        if (!p.room) {
            statsEnabled.remove(p.id)
            pinPeers.remove(p.id)
            sentPins.remove(p.id)
            inventory.remove(p.id)
            syncAt.remove(p.id)
            finishSync(p,false)
            edit { it.copy(connected=it.connected-p.id,watching=it.watching-p.id,
                availableRemote=it.availableRemote-p.id,availableFiles=it.availableFiles-p.id) }
        }
        if(!networkNeeded) shutdownNetwork()
    }

    private fun roomTitle() = options.roomName.ifEmpty { t("Комната ","Room · ")+options.nick.ifEmpty { options.name } }
    fun host() {
        if(ui.room || ui.remote!=null || ui.watching.isNotEmpty()) return
        if(platform.snapshot().let { it.service && it.playing }) return notice(t("Сначала выберите локальный трек или остановите сервис.",
            "Select a local track or stop service playback first."))
        if(options.nick.isBlank()) return message(t("Введите никнейм","Choose a nickname"))
        scope.launch {
            ensureNetwork()
            if (!ui.panel || ui.room || ui.remote != null || ui.watching.isNotEmpty() || server == null) return@launch
            hostRetry=null
            previousGuests.clear()
            blocked.clear()
            lastPlayedKey=null
            val sample=platform.snapshot()
            personalId=sample.track?.id
            personalPlaying=sample.playing
            lastPosition=sample.position
            edit { it.copy(hosting=true,roomTitle=roomTitle(),tab=0,now=Playback(),message="",addressing=false) }
            tick()
        }
    }
    fun leave() {
        hostRetry=null
        val wasHost=ui.hosting
        edit { it.copy(hosting=false,host=null,listeningPaused=false,roomTitle="",hostName="",allowed=false,hasOverride=false,visitors=emptyList(),
            queue=emptyList(),ownQueue=emptyList(),now=Playback(),reaction="",message="") }
        guests.clear()
        roomSource=null
        stopDeck()
        afterGuests=null
        previousGuests.clear()
        requests.filterKeys { peers[it]?.room==true }.values.forEach { it.complete(false) }
        peers.values.filter { it.room }.forEach { p ->
            p.send(Packet("leave"))
            scope.launch { delay(120); withContext(Dispatchers.IO) { p.close() } }
        }
        if(wasHost) published=null
        if (!networkNeeded) shutdownNetwork()
    }
    fun permission(id: String, allowed: Boolean) {
        if(!ui.hosting) return
        edit { it.copy(visitors=it.visitors.map { v -> if(v.id==id) v.copy(permitted=allowed) else v }) }
        if(!allowed) {
            guests.removeAll { it.peer.id==id }
            if (roomSource?.peer?.id==id) nextGuest()
        }
        roster()
    }
    fun removeGuest(id: String, ban: Boolean) {
        if(!ui.hosting) return
        previousGuests.remove(id)
        if(ban) blocked+=id
        permission(id,false)
        peers[id]?.takeIf { it.room }?.let { p ->
            p.send(Packet("leave"))
            scope.launch { delay(100); withContext(Dispatchers.IO) { p.close() } }
        }
    }
    private fun roster() {
        if (!ui.hosting) return
        val queue = guests.map { (peer, m) -> RoomEntry(m.key, m.title, m.artist, peer.name, m.duration) }
        edit { it.copy(queue=queue,roomTitle=roomTitle()) }
        val visitors=ui.visitors.map { it.avatar.toString()+":"+it.name }
        for (v in ui.visitors) peers[v.id]?.let { p ->
            p.send(Packet("members",text=roomTitle(),flag=v.permitted,list=visitors,number=if(options.showHistory) 1 else 0))
            p.send(Packet("queue", list=queue.map { it.label }, tracks=queue))
            p.send(Packet("mine",list=guests.filter { it.peer===p }.map { it.media.key }))
        }
    }
    fun ownTrack(media: Media): LocalAudio? = ui.host?.let { peers[it]?.offered?.get(media.key) }

    fun offer(local: LocalAudio) {
        val p = ui.host?.let { peers[it] } ?: return
        if (!ui.allowed || !p.admitted) return notice(t("Ведущий пока не разрешил вам ставить музыку.",
            "The host hasn’t enabled track requests for you yet."))
        scope.launch {
            offerLock.withLock {
                if (peers[p.id] !== p || !ui.allowed) return@launch
                if (p.offered.size >= 20) return@launch notice(t("Лимит заявок · 20", "Request limit · 20"))
                val song = withContext(Dispatchers.IO) {
                    if (!local.available()) return@withContext null
                    val base = local.info()
                    runCatching { platform.details(local, base) }.getOrDefault(base).bounded().takeIf { it.valid() }
                } ?: return@launch notice(t("Не удалось прочитать файл трека.", "Couldn’t read this audio file."))
                if (peers[p.id] !== p || !ui.allowed) return@launch
                p.offered[song.key] = local
                p.send(Packet("offer",media=song))
            }
        }
    }
    fun withdraw(key: String) {
        if (ui.hosting) {
            val gone = guests.firstOrNull { it.media.key == key } ?: return
            guests.remove(gone)
            gone.peer.send(Packet("released",key=key))
            roster()
        } else if (key in ui.ownQueue) ui.host?.let { peers[it]?.send(Packet("withdraw",key=key)) }
    }
    private fun enqueue(p: Peer, m: Media) {
        if (!ui.hosting || !m.valid() || ui.visitors.none { it.id==p.id && it.permitted }) return
        if (!p.seen.add(m.key) || roomSource?.media?.key == m.key || guests.any { it.media.key == m.key }) return
        if (p.seen.size>1024) p.seen.remove(p.seen.first())
        if (guests.size>=80 || guests.count { it.peer===p }>=20) {
            p.send(Packet("full",key=m.key));return
        }
        guests+=GuestTrack(p,m)
        val current=platform.snapshot()
        if (roomSource==null && !current.playing && (current.track==null || current.position==0L ||
                current.track.duration>0 && current.position>=current.track.duration-500)) nextGuest()
        p.send(Packet("placed",number=(guests.indexOfFirst { it.media.key==m.key && it.peer===p }+1).toLong()))
        roster()
    }
    fun hostNext(): Boolean {
        if (!ui.hosting || (guests.isEmpty() && roomSource==null)) return false
        if (roomSource==null) {
            val current=platform.snapshot()
            // Leave the local player on the old item until the last guest finishes.
            afterGuests=if (current.queue.isNotEmpty()) "advanceAndPlay" else null
            platform.command("pause",0)
        }
        nextGuest()
        return true
    }
    private fun nextGuest() {
        roomSource?.let { it.peer.send(Packet("released",key=it.media.key)) }
        stopDeck()
        roomSource=guests.removeFirstOrNull()
        val source=roomSource
        val next = source?.let { Playback(it.media, by=it.peer.name, buffered=true) } ?: Playback()
        edit { it.copy(hasOverride=source!=null,now=next) }
        if(source==null) {
            val resume=afterGuests
            afterGuests=null
            if (resume!=null && ui.hosting) platform.command(resume,0)
        } else {
            if(platform.snapshot().playing) platform.command("pause",0)
            openDeck(source.peer,source.media,0,true)
        }
        roster()
    }
    fun react(symbol: String) {
        if (symbol !in reactions || !ui.room) return
        if(ui.hosting) broadcastReaction(options.nick,symbol)
        else ui.host?.let { peers[it]?.send(Packet("react",text=symbol)) }
    }
    private fun broadcastReaction(name: String, symbol: String) {
        if (symbol !in reactions) return
        val label=name+"  "+symbol
        showReaction(label)
        peers.values.filter { it.admitted && it.room }.forEach { it.send(Packet("reaction",text=label)) }
    }
    private fun showReaction(text: String) {
        reactionJob?.cancel()
        edit { it.copy(reaction=text) }
        reactionJob=scope.launch { delay(2400); edit { it.copy(reaction="") } }
    }

    private fun Media.bounded(): Media {
        var chars=0
        val short = lines.take(3000).takeWhile { line ->
            chars += line.text.length + line.words.sumOf { it.text.length + 36 } + 32
            chars<100000 && line.words.size<=512 && line.text.length<=4096
        }
        return copy(cover=cover.takeIf { it.length <= MAX_COVER_CHARS }.orEmpty(),lines=short)
    }
    private fun publish(sample: Sample): Playback {
        val track=sample.track
        if(track==null || sample.service) {
            selected=null
            published=null
            return Playback()
        }
        if (selected?.id!=track.id || selected?.file!=track.file || published==null) {
            selected=track
            published=null
            val base=track.info()
            if(!base.valid()) return Playback()
            published=base
            lastLyrics=sample.lyrics
            detailsJob?.cancel()
            detailsJob=scope.launch {
                val rich=withContext(Dispatchers.IO) { runCatching { platform.details(track,base) }.getOrDefault(base).bounded() }
                if (published?.key==base.key) published=rich.copy(duration=published?.duration?.takeIf { it > 0 } ?: rich.duration,
                    lines=lastLyrics.ifEmpty { rich.lines }).bounded()
            }
        } else if (sample.lyrics.isNotEmpty() && lastLyrics!=sample.lyrics) {
            lastLyrics=sample.lyrics
            published=published?.copy(lines=lastLyrics)?.bounded()
        }
        if (published?.duration == 0L && track.duration > 0) published=published?.copy(duration=track.duration)
        return Playback(published,sample.position,sample.playing,if(ui.hosting) options.nick else options.name,
            sample.queue.take(50).map { it.label(130) },ui.hosting && options.downloads,sample.volume)
    }

    fun markSeek(position: Long) {
        if (!ui.hosting && ui.watching.isEmpty()) return
        seekTarget=position
        seekUntil=System.nanoTime()+2_000_000_000L
    }

    private fun tick() {
        val stamp=System.currentTimeMillis()
        if(stamp-lastAddresses>7500) {
            lastAddresses=stamp
            if (options.enabled && !ui.room) {
                options.peers.filter { it.enabled && it.id !in ui.connected && !peers.containsKey(it.id) }.forEach { device ->
                    val nearby = ui.nearby.firstOrNull { it.id == device.id && !it.room }
                    autoConnect(nearby ?: Nearby(device.name, device.address, false, 0L, device.id))
                }
            }
            val listener = server
            if (listener != null) scope.launch {
                val port = listener.localPort
                val addresses = withContext(Dispatchers.IO) {
                    localAddresses().mapNotNull { it.hostAddress }.distinct().map { "$it:$port" }
                }
                if (server === listener) edit { it.copy(addresses=addresses,nearby=it.nearby.filter { n -> System.nanoTime()-n.stamp<12_000_000_000L }) }
            }
        }
        val sample=platform.snapshot()
        if(ui.local!=sample.track || ui.localService!=sample.service) edit { it.copy(local=sample.track,localService=sample.service) }
        val previous=roomSource
        if (ui.hosting && previous==null && guests.isNotEmpty() && personalPlaying &&
            (personalId!=sample.track?.id || !sample.playing && lastPosition>0 && sample.position>=((sample.track?.duration ?: 0)-900) ||
                sample.playing && lastPosition>3000 && sample.position<500 && lastPosition>=(sample.track?.duration ?: 0)-900)) {
            afterGuests=if (sample.playing) "play" else null
            if (sample.playing) platform.command("pause",0)
            nextGuest()
        }
        personalId=sample.track?.id
        personalPlaying=sample.playing
        lastPosition=sample.position
        if ((ui.host!=null || ui.hasOverride || ui.remote!=null && ui.mirror) && sample.playing) platform.command("pause",0)
        if (ui.active && sample.service && sample.playing) { platform.command("pause",0); notice(serviceNotice) }
        val now = when {
            roomSource!=null -> {
                val guest=roomSource!!
                val time=deck?.sample() ?: return
                if(time.ended || time.failed) {
                    if(time.failed) message(t("Источник недоступен. Пропускаем трек.","Source unavailable. Skipping track."))
                    nextGuest()
                    return
                }
                val held = sample.track?.title?.takeIf { afterGuests=="play" }
                Playback(guest.media,time.position,time.playing,guest.peer.name,
                    (listOfNotNull(held) + sample.queue).take(50).map { it.label(130) },buffered=time.buffering)
            }
            ui.hosting || ui.watching.isNotEmpty() -> publish(sample)
            else -> null
        }
        if (now!=null && ui.hosting) {
            edit { it.copy(now=now) }
            recordRoom(now,options.showHistory)
        }
        val requested=seekTarget
        val jumped=now!=null && requested!=null && abs(now.position-requested)<750
        if (jumped || System.nanoTime() > seekUntil) seekTarget=null
        for (p in peers.values) if (p.admitted) {
            if (stamp-p.lastPing>5000) {
                p.lastPing=stamp
                p.send(Packet("ping",number=System.nanoTime()))
            }
            if (p.id in pinPeers && access(p)?.pins == true) {
                val pins = platform.homePins()
                val sent = sentPins[p.id]
                if (pins != sent) {
                    val previous = sent?.associateBy { it.key }
                    pins.filter { previous?.get(it.key) != it }.chunked(128).forEach { p.send(Packet("pins", pins = it)) }
                    sentPins[p.id] = pins
                }
            }
            if (!p.room && access(p)?.stats==true && p.id in statsEnabled && stamp-(syncAt[p.id] ?: 0)>90_000) sync(p.id)
            if (now==null || !(p.room && p.incoming && ui.hosting || !p.room && p.watching && access(p)?.remote==true)) continue
            val old=p.lastNow
            val full = old==null || old.media!=now.media || old.queue!=now.queue || old.by!=now.by || old.download!=now.download
            val distance = if (old==null) 0 else now.position - old.position
            val seek = old!=null && old.media?.key == now.media?.key && (jumped || distance < -1200 ||
                distance > (stamp-p.sentAt).coerceAtLeast(0L)+1500 || !now.playing && !old.playing && abs(distance)>150)
            if (full || seek || old.playing!=now.playing || old.volume!=now.volume || stamp-p.sentAt>=500 || abs(distance)>900) {
                p.lastNow=now
                p.sentAt=stamp
                p.send(if(full) Packet("now",now=now,flag=seek) else Packet("clock",key=now.media?.key.orEmpty(),flag=seek,
                    now=now.copy(media=null,queue=emptyList())))
            }
        }
    }

    private var allowHistory = false
    private fun recordRoom(now: Playback, allowed: Boolean) {
        val media=now.media ?: return
        if (!allowed || !now.playing || media.key==lastPlayedKey) return
        lastPlayedKey=media.key
        val data=(listOf(Played(media.title,media.artist,now.by,System.currentTimeMillis()))+ui.history).take(100)
        edit { it.copy(history=data) }
        scope.launch(disk) { historyFile.writeLink(data) }
    }
    fun clearHistory() {
        edit { it.copy(history=emptyList()) }
        scope.launch(disk) { historyFile.writeLink(emptyList<Played>()) }
    }
    private fun openDeck(p: Peer, m: Media, position: Long, playing: Boolean) {
        if(!m.valid()) return
        if(deck==null) deck=platform.deck()
        bridgeUsed=true
        feedKey=m.key
        openedAt=System.nanoTime()
        clock.reset(deck!!,openedAt/1_000_000L)
        val url=bridge.open(m) { at -> p.fetch(m.key,at) }
        deck!!.volume(ui.outputVolume)
        deck!!.open(url,position,playing,m.duration)
    }
    private fun stopDeck() {
        feedKey=null
        deck?.stop()
        if(bridgeUsed) bridge.clear()
    }
    fun volume(value: Float) {
        if (!value.isFinite()) return
        edit { it.copy(outputVolume=value.coerceIn(0f,1f)) }
        deck?.volume(ui.outputVolume)
    }
    fun outputVolume() = ui.outputVolume
    private fun follow(p: Peer,m: Packet) {
        if (ui.host!=p.id && ui.remote!=p.id) return
        val packet=m.now ?: return
        val received=if(m.type=="clock") {
            if(m.key!=ui.now.media?.key.orEmpty()) return
            packet.copy(media=ui.now.media,queue=ui.now.queue)
        } else packet
        val song=received.media
        if (song!=null && !song.valid() || received.position !in 0..604_800_000L ||
            received.queue.size>50 || received.by.length>60 || !received.volume.isFinite()) return
        val target=(received.position + if(received.playing) p.lag else 0).coerceIn(0L,song?.duration?.takeIf{it>0} ?: Long.MAX_VALUE)
        val current=received.copy(position=target,volume=received.volume.coerceIn(0f,1f))
        if (ui.handoff != null && ui.handoff?.second != song?.key) cancelHandoff()
        edit { it.copy(now=current) }
        if (p.room) recordRoom(current,allowHistory)
        if (song==null) { stopDeck(); return }
        if (p.room && ui.listeningPaused || !p.room && !ui.mirror) return
        if (feedKey!=song.key) {
            openDeck(p,song,target,current.playing)
            return
        }
        val player=deck ?: return
        val time=player.sample()
        if (time.failed) {
            if(System.nanoTime()-openedAt>4_000_000_000L) openDeck(p,song,target,current.playing)
            return
        }
        clock.follow(player,time,current,m.flag,System.nanoTime()/1_000_000L)
    }

    fun watch(id: String, both: Boolean) {
        if(ui.room || ui.watching.isNotEmpty() || id !in ui.availableRemote) return
        val p=peers[id]?.takeIf { access(it)!=null } ?: return
        if(ui.remote!=null) detach()
        if(platform.snapshot().playing) platform.command("pause",0)
        edit { it.copy(remote=id,mirror=both,now=Playback(),message="") }
        p.send(Packet("watch",flag=both))
    }
    fun detach() {
        val id = ui.remote ?: return
        cancelHandoff()
        peers[id]?.send(Packet("unwatch"))
        stopDeck()
        edit { it.copy(remote=null,mirror=false,now=Playback()) }
    }
    private fun stopWatching(p: Peer) {
        p.watching=false
        p.mirror=false
        p.lastNow=null
        edit { it.copy(watching=it.watching-p.id) }
    }
    fun togglePlayback() {
        if (ui.host == null) return command(if (ui.now.playing) "pause" else "play")
        if (!ui.listeningPaused && !ui.now.playing) return notice(t("Ведущий поставил трек на паузу.", "Playback is paused by the host."))
        edit { it.copy(listeningPaused = !it.listeningPaused) }
        if (ui.listeningPaused) deck?.play(false)
        else {
            val p = ui.host?.let { peers[it] } ?: return
            follow(p, Packet("now", now = ui.now, flag = true))
        }
    }
    fun hostOnly() = notice(t("Переключать и перематывать треки может ведущий.", "Only the host can skip or seek."))

    fun command(name: String, value: Long=0) {
        when {
            ui.host != null -> hostOnly()
            ui.remote!=null -> peers[ui.remote!!]?.send(Packet("control",text=name,number=value))
            ui.hosting && name=="next" && hostNext() -> Unit
            ui.hosting && roomSource!=null -> {
                val player=deck ?: return
                when(name) {
                    "play" -> player.play(true)
                    "pause" -> player.play(false)
                    "seek" -> { markSeek(value); player.seek(value) }
                    "previous" -> { markSeek(0); player.seek(0) }
                }
            }
            ui.hosting -> platform.command(name,value)
        }
    }
    fun stopRemote(id: String) {
        peers[id]?.let { p -> stopWatching(p); p.send(Packet("stopped")) }
    }
    fun takeOver() {
        val p=ui.remote?.let { peers[it] } ?: return
        val key=ui.now.media?.key ?: return
        if (ui.handoff!=null) return
        if (transfer?.isActive==true || receiving.isNotEmpty() || ui.receiving)
            return notice(t("Дождитесь предыдущей передачи.", "Wait for the previous transfer."))
        val request=p.id to key
        edit { it.copy(handoff=request,message="") }
        p.send(Packet("handoff",key=key))
        scope.launch {
            delay(60_000)
            if (ui.handoff===request && !receiving.containsKey(p.id)) {
                cancelHandoff()
                notice(fileUnavailable())
            }
        }
    }
    private fun cancelHandoff() {
        val (id,key)=ui.handoff ?: return
        edit { it.copy(handoff=null) }
        transfer?.cancel()
        val p=peers[id] ?: return
        if (!ui.receiving) p.send(Packet("saved",key=key,flag=true))
        cancelIncoming(p)
    }
    private fun finishTakeOver(p: Peer, track: LocalAudio, key: String) {
        if(ui.handoff!=(p.id to key) || ui.remote!=p.id || ui.now.media?.key!=key) return
        edit { it.copy(handoff=null) }
        val ms=ui.now.position
        if (!track.available()) return message(t("Трек недоступен","Track unavailable"))
        stopDeck()
        edit { it.copy(remote=null,mirror=false,now=Playback()) }
        platform.startHere(track,ms)
        scope.launch {
            repeat(40) {
                delay(200)
                val here=platform.snapshot()
                if(here.playing && here.track?.id==track.id) {
                    p.send(Packet("took", key=key))
                    return@launch
                }
            }
            p.send(Packet("unwatch"))
            message(t("Не удалось продолжить. Исходный плеер не остановлен.","Could not continue. Original player left running."))
        }
    }

    private val statsEnabled=mutableSetOf<String>()
    private val inventory=mutableMapOf<String,MutableSet<Long>>()
    fun sync(id: String) {
        val p=peers[id] ?: return
        if(access(p)?.stats!=true) return
        if(id !in statsEnabled) return message(t("Включите статистику на обоих устройствах.","Enable statistics on both devices."))
        if(!syncing.add(id)) return
        syncAt[id]=System.currentTimeMillis()
        edit { it.copy(syncing=true) }
        scope.launch(Dispatchers.IO) {
            runCatching {
                val incoming = stats.begin()
                if (access(p)?.stats!=true) return@launch
                p.history = incoming
                for(chunk in incoming.sizes.map { it.toString() }.chunked(3000)) {
                    if(access(p)?.stats!=true) return@launch
                    p.sendAwait(Packet("sizes",list=chunk))
                }
                p.sendAwait(Packet("history"))
            }.onFailure { withContext(main) { finishSync(p,false) } }
        }
        scope.launch {
            val request=syncAt[id]
            delay(180_000)
            if(id in syncing && syncAt[id]==request) finishSync(p,false)
        }
    }
    private fun finishSync(p: Peer, done: Boolean) {
        p.history = null
        if (!syncing.remove(p.id)) return
        edit { it.copy(syncing=syncing.isNotEmpty()) }
        if(done && access(p)?.stats==true) {
            configure(options.copy(peers=options.peers.map { if(it.id==p.id) it.copy(lastSync=System.currentTimeMillis()) else it }))
            platform.updated()
            if(ui.panel && ui.tab==1) message(t("История синхронизирована","Listening history synced"))
        }
    }

    private fun folderRequired()=t("Сначала выберите папку для получения файлов.","Select a receiving folder first.")
    private fun folderUnavailable() {
        if (ui.host!=null) open(0)
        edit { it.copy(folderIssue=true) }
        notice(t("Папка для приёма недоступна или заполнена. Выберите другую папку.", "Receiving folder is unavailable or full. Choose another folder."))
    }
    private fun fileUnavailable()=t("Файл недоступен. Проверьте папку, место и соединение.","File unavailable. Check the folder, free space and connection.")
    fun sendTrack(id: String, local: LocalAudio? = platform.snapshot().track) {
        val p=peers[id]?.takeIf { access(it) != null }
            ?: return notice(t("Устройство не в сети.", "Device is offline."))
        if(local==null) return notice(if(platform.snapshot().service) serviceNotice else t("Выберите локальный трек","Choose a local track"))
        if(id !in ui.availableFiles) return notice(t("На втором устройстве включите приём и выберите папку.","Enable receiving and choose a folder on the other device."))
        prepareSend(p,local,local.info(),false)
    }
    private fun prepareSend(p: Peer,local: LocalAudio,media: Media,handoff: Boolean) {
        if (!p.admitted) return
        if (p.id in awaiting) {
            if (p.room || handoff) p.send(Packet("failed",key=media.key))
            else notice(t("Дождитесь предыдущей передачи.", "Wait for the previous transfer."))
            return
        }
        val request=media.brief()
        awaiting[p.id]=request
        if(!p.room && !handoff) message(t("Проверяем файл…","Checking file…"))
        scope.launch {
            val song=withContext(Dispatchers.IO) {
                runCatching { require(local.available()); request.copy(hash=local.sha()) }.getOrNull()
            }
            if (awaiting[p.id]!==request || peers[p.id]!==p) return@launch
            if (song==null || !song.valid() || !p.admitted || (p.room && (!ui.hosting || !options.downloads))) {
                awaiting.remove(p.id)
                p.send(Packet("failed",key=request.key))
                return@launch notice(fileUnavailable())
            }
            awaiting[p.id]=song
            val key=p.id+"|"+song.key
            transferGrants[key]=p to local
            p.send(Packet("file",media=song,flag=handoff))
            delay(600_000)
            if(transferGrants[key]?.first===p && awaiting[p.id]===song) {
                transferGrants.remove(key)
                awaiting.remove(p.id,song)
                p.send(Packet("cancelFile",key=song.key))
                if (ui.duplicate?.peer==p.id) edit { it.copy(duplicate=null) }
            }
        }
    }
    fun fileSummary(extension: String, bytes: Long): String {
        val format = NumberFormat.getNumberInstance(if (platform.ru) Locale.forLanguageTag("ru") else Locale.ENGLISH)
        format.maximumFractionDigits = 1
        val size = when {
            bytes < 0 -> t("размер неизвестен", "size unavailable")
            bytes < 1024 -> bytes.toString() + t(" Б", " B")
            bytes < 1_048_576 -> format.format(bytes / 1024.0) + t(" КиБ", " KiB")
            bytes < 1_073_741_824 -> format.format(bytes / 1_048_576.0) + t(" МиБ", " MiB")
            else -> format.format(bytes / 1_073_741_824.0) + t(" ГиБ", " GiB")
        }
        return extension.uppercase() + " · " + size
    }

    fun download() {
        val p=ui.host?.let { peers[it] } ?: return
        // A retry of the same track must not share the previous request's timeout.
        val song=ui.now.media?.brief() ?: return
        if(!ui.now.download) return notice(t("Ведущий не разрешил скачивание этого трека.", "The host hasn't enabled downloads for this track."))
        val folder=options.folder
        if(folder.isEmpty()) {
            open(0)
            return message(folderRequired())
        }
        if(transfer?.isActive==true || receiving.isNotEmpty()) return notice(t("Дождитесь предыдущей передачи.", "Wait for the previous transfer."))
        receiving[p.id]=song
        edit { it.copy(downloadKey=song.key,message="") }
        scope.launch {
            val writable=withContext(Dispatchers.IO) { platform.checkFolder(folder,song.bytes) }
            if (receiving[p.id]!==song || folder!=options.folder || ui.host!=p.id) return@launch
            if (!writable) {
                cancelIncoming(p)
                return@launch folderUnavailable()
            }
            edit { it.copy(folderIssue=false,message=t("Запрашиваем оригинал…","Requesting original…")) }
            p.send(Packet("download",key=song.key))
            delay(60_000)
            if (receiving[p.id]===song) {
                cancelIncoming(p)
                p.send(Packet("failed",key=song.key))
                notice(t("Ведущий не ответил. Повторите скачивание.", "No response from host. Try downloading again."))
            }
        }
    }
    private fun canReceive(p: Peer, m: Media) = p.admitted && options.folder.isNotEmpty() &&
        if(p.room) ui.host==p.id && receiving[p.id]?.key==m.key
        else access(p)?.files==true
    private fun cancelIncoming(p: Peer) {
        if (ui.handoff?.first==p.id) edit { it.copy(handoff=null) }
        val song = receiving.remove(p.id) ?: return
        if (p.room) {
            if (!ui.receiving) transfer?.cancel()
            edit { it.copy(downloadKey=null) }
        }
        if (ui.duplicate?.peer==p.id && ui.duplicate?.track?.key==song.key) edit { it.copy(duplicate=null) }
    }
    private fun receiveFile(p: Peer,m: Media,handoff: Boolean) {
        if(!m.valid() || !m.hash.matches(Regex("[a-f0-9]{64}"))) return
        if (handoff && (p.room || ui.handoff!=(p.id to m.key) || ui.remote!=p.id || ui.now.media?.key!=m.key)) return
        if(p.room && receiving[p.id]?.key!=m.key) return
        val busy=transfer?.isActive==true || ui.receiving || !p.room && receiving.isNotEmpty()
        if (busy || !p.room && !handoff && (ui.handoff!=null || !canReceive(p,m))) {
            p.send(Packet("failed",key=m.key))
            return
        }
        val folder=options.folder
        transfer=scope.launch {
            val existing=withContext(Dispatchers.IO) {
                platform.localTracks().firstOrNull { local ->
                    ensureActive()
                    val similar = !handoff && local.similar(m)
                    if (!similar && local.file.length()!=m.bytes) return@firstOrNull false
                    local.available() && (similar || runCatching { local.sha() }.getOrNull()==m.hash)
                }
            }
            if (handoff && existing!=null) {
                p.send(Packet("saved",key=m.key,flag=true))
                finishTakeOver(p,existing,m.key)
                return@launch
            }
            val writable=folder.isNotEmpty() && withContext(Dispatchers.IO) { platform.checkFolder(folder,m.bytes) }
            if (!canReceive(p,m) || !writable) {
                cancelIncoming(p)
                p.send(Packet("failed",key=m.key))
                when {
                    folder.isEmpty() -> notice(folderRequired())
                    !p.room && access(p)?.files!=true -> notice(t("Сначала включите приём треков от этого устройства.", "Enable receiving files from this device first."))
                    !writable && folder==options.folder && p.admitted -> folderUnavailable()
                }
                return@launch
            }
            if (!canReceive(p,m) || folder!=options.folder) return@launch
            receiving[p.id]=m
            val bytes = withContext(Dispatchers.IO) {
                existing?.file?.length() ?: platform.existingSize(folder, safeName(p.name), m)
            }
            if (!canReceive(p,m) || receiving[p.id]!==m) return@launch
            if (bytes != null) {
                val details = fileSummary(existing?.file?.extension ?: m.ext, bytes)
                if(p.room) edit { it.copy(duplicate=Duplicate(p.id,m,details),message="") }
                else p.send(Packet("exists",key=m.key,text=details))
            } else save(p,m)
        }
    }
    fun confirmCopy(yes: Boolean) {
        val duplicate=ui.duplicate ?: return
        edit { it.copy(duplicate=null,message="") }
        val p=peers[duplicate.peer] ?: return
        val m=duplicate.track
        if(p.room) {
            if(yes) save(p,m)
            else { cancelIncoming(p);p.send(Packet("saved",key=m.key,flag=true)) }
        } else {
            p.send(Packet("copy",key=m.key,flag=yes))
            if (!yes) {
                awaiting.remove(p.id)
                transferGrants.remove(p.id+"|"+m.key)
            }
        }
    }
    private fun save(p: Peer,m: Media) {
        val folder=options.folder
        if (!canReceive(p,m) || ui.receiving) { cancelIncoming(p); p.send(Packet("failed",key=m.key));return }
        edit { it.copy(receiving=true,progress=0f,message=t("Получаем ","Receiving ")+m.title) }
        transfer=scope.launch {
            try {
                val savedFile=withContext(Dispatchers.IO) {
                    writeLock.withLock {
                        require(platform.checkFolder(folder,m.bytes))
                        platform.save(folder,safeName(p.name),m) { output ->
                            val digest=MessageDigest.getInstance("SHA-256")
                            var pos=0L
                            while(pos<m.bytes) {
                                ensureActive()
                                require(options.folder==folder && canReceive(p,m) && receiving[p.id]===m)
                                val chunk=p.fetch(m.key,pos)
                                require(pos+chunk.size<=m.bytes)
                                output.write(chunk)
                                digest.update(chunk)
                                pos+=chunk.size
                                edit { it.copy(progress=pos.toFloat()/m.bytes) }
                            }
                            ensureActive()
                            require(canReceive(p,m) && receiving[p.id]===m && options.folder==folder)
                            require(digest.digest().hex()==m.hash)
                        }
                    }
                }
                if (p.room) edit { it.copy(savedKey = m.key) }
                p.send(Packet("saved",key=m.key))
                notice(t("Сохранено в ","Saved in ")+options.folderLabel+" / "+safeName(p.name))
                platform.updated()
                if (savedFile!=null && ui.handoff!=null) finishTakeOver(p,savedFile,m.key)
                if(!p.room && access(p)?.stats==true) scope.launch { delay(3000);sync(p.id) }
            } catch (_: Exception) {
                p.send(Packet("failed",key=m.key))
                when {
                    isActive -> notice(fileUnavailable())
                    !p.room -> notice(t("Передача отменена", "Transfer cancelled"))
                    ui.downloadKey == m.key -> downloadCancelled()
                }
            } finally {
                cancelIncoming(p)
                edit { it.copy(receiving=false,progress=null) }
            }
        }
    }
    // In the player the button resets immediately. A queued toast can outlive a rapid retry.
    private fun downloadCancelled() = message(if (ui.panel) t("Передача отменена", "Transfer cancelled") else "")

    fun cancelTransfer() {
        val p = ui.host?.let { peers[it] }
        if (p != null && !ui.receiving) {
            val song = receiving[p.id] ?: return
            cancelIncoming(p)
            p.send(Packet("failed",key=song.key))
            downloadCancelled()
        } else transfer?.cancel()
    }
    private fun serve(p: Peer, m: Packet) {
        val allowed=transferGrants[p.id+"|"+m.key]?.takeIf { it.first===p }?.second
        val guest=roomSource
        val streaming=p.room && ui.hosting && p.incoming || !p.room && access(p)?.remote==true && p.watching && p.mirror
        val own = when {
            allowed!=null && (!p.room || ui.hosting && options.downloads) -> allowed
            p.room && ui.host==p.id && ui.allowed -> p.offered[m.key]
            streaming && guest==null && published?.key==m.key -> selected
            else -> null
        }
        p.respond(scope,m) {
            if (!p.admitted) error("closed")
            when {
                own!=null -> own.block(m.number)
                streaming && guest!=null && guest.media.key==m.key && m.number in 0 until guest.media.bytes ->
                    guest.peer.fetch(m.key,m.number)
                else -> ByteArray(0)
            }
        }
    }

    private fun receive(p: Peer,m: Packet) {
        when(m.type) {
            "ping" -> p.send(Packet("pong",number=m.number))
            "pong" -> {
                val lag=((System.nanoTime()-m.number)/2_000_000L).coerceIn(0L,500L)
                p.lag=if (p.lag==0L) lag else (3*p.lag+lag)/4
            }
            "part" -> serve(p,m)
            "now","clock" -> if(p.room && ui.host==p.id || !p.room && ui.remote==p.id) follow(p,m)
            "file" -> m.media?.let { receiveFile(p,it,m.flag) }
            "cancelFile" -> if (receiving[p.id]?.key==m.key || ui.handoff==(p.id to m.key)) {
                cancelIncoming(p)
                notice(t("Передача отменена отправителем.", "Sender cancelled the transfer."))
            }
            "saved","failed" -> {
                if (m.type=="failed" && ui.handoff==(p.id to m.key)) {
                    cancelIncoming(p)
                    return notice(fileUnavailable())
                }
                if (p.room && !p.incoming && m.type=="failed") {
                    if (m.key.isEmpty() || receiving[p.id]?.key==m.key) {
                        cancelIncoming(p)
                        notice(t("Трек уже сменился или скачивание отключено.", "Track changed or downloads were disabled."))
                    }
                    return
                }
                if (m.key.isNotEmpty() && awaiting[p.id]?.key!=m.key) return
                val previous=awaiting.remove(p.id)
                previous?.let { transferGrants.remove(p.id+"|"+it.key) }
                if(m.type=="failed" && !p.room) notice(fileUnavailable())
                else if(!p.room && previous!=null && !m.flag) notice(t("Доставлено на ","Delivered to ")+p.name)
            }
            else -> if(p.room) roomPacket(p,m) else personalPacket(p,m)
        }
    }
    private fun roomPacket(p: Peer,m: Packet) {
        if(ui.hosting && p.incoming) {
            when(m.type) {
                "offer" -> m.media?.let { enqueue(p,it) }
                "withdraw" -> {
                    if(guests.any { it.peer===p && it.media.key==m.key }) withdraw(m.key)
                }
                "react" -> broadcastReaction(p.name,m.text)
                "download" -> {
                    val local=selected
                    val media=published
                    if (options.downloads && roomSource==null && media!=null && media.key==m.key && local!=null)
                        prepareSend(p,local,media,false)
                    else p.send(Packet("failed",key=m.key))
                }
                "leave" -> { previousGuests.remove(p.id); p.close() }
            }
        } else if(ui.host==p.id) when(m.type) {
            "leave" -> { leave();message(t("Комната закрыта","Room closed")) }
            "members" -> {
                allowHistory=m.number==1L
                val roster=m.list.take(16).mapIndexed { i, label ->
                    Visitor(i.toString(),label.substringAfter(':').label(32),label.substringBefore(':').toIntOrNull()?.coerceIn(0,9) ?: 0)
                }
                edit { it.copy(visitors=roster,allowed=m.flag,roomTitle=m.text.label()) }
                if(!m.flag) p.offered.clear()
            }
            "queue" -> {
                val entries = if (m.tracks.isEmpty()) m.list.take(80).mapIndexed { i, title -> RoomEntry("old-$i",title.label(200)) }
                    else m.tracks.take(80).filter { it.valid() }.distinctBy { it.key }
                edit { it.copy(queue=entries) }
            }
            "mine" -> edit { it.copy(ownQueue=m.list.filter { key -> key in p.offered.keys }) }
            "released","full" -> { p.offered.remove(m.key); if(m.type=="full") notice(t("Очередь заполнена","Queue full")) }
            "placed" -> notice(when(m.number) {
                0L -> t("Ваш трек играет","Now playing your track")
                1L -> t("Ваш трек следующий","Your track is next")
                else -> t("Позиция в очереди · ","Queue position · ")+m.number
            })
            "reaction" -> showReaction(m.text.label(60))
        }
    }

    private fun personalPacket(p: Peer,m: Packet) {
        val rights=access(p) ?: return
        when(m.type) {
            "pins" -> if (rights.pins && p.id in pinPeers && m.pins.size in 1..128) platform.mergePins(m.pins)
            "rights" -> {
                if (m.pinSync) pinPeers += p.id else {
                    pinPeers -= p.id
                    sentPins.remove(p.id)
                }
                if(m.text=="sync") statsEnabled+=p.id else { statsEnabled-=p.id;finishSync(p,false) }
                edit { it.copy(availableRemote=if(m.flag) it.availableRemote+p.id else it.availableRemote-p.id,
                    availableFiles=if(m.number==1L) it.availableFiles+p.id else it.availableFiles-p.id) }
                if(!m.flag && ui.remote==p.id) detach()
                if(rights.stats && p.id in statsEnabled) sync(p.id)
            }
            "exists" -> awaiting[p.id]?.takeIf { it.key==m.key }?.let { song ->
                edit { it.copy(duplicate=Duplicate(p.id,song,m.text.label(100)),message="") }
                if(!ui.panel) platform.feedback(t("Подтвердите копирование трека","Confirm duplicate transfer"))
            }
            "copy" -> receiving[p.id]?.takeIf { it.key==m.key }?.let { song ->
                if(m.flag) save(p,song) else cancelIncoming(p)
            }
            "watch" -> {
                if (!rights.remote || ui.room || ui.remote!=null || platform.snapshot().let { it.service && it.playing }) {
                    p.send(Packet("stopped"));return
                }
                p.watching=true
                p.mirror=m.flag
                p.lastNow=null
                edit { it.copy(watching=it.watching+p.id) }
            }
            "stopped" -> if(ui.remote==p.id) {
                detach()
                message(t("Плеер занят или воспроизводит музыку сервиса.","Player is busy or using a music service."))
            }
            "unwatch" -> stopWatching(p)
            "control" -> if(rights.remote && p.watching && !ui.room && !platform.snapshot().service) {
                when(m.text) {
                    "play","pause","next","previous" -> platform.command(m.text,0)
                    "seek" -> platform.command("seek",m.number.coerceIn(0L,platform.snapshot().track?.duration?.coerceAtLeast(0) ?: 0L))
                    "volume" -> platform.command("volume",m.number.coerceIn(0,100))
                }
            }
            "handoff" -> {
                val local=selected
                val media=published
                if (rights.remote && p.watching && !ui.room && local!=null && media!=null && media.key==m.key)
                    prepareSend(p,local,media,true)
                else p.send(Packet("failed",key=m.key))
            }
            "took" -> if(rights.remote && p.watching && published?.key==m.key) {
                platform.command("pause",0)
                stopWatching(p)
            }
            "sizes" -> if(rights.stats) {
                val set=inventory.getOrPut(p.id) { mutableSetOf() }
                if(set.size<250000 && m.list.size<=3000) set+=m.list.mapNotNull { it.toLongOrNull() }
            }
            "history" -> if(rights.stats && p.syncJob?.isActive!=true) {
                val sizes=inventory.remove(p.id).orEmpty()
                val id=identity?.id ?: return
                p.syncJob=scope.launch(Dispatchers.IO) {
                    stats.publish(p,id,options.name,sizes) { access(p)?.stats==true }
                }
            }
        }
    }
    private fun shutdownNetwork() {
        ticker?.cancel()
        ticker=null
        requests.values.forEach { it.complete(false) }
        requests.clear()
        discovery?.close()
        discovery=null
        runCatching { platform.multicast(false) }
        runCatching { server?.close() }
        server=null
        peers.values.forEach { it.close() }
        edit { it.copy(nearby=emptyList(),addresses=emptyList(),requests=emptyList()) }
    }
    override fun close() {
        hostRetry=null
        shutdownNetwork()
        deck?.close()
        if(bridgeUsed) bridge.close()
        scope.cancel()
    }
    companion object {
        val reactions=listOf("❤️","🔥","👏","🎵","😍")
    }
}
