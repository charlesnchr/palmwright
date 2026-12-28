package app.palmwright.run

import app.palmwright.data.ModelRef

/** A model on this device's own AI chip: [Engine] on a MediaTek, [Snapdragon] on a Snapdragon. */
interface Chip {
    /** Whether this device has all that it needs. */
    val here: Boolean
    /** The models that lie on this device, the one for new threads first. */
    val models: List<ModelRef>
    /** All models that it could run, whether they are here or not. */
    val known: List<ModelRef> get() = models
    /** Where to get them, if the app can. */
    val shelf: Shelf? get() = null
    /** Let go of a model before its file is deleted. False if it is answering a question. */
    fun release(id: String) = true
    /** Tokens that it holds. */
    val room: Int
    /** What the settings say about it. */
    val about: String
    val address: String
    val secret: String
    /** The last lines that it wrote, for when something goes wrong. */
    val log: ArrayDeque<String>
    fun start()
}
