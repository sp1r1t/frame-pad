package com.marvinformatics.frameremote

import android.app.Application
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.marvinformatics.frameremote.data.AppShelf
import com.marvinformatics.frameremote.data.PadPicture
import com.marvinformatics.frameremote.data.SettingsRepository
import com.marvinformatics.frameremote.data.TvApp
import com.marvinformatics.frameremote.tv.AppLookup
import com.marvinformatics.frameremote.data.TvConfig
import com.marvinformatics.frameremote.tv.DiscoveredTv
import com.marvinformatics.frameremote.tv.WifiNet
import com.marvinformatics.frameremote.tv.WsProbe
import com.marvinformatics.frameremote.tv.ArtTarget
import com.marvinformatics.frameremote.art.ArtController
import com.marvinformatics.frameremote.cast.CastController
import com.marvinformatics.frameremote.tv.RemoteSocket
import com.marvinformatics.frameremote.tv.RestApi
import com.marvinformatics.frameremote.tv.Ssdp
import com.marvinformatics.frameremote.tv.Upnp
import com.marvinformatics.frameremote.tv.Wol
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The text field focused on the TV, as far as the TV reports it. */
data class TvInput(
    val open: Boolean = false,
    val text: String = "",
    /** Counts fields, so the phone's field can start over for each one. */
    val session: Int = 0,
)

/** Something another app handed to this one, waiting for the user's choice. */
sealed interface Shared {
    data class Link(val url: String) : Shared
    data class Media(val uri: Uri, val mime: String) : Shared
}

data class DiagReport(
    val wifi: Boolean,
    val ip: String,
    val mac: String,
    val paired: Boolean,
    val rest: String,
    val upnp: String,
    val ws: String,
    val ssdp: String,
)

/** How volume is being controlled right now. */
enum class VolumeControl {
    UNKNOWN,
    /** UPnP absolute volume — the headline feature. */
    ABSOLUTE,
    /** UPnP refused (e.g. HTTP 401): stepping with KEY_VOLUP/KEY_VOLDOWN instead. */
    KEYS,
}

data class UiState(
    val config: TvConfig = TvConfig(),
    val loaded: Boolean = false,
    val reachable: Boolean = false,
    /** Still looking for the TV: it has neither answered nor been given up on. */
    val searching: Boolean = true,
    val powerState: String = "unknown",
    /** null = unknown (art channel not answering) */
    val artMode: Boolean? = null,
    val artwork: ImageBitmap? = null,
    val shelf: AppShelf = AppShelf(),
    /** The pinned app on screen right now, if any. */
    val activeAppId: String? = null,
    val scanningApps: Boolean = false,
    val tvInput: TvInput = TvInput(),
    /** The TV reports a screen that is driven by a mouse pointer. */
    val tvPointer: Boolean = false,
    val volume: Int? = null,
    val muted: Boolean = false,
    val socketState: RemoteSocket.State = RemoteSocket.State.DISCONNECTED,
    /** The TV silently refuses this client identity; Re-pair mints a new one. */
    val pairingRefused: Boolean = false,
    val volumeControl: VolumeControl = VolumeControl.UNKNOWN,
    val discovering: Boolean = false,
    val discovered: List<DiscoveredTv> = emptyList(),
    /** Why the last discovery found nothing — shown inline, not just a toast. */
    val discoveryError: String? = null,
    val wifi: Boolean = true,
    val diag: DiagReport? = null,
    val diagRunning: Boolean = false,
    val toast: String? = null,
    val shared: Shared? = null,
)

class TvViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        /** Base of the WS identity; legacy installs paired under the bare base. */
        const val CLIENT_NAME_BASE = "FrameRemoteAndroid"
        /** Unanswered polls in a row before the TV counts as not found. */
        const val MISSES_TO_GIVE_UP = 3
        const val POWER_HOLD_MS = 3000L
        const val INPUT_STEP_MS = 2000L

        // 5 hex chars keep the full name's length a multiple of 3, so its
        // base64 form needs no padding — the exact shape verified on the TV.
        fun mintClientName(): String =
            CLIENT_NAME_BASE + "-" + (1..5).map { "0123456789abcdef".random() }.joinToString("")
    }

    private val settings = SettingsRepository(app)
    private val rest = RestApi()
    private val upnp = Upnp()
    private val ssdp = Ssdp(app, rest)
    private val wifiNet = WifiNet(app)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** Ids in the TV's latest own app list; these survive a REST "not found". */
    private var listedIds = emptySet<String>()

    /** The TV accepted the remote channel since the app was last opened. */
    @Volatile private var remoteAccepted = false
    @Volatile private var resumed = false

    private val socket: RemoteSocket = RemoteSocket(
        onToken = ::tokenGranted,
        onApprovalTimeout = {
            remoteAccepted = false
            toast("The TV is waiting for approval. Reopen the app and choose Allow on the TV")
        },
        onState = { s ->
            if (s == RemoteSocket.State.CONNECTED) remoteAccepted = true
            if (s == RemoteSocket.State.CONNECTED) requestAppList()
            _state.update {
                it.copy(
                    socketState = s,
                    tvPointer = it.tvPointer && s != RemoteSocket.State.DISCONNECTED,
                    tvInput = if (s == RemoteSocket.State.DISCONNECTED) {
                        TvInput(session = it.tvInput.session)
                    } else {
                        it.tvInput
                    },
                    pairingRefused = if (s == RemoteSocket.State.CONNECTED) false else it.pairingRefused,
                )
            }
            // Allow was chosen while the app was in the background: the token has
            // already been handed to tokenGranted, so this connection is done.
            if (s == RemoteSocket.State.CONNECTED && !resumed) closeRemote()
        },
        onApps = { apps ->
            viewModelScope.launch {
                listedIds = apps.map { it.id }.toSet()
                settings.updateApps { known -> apps + known }
            }
        },
        onPointer = { on -> _state.update { it.copy(tvPointer = on) } },
        onTextField = { open ->
            _state.update {
                val session = if (open) it.tvInput.session + 1 else it.tvInput.session
                it.copy(tvInput = TvInput(open = open, session = session))
            }
        },
        onTvText = { text ->
            _state.update { it.copy(tvInput = it.tvInput.copy(open = true, text = text)) }
        },
        onError = { msg ->
            if (msg.contains("refused")) {
                _state.update { it.copy(pairingRefused = true) }
                toast("TV refused this remote — see Settings for how to fix it")
            }
        },
    )

    private fun closeRemote() {
        remoteAccepted = false
        socket.disconnect()
    }

    private fun requestAppList() = socket.requestInstalledApps()

    /**
     * Both the remote and the art channel can receive the TV's token; keep
     * whichever arrives so the Allow prompt is never needed again.
     */
    private fun tokenGranted(token: String) {
        val stored = _state.value.config.token
        if (token == stored) return
        viewModelScope.launch { settings.saveToken(token) }
        if (stored.isBlank()) toast("Paired with the TV")
    }

    val art = ArtController(
        context = app,
        scope = viewModelScope,
        target = {
            // Until the TV accepts the remote channel, opening the art channel too
            // would put a second Allow prompt on the TV. A stored token is no
            // proof of that: the TV can forget it.
            _state.value.config.takeIf {
                it.ip.isNotBlank() && it.clientName.isNotBlank() && remoteAccepted
            }?.let { ArtTarget(it.ip, it.token, it.clientName) }
        },
        onArtMode = { on -> _state.update { it.copy(artMode = on) } },
        onArtwork = { picture -> _state.update { it.copy(artwork = picture) } },
        artModeOn = { _state.value.artMode == true },
        toast = ::toast,
        onToken = ::tokenGranted,
    )

    val cast = CastController(app, viewModelScope, upnp) { _state.value.config.ip.takeIf { it.isNotBlank() } }

    private val volumeRequests = MutableSharedFlow<Int>(extraBufferCapacity = 64)
    private var pollJob: Job? = null
    /** While the user is dragging the slider, polling must not fight the thumb. */
    private var volumeTouchedAt = 0L
    /** Consecutive status polls the TV has not answered. */
    private var misses = 0
    private var scanJob: Job? = null
    /** TV address already searched for apps in this process. */
    private var autoScannedIp: String? = null

    private val catalog: List<String> by lazy {
        getApplication<Application>().resources.openRawResource(R.raw.tizen_app_ids)
            .bufferedReader()
            .useLines { lines -> lines.map { it.trim() }.filter(TvApp::isValidId).toList() }
    }

    init {
        viewModelScope.launch {
            settings.shelf.collect { shelf -> _state.update { it.copy(shelf = shelf) } }
        }
        viewModelScope.launch {
            settings.config.collect { cfg ->
                if (cfg.clientName.isBlank()) {
                    // First run mints a device-unique identity; an upgrade that
                    // already holds a token keeps the legacy bare name so the
                    // existing pairing stays valid.
                    settings.saveClientName(
                        if (cfg.token.isNotBlank()) CLIENT_NAME_BASE else mintClientName(),
                    )
                    return@collect // re-collected with the name set
                }
                val previous = _state.value.config
                _state.update { it.copy(config = cfg, loaded = true) }
                if (cfg.ip != previous.ip) {
                    startSearching()
                    art.reset()
                }
                // A token that just arrived on a live connection needs no
                // reconnect: the TV has already accepted this socket.
                val tokenOnly = cfg.ip == previous.ip && cfg.clientName == previous.clientName &&
                    _state.value.socketState == RemoteSocket.State.CONNECTED
                if (cfg.ip.isNotBlank() && !tokenOnly &&
                    (cfg.ip != previous.ip || cfg.token != previous.token || cfg.clientName != previous.clientName)
                ) {
                    closeRemote()
                    art.disconnect()
                    connectSocket()
                }
            }
        }
        // Conflate slider movements: only the latest value is sent, ~30ms apart.
        viewModelScope.launch {
            volumeRequests.collectLatest { v ->
                delay(30)
                withIp { ip -> upnp.setVolume(ip, v) }
            }
        }
    }

    fun onResume() {
        resumed = true
        // Pin every socket to Wi-Fi: with mobile data on and a LAN without
        // internet, Android's default network is cellular and nothing on the
        // LAN would ever answer. Fail loudly when there is no Wi-Fi at all.
        val onWifi = wifiNet.bindProcessToWifi()
        _state.update { it.copy(wifi = onWifi) }
        if (!onWifi) toast("Not on Wi-Fi — connect the phone to the TV's network")
        if (pollJob?.isActive == true) return
        startSearching()
        pollJob = viewModelScope.launch {
            while (true) {
                refreshStatus()
                // Retry quickly until the question "is it there?" is settled.
                delay(if (_state.value.searching) 1000 else 4000)
            }
        }
        connectSocket()
    }

    fun onPause() {
        pollJob?.cancel()
        pollJob = null
        resumed = false
        // While the TV's Allow prompt is open, hanging up would lose the token
        // it grants. That connection ends by itself: accepted or timed out.
        if (_state.value.socketState != RemoteSocket.State.CONNECTING) closeRemote()
        art.disconnect()
        wifiNet.unbindProcess()
    }

    private fun startSearching() {
        misses = 0
        _state.update { it.copy(reachable = false, searching = true) }
    }

    private suspend fun refreshStatus() {
        val ip = _state.value.config.ip.takeIf { it.isNotBlank() } ?: return
        val info = rest.deviceInfo(ip)
        if (ip != _state.value.config.ip) return
        misses = if (info == null) misses + 1 else 0
        // A single unanswered poll proves nothing; keep showing what we had.
        if (info == null && misses < MISSES_TO_GIVE_UP) return
        _state.update {
            it.copy(
                reachable = info != null,
                searching = false,
                powerState = info?.powerState ?: "off",
                artMode = if (info == null) null else it.artMode,
                activeAppId = if (info == null) null else it.activeAppId,
            )
        }
        // Opportunistically keep the MAC in sync for Wake-on-LAN.
        if (info != null && info.wifiMac.isNotBlank() && info.wifiMac != _state.value.config.mac) {
            settings.saveMac(info.wifiMac)
        }
        if (info != null) {
            art.poll()
            // Once per run, so apps installed since the last run show up.
            if (autoScannedIp != ip) {
                autoScannedIp = ip
                scanApps()
            }
            // One concurrent burst per poll: volume, mute, and the foreground
            // probes of the pinned apps.
            val pinned = _state.value.shelf.pinnedApps
            coroutineScope {
                val active = async {
                    pinned.map { app -> async { app.id.takeIf { rest.appVisible(ip, app.id) == true } } }
                        .awaitAll()
                        .firstNotNullOfOrNull { it }
                }
                val vol = upnp.getVolume(ip)
                val mute = if (vol != null) upnp.getMute(ip) else null
                val activeId = active.await()
                _state.update {
                    it.copy(
                        // The TV is reachable, so a UPnP failure here means the
                        // absolute-volume service refused us (observed: HTTP 401
                        // while unauthorized). Degrade to key stepping honestly
                        // instead of showing a slider that does nothing.
                        volumeControl = if (vol != null) VolumeControl.ABSOLUTE else VolumeControl.KEYS,
                        volume = if (System.currentTimeMillis() - volumeTouchedAt > 1500) vol ?: it.volume else it.volume,
                        muted = mute ?: it.muted,
                        activeAppId = activeId,
                    )
                }
            }
        }
    }

    private fun connectSocket() {
        val cfg = _state.value.config
        if (cfg.ip.isNotBlank() && cfg.clientName.isNotBlank()) {
            socket.ensureConnected(cfg.ip, cfg.token, cfg.clientName)
        }
    }

    private inline fun withIp(block: (String) -> Unit) {
        _state.value.config.ip.takeIf { it.isNotBlank() }?.let(block)
    }

    // ---- Controls -------------------------------------------------------

    fun sendKey(key: String) {
        connectSocket()
        socket.sendKey(key)
    }

    /** Press-and-hold: every "Press" must be followed by a "Release". */
    fun holdKey(key: String, down: Boolean) {
        // Never reconnect just to release: that would reopen a paused app's socket.
        if (down) connectSocket()
        socket.sendKey(key, if (down) "Press" else "Release")
    }

    /**
     * KEY_POWER on a Frame is an Art Mode toggle, verified both directions on
     * a 2024 LS03D: PowerState stays "on" throughout, and KEY_POWEROFF is a
     * silent no-op on this firmware. Deep standby is only reachable with a
     * physical long-press, so this button says what it really does.
     */
    fun toggleArtMode() {
        sendKey("KEY_POWER")
        viewModelScope.launch {
            // The toggle takes a moment; re-read state so the button label follows.
            delay(1500)
            art.poll()
            delay(2000)
            art.poll()
        }
    }

    /**
     * Wake-on-LAN for a TV that is genuinely powered off. Implemented to
     * spec (magic-packet burst, ports 9/7, broadcast + directed + unicast)
     * but NEVER observed waking this TV, because with Art Mode enabled a
     * Frame never enters deep standby from software. Requires the TV's
     * network standby ("Power On with Mobile") setting.
     */
    fun wakeTv() {
        viewModelScope.launch {
            val cfg = _state.value.config
            if (cfg.mac.isBlank()) {
                toast("No MAC configured for Wake-on-LAN")
                return@launch
            }
            toast("Sending Wake-on-LAN…")
            Wol.wake(cfg.mac, cfg.ip.takeIf { it.isNotBlank() })
            repeat(10) {
                delay(2000)
                refreshStatus()
                if (_state.value.reachable) {
                    toast("TV is awake")
                    connectSocket()
                    return@launch
                }
            }
            toast("TV did not answer — is network standby enabled?")
        }
    }

    fun setVolume(v: Int) {
        volumeTouchedAt = System.currentTimeMillis()
        _state.update { it.copy(volume = v) }
        volumeRequests.tryEmit(v)
    }

    fun volumeUp() = stepVolume(+1, "KEY_VOLUP")

    fun volumeDown() = stepVolume(-1, "KEY_VOLDOWN")

    private fun stepVolume(delta: Int, key: String) {
        val current = _state.value.volume
        if (_state.value.volumeControl == VolumeControl.ABSOLUTE && current != null) {
            setVolume((current + delta).coerceIn(0, 100))
        } else {
            sendKey(key)
        }
    }

    fun toggleMute() {
        if (_state.value.volumeControl == VolumeControl.KEYS) {
            sendKey("KEY_MUTE")
            _state.update { it.copy(muted = !it.muted) }
            return
        }
        viewModelScope.launch {
            val target = !_state.value.muted
            _state.update { it.copy(muted = target) }
            withIp { ip -> viewModelScope.launch { upnp.setMute(ip, target) } }
        }
    }

    fun movePointer(dx: Int, dy: Int) {
        connectSocket()
        socket.movePointer(dx, dy)
    }

    fun click() {
        connectSocket()
        socket.click()
    }

    fun sendText(text: String) {
        connectSocket()
        socket.sendText(text)
    }

    fun endText() {
        connectSocket()
        socket.endText()
    }

    /** Holding Power is what turns a Frame fully off; a tap only toggles Art Mode. */
    fun powerOff() {
        viewModelScope.launch {
            toast("Turning the TV off…")
            // The hold only counts from when the press reaches the TV.
            connectSocket()
            withTimeoutOrNull(4000) { _state.first { it.socketState == RemoteSocket.State.CONNECTED } }
                ?: return@launch toast("The TV did not answer")
            holdKey("KEY_POWER", down = true)
            try {
                delay(POWER_HOLD_MS)
            } finally {
                holdKey("KEY_POWER", down = false)
            }
        }
    }

    private var inputJob: Job? = null

    /**
     * The TV ignores direct HDMI keys but its generic HDMI key steps through
     * the inputs, so reach port [number] by stepping from the home screen.
     */
    fun goToInput(number: Int) {
        inputJob?.cancel()
        inputJob = viewModelScope.launch {
            sendKey("KEY_HOME")
            repeat(number) {
                delay(INPUT_STEP_MS)
                sendKey("KEY_HDMI")
            }
        }
    }

    fun renameInput(number: Int, name: String) {
        viewModelScope.launch { settings.saveInputName(number, name) }
    }

    fun setPadPicture(choice: PadPicture) {
        viewModelScope.launch { settings.savePadPicture(choice) }
    }

    // ---- Sharing --------------------------------------------------------

    fun share(item: Shared?) {
        _state.update { it.copy(shared = item) }
    }

    fun closeApp(app: TvApp) {
        viewModelScope.launch {
            val ip = _state.value.config.ip.takeIf { it.isNotBlank() } ?: return@launch
            toast(if (rest.closeApp(ip, app.id)) "Closed ${app.name}" else "Could not close ${app.name}")
        }
    }

    // ---- Apps -----------------------------------------------------------

    fun launchApp(app: TvApp) {
        viewModelScope.launch {
            val ip = _state.value.config.ip.takeIf { it.isNotBlank() } ?: return@launch
            val ok = rest.launchApp(ip, app.id)
            if (!ok) {
                // Firmware fallback: launch over the remote WebSocket.
                connectSocket()
                socket.launchApp(app.id, if (app.deepLink) "DEEP_LINK" else "NATIVE_LAUNCH")
            }
            toast("Launching ${app.name}…")
        }
    }

    /**
     * Finds the TV's apps two ways at once: asks for the list over the
     * WebSocket (answered only by some firmwares, merged in as it arrives),
     * and asks about every catalog and already-known id over REST.
     */
    fun scanApps() {
        val ip = _state.value.config.ip.takeIf { it.isNotBlank() } ?: return
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            _state.update { it.copy(scanningApps = true) }
            try {
                connectSocket()
                socket.requestInstalledApps()
                val ids = (catalog + _state.value.shelf.apps.map { it.id }).distinct()
                val permits = Semaphore(4)
                val results = coroutineScope {
                    ids.map { id -> async { id to permits.withPermit { rest.lookupApp(ip, id) } } }.awaitAll()
                }.toMap()
                if (_state.value.config.ip != ip) return@launch
                val found = results.values.filterIsInstance<AppLookup.Found>().map { it.app }
                settings.updateApps { known ->
                    // Drop only what the TV positively denies; keep the rest,
                    // including apps outside the catalog from the WebSocket list.
                    val kept = known.filter { results[it.id] != AppLookup.Missing || it.id in listedIds }
                    val keptIds = kept.map { it.id }.toSet()
                    kept + found.filter { it.id !in keptIds }
                }
                if (found.isEmpty() && results.values.all { it == AppLookup.Unknown }) {
                    toast("The TV did not answer the app search")
                }
            } finally {
                _state.update { it.copy(scanningApps = false) }
            }
        }
    }

    fun addAppById(id: String) {
        val appId = id.trim()
        val ip = _state.value.config.ip.takeIf { it.isNotBlank() } ?: return
        if (!TvApp.isValidId(appId)) {
            toast("That is not a valid app ID")
            return
        }
        viewModelScope.launch {
            when (val result = rest.lookupApp(ip, appId)) {
                is AppLookup.Found -> {
                    settings.updateApps { known -> known + result.app }
                    toast("Added ${result.app.name}")
                }
                AppLookup.Missing -> toast("The TV has no app with that ID")
                AppLookup.Unknown -> toast("The TV did not answer")
            }
        }
    }

    fun togglePin(app: TvApp) {
        viewModelScope.launch { settings.togglePin(app.id) }
    }

    // ---- Setup ----------------------------------------------------------

    fun discover() {
        viewModelScope.launch {
            _state.update { it.copy(discovering = true, discovered = emptyList(), discoveryError = null) }
            val result = ssdp.discover()
            _state.update {
                it.copy(discovering = false, discovered = result.tvs, discoveryError = result.error)
            }
        }
    }

    fun selectTv(tv: DiscoveredTv) {
        viewModelScope.launch {
            settings.saveTv(tv.ip, tv.mac, tv.name.ifBlank { tv.modelName })
        }
    }

    fun saveManual(ip: String, mac: String) {
        viewModelScope.launch {
            val info = rest.deviceInfo(ip)
            val name = info?.name?.ifBlank { null } ?: "Samsung TV"
            val resolvedMac = mac.ifBlank { info?.wifiMac ?: "" }
            settings.saveTv(ip, resolvedMac, name)
            if (info == null) toast("Saved, but the TV did not answer on $ip")
        }
    }

    /**
     * Recovery action: mint a NEW client identity, drop the stored token and
     * reconnect. Once a Samsung TV has denied a client name it refuses that
     * name silently forever — reconnecting under the same identity never
     * prompts again. A fresh name is a fresh device, so the TV shows its
     * Allow prompt and we end PAIRED, not unpaired.
     */
    fun refreshPairing() {
        viewModelScope.launch {
            settings.saveClientName(mintClientName())
            settings.clearToken()
            delay(150) // let the config collector observe the changes
            closeRemote()
            art.disconnect()
            _state.update { it.copy(pairingRefused = false) }
            connectSocket()
            toast("Look at the TV — accept the Allow prompt")
        }
    }

    /** Destructive-only variant: clears the token and stays disconnected. */
    fun forgetPairing() {
        viewModelScope.launch {
            settings.clearToken()
            closeRemote()
            toast("Pairing token cleared")
        }
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            _state.update { it.copy(diagRunning = true) }
            val cfg = _state.value.config
            val wifi = wifiNet.wifiNetwork() != null
            var restR = "skipped — no TV configured"
            var upnpR = restR
            var wsR = restR
            if (cfg.ip.isNotBlank()) {
                val t0 = System.currentTimeMillis()
                val info = rest.deviceInfo(cfg.ip)
                restR = if (info != null)
                    "ok — PowerState ${info.powerState} (${System.currentTimeMillis() - t0} ms)"
                else "FAILED — ${rest.lastError ?: "no response"}"
                val t1 = System.currentTimeMillis()
                val vol = upnp.getVolume(cfg.ip)
                upnpR = if (vol != null)
                    "ok — volume $vol (${System.currentTimeMillis() - t1} ms)"
                else "FAILED — ${upnp.lastError ?: "no response"}"
                wsR = WsProbe.test(cfg.ip, cfg.token, cfg.clientName.ifBlank { CLIENT_NAME_BASE })
            }
            val sd = ssdp.discover()
            val ssdpR = sd.error ?: "ok — found ${sd.tvs.joinToString { "${it.name} (${it.ip})" }}"
            _state.update {
                it.copy(
                    diagRunning = false,
                    diag = DiagReport(
                        wifi = wifi,
                        ip = cfg.ip,
                        mac = cfg.mac,
                        paired = cfg.token.isNotBlank(),
                        rest = restR,
                        upnp = upnpR,
                        ws = wsR,
                        ssdp = ssdpR,
                    ),
                )
            }
        }
    }

    private fun toast(msg: String) {
        _state.update { it.copy(toast = msg) }
    }

    fun consumeToast() {
        _state.update { it.copy(toast = null) }
    }

    override fun onCleared() {
        socket.disconnect()
        art.disconnect()
    }
}
