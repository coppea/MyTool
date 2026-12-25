package cn.coppea.mytool.core.navigation

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface AppRoute {
    @Serializable
    @SerialName("home")
    data object Home : AppRoute

    @Serializable
    @SerialName("feature")
    data class Feature(val featureKey: String) : AppRoute

    @Serializable
    @SerialName("feature_settings")
    data class FeatureSettings(val featureKey: String) : AppRoute

    @Serializable
    @SerialName("subs_editor")
    data class SubsEditor(val itemId: String? = null) : AppRoute

    @Serializable
    @SerialName("bili_detail")
    data class BiliDetail(val bv: String, val p: Int = 1) : AppRoute
}
