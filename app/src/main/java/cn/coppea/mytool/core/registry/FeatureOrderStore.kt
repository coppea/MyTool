package cn.coppea.mytool.core.registry

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FeatureOrderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _order = MutableStateFlow(loadOrder())
    val order: StateFlow<List<FeatureDescriptor>> = _order.asStateFlow()

    private val _spans = MutableStateFlow(loadSpans())
    val spans: StateFlow<Map<String, Int>> = _spans.asStateFlow()

    fun move(fromIndex: Int, toIndex: Int) {
        val current = _order.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return
        }
        val updated = current.toMutableList().apply {
            add(toIndex, removeAt(fromIndex))
        }
        _order.value = updated
        prefs.edit()
            .putString(KEY_ORDER, updated.joinToString(",") { it.id.key })
            .apply()
    }

    fun setSpan(id: FeatureId, span: Int) {
        val clamped = span.coerceIn(FeatureRegistry.MIN_SPAN, FeatureRegistry.MAX_SPAN)
        val current = _spans.value
        if (current[id.key] == clamped) return
        val updated = current.toMutableMap().apply {
            put(id.key, clamped)
        }
        _spans.value = updated
        prefs.edit()
            .putString(
                KEY_SPANS,
                updated.entries.joinToString(",") { (key, value) -> "$key:$value" },
            )
            .apply()
    }

    private fun loadOrder(): List<FeatureDescriptor> {
        val raw = prefs.getString(KEY_ORDER, null).orEmpty()
        val keys = if (raw.isBlank()) emptyList() else raw.split(",")
        return FeatureRegistry.resolveOrder(keys)
    }

    private fun loadSpans(): Map<String, Int> {
        val raw = prefs.getString(KEY_SPANS, null).orEmpty()
        if (raw.isBlank()) return FeatureRegistry.resolveSpans(emptyMap())
        val parsed = LinkedHashMap<String, Int>()
        for (entry in raw.split(",")) {
            val parts = entry.split(":")
            if (parts.size != 2) continue
            val value = parts[1].toIntOrNull() ?: continue
            parsed[parts[0]] = value
        }
        return FeatureRegistry.resolveSpans(parsed)
    }

    private companion object {
        const val PREFS_NAME = "mytool_home_order"
        const val KEY_ORDER = "feature_keys"
        const val KEY_SPANS = "feature_spans"
    }
}
