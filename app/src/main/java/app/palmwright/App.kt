package app.palmwright

import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.palmwright.data.Settings
import app.palmwright.data.Store
import app.palmwright.run.Chips
import app.palmwright.run.Linux
import app.palmwright.run.Offer
import app.palmwright.run.Server
import app.palmwright.run.WorkService
import app.palmwright.ui.Tex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var settings: Settings
    lateinit var linux: Linux
    lateinit var store: Store
    lateinit var server: Server
    lateinit var engine: Chips
    /** Whether the user looks at the app now. */
    var visible = false
        set(v) { field = v; rest(); if (v && settings.share) WorkService.share(this) }
    /** Why other apps cannot reach the model, though they may. */
    var shareWhy by mutableStateOf<String?>(null)
        private set
    /** Let other apps on this device use the model, or no longer, as the settings say. Android cuts off apps that nobody sees, so a
     * notification stays as long as they may. */
    fun share() {
        store.share(if (settings.share) Settings.SHARED else 0, settings.shareKey) { shareWhy = it }
        if (settings.share && visible) WorkService.share(this)
    }
    /** How much memory the engine leaves to other apps, and how long it stays without a question. */
    private fun rest() {
        val works = store.threads.values.any { it.running }
        val dark = !getSystemService(PowerManager::class.java).isInteractive // Then no other app needs the memory yet.
        store.rest(if (visible || dark) 1500 else 3000, if (works) null else if (visible) 600 else if (dark) 180 else 45)
    }

    /** Tell the settings which models are here. Without one they name the first that could be. */
    fun listModels() { settings.own = engine.models.ifEmpty { engine.known.take(1) } }
    /** Fetch a model, and use it if it is the first. */
    fun fetch(o: Offer) {
        val shelf = engine.shelf ?: return
        shelf.fetch(o) {
            val first = engine.models.size == 1; listModels()
            // The bridge has to hear which engine other apps mean, see Server.run. Nobody can be waiting for an answer yet.
            if (first && settings.phone != o.ref) { settings.phone = o.ref; server.restart() }
        }
        WorkService.share(this)
    }
    fun remove(o: Offer) {
        if (store.engine.state != "idle" || !engine.release(o.ref.id)) { store.notice = Store.Notice("The model is answering a question. Try again after it"); return }
        engine.shelf?.remove(o) { listModels() }
    }

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        linux = Linux(this)
        store = Store(scope)
        engine = Chips(this, scope).also(Chips::start)
        listModels()
        server = Server(this, scope, settings, linux, engine) { store.connect(it); if (settings.share) share() }
        store.onWork = { thread, running -> WorkService.update(this, thread, running); if (!running && !visible) rest() }
        server.start()
        scope.launch(Dispatchers.Default) { Tex.load(this@App) }
    }
}
val Context.app get() = applicationContext as App
