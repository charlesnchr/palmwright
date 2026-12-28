package app.palmwright.data

import android.app.UiModeManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import app.palmwright.ui.Appearance

/** An engine elsewhere that speaks the usual chat API. */
data class Remote(val url: String, val key: String, val model: String, val context: Int) {
    val name get() = model.substringAfterLast('/')
}

class Settings(context: Context) {
    private val modes = context.getSystemService(UiModeManager::class.java)
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun <T> kept(first: T, write: (T) -> Unit) = object {
        private var state by mutableStateOf(first)
        operator fun getValue(a: Any?, b: Any?) = state
        operator fun setValue(a: Any?, b: Any?, v: T) { state = v; write(v) }
    }
    private fun text(key: String, first: String) = kept(store.getString(key, first)!!) { store.edit { putString(key, it) } }
    private fun flag(key: String, first: Boolean) = kept(store.getBoolean(key, first)) { store.edit { putBoolean(key, it) } }

    private var look by text("look", "System")
    var appearance: Appearance get() = Appearance.entries.firstOrNull { it.name == look } ?: Appearance.System; set(v) { look = v.name; night() }
    /** Android's own parts, such as the splash screen, follow the app's look. */
    fun night() = modes.setApplicationNightMode(when (appearance) { Appearance.System -> UiModeManager.MODE_NIGHT_AUTO; Appearance.Light -> UiModeManager.MODE_NIGHT_NO; Appearance.Dark -> UiModeManager.MODE_NIGHT_YES })
    /** Where the engine for the phone's own chip listens, if somebody has started one outside of this app. */
    var engine by text("engine", ENGINE)
    var engineSecret by text("engine.secret", "")
    var exaKey by text("exa", "")
    var think by flag("think", false)
    var ask by flag("ask", false)
    var welcomed by flag("welcomed", false)
    var notify by flag("notify", true)
    /** Whether other apps may use the model, see App.share. */
    var share by flag("share", false)
    private var shareText by text("share.key", "")
    val shareKey: String get() = shareText.ifEmpty { ByteArray(20).also(java.security.SecureRandom()::nextBytes).joinToString("", "pk-") { "%02x".format(it) }.also { shareText = it } }
    private var remoteText by text("remote", "")
    var remote: Remote?
        get() = remoteText.split('\n').takeIf { it.size == 4 && it[0].isNotBlank() && it[2].isNotBlank() }?.let { Remote(it[0], it[1], it[2], it[3].toIntOrNull() ?: 32768) }
        set(v) { remoteText = v?.let { listOf(it.url, it.key, it.model, it.context).joinToString("\n") }.orEmpty() }
    /** Which of the two new threads use. */
    var useRemote by flag("remote.use", false)

    /** The models on this device's own chip, and which of them new threads use. */
    var own by mutableStateOf(listOf(PHONE))
    private var ownId by text("own", "")
    var phone: ModelRef get() = own.firstOrNull { it.id == ownId } ?: own[0]; set(v) { ownId = v.id }
    /** What to call this device. */
    val device = if (context.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone"
    val models: List<ModelRef> get() = own + listOfNotNull(remote?.let { ModelRef("server", it.model, it.name) })
    val model: ModelRef get() = models.last().takeIf { useRemote && it.provider == "server" } ?: phone
    fun draft() = Draft(think = think, ask = ask, model = model)

    companion object {
        /** Tokens that the engine on the phone holds. */
        const val CONTEXT = 32768
        const val ENGINE = "127.0.0.1:4190"
        /** Where other apps find the model, if the user lets them. */
        const val SHARED = 4180
        val PHONE = ModelRef("phone", "qwen4", "Engine")
    }
}
