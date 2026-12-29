package app.palmwright.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import app.palmwright.App
import app.palmwright.run.Fetch
import app.palmwright.run.Offer

/** The models for this device: get them, stop, go on, and delete them. */
@Composable
fun ModelsSheet(app: App, onClose: () -> Unit) = Sheet(onClose, "Models for this ${app.settings.device}", true) {
    val shelf = app.engine.shelf ?: return@Sheet
    val metered = remember { shelf.metered }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp)) {
        Text("They come from Hugging Face and then run without a network. A download goes on while you use other apps." + if (metered) " You are on a connection that may cost money." else "", style = Type.small, color = if (metered) colors.warn else colors.soft)
        for (o in shelf.offers) Entry(app, o)
    }
}

@Composable
private fun Entry(app: App, o: Offer) = Card(Modifier.fillMaxWidth()) {
    val c = colors
    val shelf = app.engine.shelf!!
    val f = shelf.fetches[o.file]
    val here = shelf.file(o) != null
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(o.ref.name, Modifier.weight(1f), Type.item)
            Text("%.1f GB".format(o.bytes / 1e9), style = Type.label, color = c.faint)
        }
        Text("${o.ref.note.removePrefix("On this device. ")}. Takes " + (if (o.memory > 0) "up to ${o.memory} GB of memory" else "most of the memory"), style = Type.small, color = c.soft)
        val poor = shelf.memory < o.least
        if (app.engine.small?.slow(o.ref) == true) Text("Slow on this ${app.settings.device}, because it runs on the processor", style = Type.small, color = c.warn)
        if (!here && poor) Text("This ${app.settings.device} has ${shelf.memory} GB of memory. That is probably too little", style = Type.small, color = c.warn)
        Text("Licence: ${o.licence}", style = Type.tiny, color = c.faint)
        val done = (f as? Fetch.Running)?.done ?: if (f == Fetch.Checking) o.bytes else shelf.kept(o)
        if (!here && done > 0) Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.edge)) { Box(Modifier.fillMaxWidth((done.toFloat() / o.bytes).coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(if (f == null || f is Fetch.Failed) c.faint else c.accent)) }
        if (f is Fetch.Failed) Text(f.why, style = Type.small, color = c.bad)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                here -> {
                    Icon(Icons.Check, 16.dp, c.good); Text(if (shelf.mine(o)) "On this ${app.settings.device}" else "Put here by a computer", Modifier.weight(1f), Type.small, c.good)
                    if (shelf.mine(o)) Button(if (sure) "Really delete" else "Delete", tone = if (sure) Tone.Bad else Tone.Plain, small = true) { if (!sure) sure = true else { sure = false; app.remove(o) } }
                }
                f is Fetch.Running -> { Text("${100 * f.done / o.bytes}%", Modifier.weight(1f), Type.small, c.accent); Button("Stop", tone = Tone.Plain, small = true) { shelf.stop(o) } }
                f == Fetch.Checking -> Text("Checking the file", Modifier.weight(1f).shimmer(), Type.small, c.soft)
                done > 0 -> {
                    Text("Stopped at ${100 * done / o.bytes}%", Modifier.weight(1f), Type.small, c.soft)
                    Button("Delete", tone = Tone.Plain, small = true) { app.remove(o) }; Button("Go on", small = true) { app.fetch(o) }
                }
                else -> {
                    // 20 GB over a phone's contract can be a bad surprise.
                    val ask = shelf.metered && o.bytes > 5_000_000_000
                    if (ask && sure) Text("Without Wi-Fi?", Modifier.weight(1f), Type.small, c.warn) else Box(Modifier.weight(1f))
                    Button(if (ask && sure) "Get it all the same" else "Get", icon = Icons.Download, small = true) { if (ask && !sure) sure = true else { sure = false; app.fetch(o) } }
                }
            }
        }
    }
}
