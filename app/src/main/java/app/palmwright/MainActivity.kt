package app.palmwright

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.palmwright.run.ServerState
import app.palmwright.ui.Button
import app.palmwright.ui.ChangesScreen
import app.palmwright.ui.FileScreen
import app.palmwright.ui.FilesScreen
import app.palmwright.ui.Home
import app.palmwright.ui.Place
import app.palmwright.ui.SettingsScreen
import app.palmwright.ui.ShellScreen
import app.palmwright.ui.Text
import app.palmwright.ui.Theme
import app.palmwright.ui.ThreadScreen
import app.palmwright.ui.Tone
import app.palmwright.ui.Type
import app.palmwright.ui.colors
import app.palmwright.ui.shimmer
import app.palmwright.ui.tap
import kotlinx.coroutines.delay
import java.util.concurrent.CancellationException

class MainActivity : ComponentActivity() {
    private var wanted by mutableStateOf<Place?>(null)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        if (b == null) take(intent)
        setContent { Theme(app.settings.appearance) { Main(app, wanted) { wanted = null } } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent) }
    override fun onStart() { super.onStart(); app.visible = true; app.linux.takeIf { it.ready }?.names() }
    override fun onStop() { super.onStop(); app.visible = false }

    private fun take(i: Intent) {
        i.getStringExtra("thread")?.let { wanted = Place.Chat(it, null) }
        if (i.action == Intent.ACTION_SEND) i.getStringExtra(Intent.EXTRA_TEXT)?.let { wanted = Place.Chat(null, null, it) }
        if (BuildConfig.DEBUG) i.getStringExtra("engine")?.let { if (it != app.settings.engine) { app.settings.engine = it; app.server.restart() } }
    }
}

@Composable
private fun Main(app: App, wanted: Place?, onTaken: () -> Unit) {
    val c = colors
    val stack = rememberSaveable(saver = listSaver(save = { it.map(Place::text) }, restore = { it.map(Place::of).toMutableStateList() })) { mutableStateListOf<Place>(Place.Home) }
    val holder = rememberSaveableStateHolder()
    var forward by remember { mutableStateOf(true) }
    fun go(p: Place) { forward = true; stack += p }
    fun back() { if (stack.size > 1) { forward = false; holder.removeState(stack.removeAt(stack.size - 1).text) } }
    LaunchedEffect(wanted) { wanted?.let { p -> if (stack.last() != p) { while (stack.size > 1) stack.removeAt(stack.size - 1); go(p) }; onTaken() } }

    // The screen follows the finger while the user goes back.
    val pull = remember { Animatable(0f) }
    PredictiveBackHandler(stack.size > 1) { progress ->
        try { progress.collect { pull.snapTo(it.progress) }; back(); pull.snapTo(0f) } catch (e: CancellationException) { pull.animateTo(0f); throw e }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(app.server.state is ServerState.Ready) { if (app.server.state is ServerState.Ready && !app.settings.welcomed && Build.VERSION.SDK_INT >= 33) { app.settings.welcomed = true; delay(600); ask.launch(Manifest.permission.POST_NOTIFICATIONS) } }

    Box(Modifier.fillMaxSize().background(c.screen)) {
        AnimatedContent(stack.last(), Modifier.graphicsLayer { val p = pull.value; translationX = p * 90; scaleX = 1 - 0.06f * p; scaleY = 1 - 0.06f * p; shape = RoundedCornerShape(32.dp * p); clip = p > 0 }, transitionSpec = {
            val t = tween<Float>(230); val s = tween<androidx.compose.ui.unit.IntOffset>(260, easing = androidx.compose.animation.core.FastOutSlowInEasing)
            if (forward) (slideInHorizontally(s) { it / 5 } + fadeIn(t)) togetherWith (slideOutHorizontally(s) { -it / 10 } + fadeOut(tween(120)))
            else (slideInHorizontally(s) { -it / 10 } + fadeIn(t)) togetherWith (slideOutHorizontally(s) { it / 5 } + fadeOut(tween(120)))
        }, label = "place", contentKey = { if (it is Place.Chat) "chat${it.key}" else it.text }) { p ->
            holder.SaveableStateProvider(p.text) {
                when (p) {
                    Place.Home -> Home(app, { go(Place.Chat(it, null)) }, { go(Place.Chat(null, it)) }, { go(Place.Settings) })
                    is Place.Chat -> ThreadScreen(app, p.id, p.folder, p.start, ::back, { id -> stack[stack.size - 1] = Place.Chat(id, null, key = p.key) }, ::go)
                    is Place.Files -> FilesScreen(app, p.folder, ::back) { go(Place.File(p.folder, it)) }
                    is Place.File -> FileScreen(app, p.folder, p.path, ::back)
                    is Place.Changes -> ChangesScreen(app, p.id, ::back) { f -> app.store.threads[p.id]?.let { go(Place.File(it.folder, f)) } }
                    is Place.Shell -> ShellScreen(app, p.folder, ::back)
                    Place.Settings -> SettingsScreen(app, ::back) { go(Place.Shell("/root")) }
                }
            }
        }
        val state = app.server.state
        AnimatedVisibility(state is ServerState.Unpacking, enter = fadeIn(), exit = fadeOut(tween(350))) { Welcome((state as? ServerState.Unpacking)?.done ?: 1f) }

        val notice = app.store.notice
        LaunchedEffect(notice) { if (notice != null) { delay(4500); if (app.store.notice === notice) app.store.notice = null } }
        AnimatedVisibility(notice != null, Modifier.align(Alignment.TopCenter).statusBarsPadding(), slideInVertically { -it } + fadeIn(), slideOutVertically { -it } + fadeOut()) {
            val shown = remember { notice }
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).shadow(20.dp, RoundedCornerShape(16.dp)).tap(RoundedCornerShape(16.dp), back = c.raised) { app.store.notice = null }.border(1.dp, c.edge, RoundedCornerShape(16.dp)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Text(shown?.text.orEmpty(), Modifier.weight(1f).padding(vertical = 5.dp), Type.small, lines = 5)
                shown?.action?.let { Button(it, tone = Tone.Plain, small = true) { shown.run(); app.store.notice = null } }
            }
        }
    }
}

/** Shown once, while the Linux system is unpacked. */
@Composable
private fun Welcome(done: Float) {
    val c = colors
    val part by animateFloatAsState(done, label = "done")
    Column(Modifier.fillMaxSize().background(c.screen).tap(RoundedCornerShape(0.dp), scale = 1f, enabled = false) {}, Arrangement.Center, Alignment.CenterHorizontally) {
        app.palmwright.ui.Wordmark()
        Text("Your own agent, on your own device", Modifier.padding(top = 10.dp, bottom = 34.dp), Type.body, c.soft)
        Box(Modifier.width(190.dp).height(4.dp).clip(CircleShape).background(c.edge)) { Box(Modifier.fillMaxWidth(part).height(4.dp).clip(CircleShape).background(c.accent)) }
        Text("Setting up Linux", Modifier.padding(top = 14.dp).shimmer(), Type.label, c.faint)
    }
}
