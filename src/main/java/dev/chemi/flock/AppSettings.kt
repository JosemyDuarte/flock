package dev.chemi.flock

import kotlinx.serialization.Serializable

/**
 * Settings that span screens. [order] and [hidden] hold screen ids; ids of screens that no longer
 * exist are ignored, and screens missing from [order] follow it in registry order. [current] is the
 * screen Flock reopens on.
 */
@Serializable
data class AppSettings(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
    val current: String? = null,
)

/** One screen as the app settings list it. */
data class ScreenSlot(val id: String, val visible: Boolean)

/** All of [registry] in the user's order, hidden ones included. */
fun AppSettings.arrange(registry: List<String>): List<ScreenSlot> {
    val known = order.filter { it in registry }.distinct()
    return (known + (registry - known.toSet())).map { ScreenSlot(it, it !in hidden) }
}

/** The ids of [registry] to swipe through, in order. Never empty while [registry] isn't. */
fun AppSettings.visible(registry: List<String>): List<String> {
    val shown = arrange(registry).filter { it.visible }.map { it.id }
    return shown.ifEmpty { registry.take(1) }
}

/** Moves [id] by [steps] places (negative is earlier) within the full order. */
fun AppSettings.moved(id: String, steps: Int, registry: List<String>): AppSettings {
    val ids = arrange(registry).map { it.id }.toMutableList()
    val from = ids.indexOf(id)
    if (from < 0) return this
    ids.add((from + steps).coerceIn(0, ids.size - 1), ids.removeAt(from))
    return copy(order = ids)
}

/** Shows or hides [id]. Hiding the last visible screen is refused, so one always shows. */
fun AppSettings.withVisible(id: String, visible: Boolean, registry: List<String>): AppSettings {
    if (visible) return copy(hidden = hidden - id)
    val othersShown = arrange(registry).any { it.visible && it.id != id }
    return if (othersShown) copy(hidden = hidden + id) else this
}
