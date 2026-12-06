package com.marvinformatics.frameremote

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.content.IntentCompat
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.marvinformatics.frameremote.ui.AppsScreen
import com.marvinformatics.frameremote.ui.ArtScreen
import com.marvinformatics.frameremote.ui.CastScreen
import com.marvinformatics.frameremote.ui.ShareDialog
import com.marvinformatics.frameremote.ui.DiagnosticsScreen
import com.marvinformatics.frameremote.ui.FrameRemoteTheme
import com.marvinformatics.frameremote.ui.RemoteScreen
import com.marvinformatics.frameremote.ui.SettingsScreen
import com.marvinformatics.frameremote.bluetooth.BluetoothMouse

private enum class Screen { Remote, Apps, Art, Cast, Settings, Diagnostics }

class MainActivity : ComponentActivity() {

    private val vm: TvViewModel by viewModels()
    private val mouse by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) BluetoothMouse(this) else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A recreated activity still carries the intent it was started with.
        if (savedInstanceState == null) receive(intent)
        setContent {
            FrameRemoteTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    App(vm, mouse)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type ?: return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (uri != null && uri.scheme == "content") {
            vm.share(Shared.Media(uri, mime))
        } else {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val url = Regex("https?://\\S+").find(text)?.value
            if (url != null) vm.share(Shared.Link(url))
        }
    }

    /**
     * The phone's volume keys drive the TV while it answers; holding one
     * repeats. Otherwise they keep working on the phone.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isVolumeKey(keyCode) && vm.state.value.reachable) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) vm.volumeUp() else vm.volumeDown()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        (isVolumeKey(keyCode) && vm.state.value.reachable) || super.onKeyUp(keyCode, event)

    private fun isVolumeKey(keyCode: Int) =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) mouse?.onStart()
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) mouse?.onStop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }

    override fun onPause() {
        super.onPause()
        vm.onPause()
    }
}

@Composable
private fun App(vm: TvViewModel, mouse: BluetoothMouse?) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Survives rotation/config change/process-death restore.
    var screen by rememberSaveable { mutableStateOf(Screen.Remote) }

    // System back mirrors the on-screen back arrows: Diagnostics -> Settings,
    // Settings -> Remote, and from the Remote screen it exits normally. On an
    // unconfigured app the Settings screen IS the home screen (there is no
    // remote to return to), so back exits from there rather than trapping the
    // user — except Diagnostics, which still returns to Settings.
    val backGoesSomewhere = when (screen) {
        Screen.Diagnostics -> true
        Screen.Settings -> state.config.isConfigured
        Screen.Apps, Screen.Art, Screen.Cast -> true
        Screen.Remote -> false
    }
    BackHandler(enabled = backGoesSomewhere) {
        screen = if (screen == Screen.Diagnostics) Screen.Settings else Screen.Remote
    }

    LaunchedEffect(state.toast) {
        state.toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            vm.consumeToast()
        }
    }

    if (!state.loaded) return

    state.shared?.let { item ->
        if (state.config.isConfigured) {
            ShareDialog(vm, item, onCast = { screen = Screen.Cast }, onArt = { screen = Screen.Art })
        }
    }

    when {
        screen == Screen.Diagnostics ->
            DiagnosticsScreen(vm, state, onClose = { screen = Screen.Settings })
        !state.config.isConfigured || screen == Screen.Settings ->
            SettingsScreen(
                vm,
                state,
                onClose = { screen = Screen.Remote },
                onOpenDiagnostics = { screen = Screen.Diagnostics },
            )
        screen == Screen.Art ->
            ArtScreen(vm, state, onClose = { screen = Screen.Remote })
        screen == Screen.Cast ->
            CastScreen(vm, onClose = { screen = Screen.Remote })
        screen == Screen.Apps ->
            AppsScreen(vm, state, onClose = { screen = Screen.Remote })
        else ->
            RemoteScreen(
                vm,
                state,
                mouse,
                onOpenSettings = { screen = Screen.Settings },
                onOpenApps = { screen = Screen.Apps },
                onOpenArt = { screen = Screen.Art },
                onOpenCast = { screen = Screen.Cast },
            )
    }
}
