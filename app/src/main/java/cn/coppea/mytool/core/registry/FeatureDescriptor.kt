package cn.coppea.mytool.core.registry

data class FeatureDescriptor(
    val id: FeatureId,
    val title: String,
    val subtitle: String,
    val iconName: String,
    val defaultSpan: Int = 1,
)
