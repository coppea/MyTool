package cn.coppea.mytool.core.registry

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class FeatureOrderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _order = MutableStateFlow(loadOrder())
    val order: StateFlow<List<FeatureDescriptor>> = _order.asStateFlow()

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

    private fun loadOrder(): List<FeatureDescriptor> {
        val raw = prefs.getString(KEY_ORDER, null).orEmpty()
        val keys = if (raw.isBlank()) emptyList() else raw.split(",")
        return FeatureRegistry.resolveOrder(keys)
    }

    private companion object {
        const val PREFS_NAME = "mytool_home_order"
        const val KEY_ORDER = "feature_keys"
    }
}
