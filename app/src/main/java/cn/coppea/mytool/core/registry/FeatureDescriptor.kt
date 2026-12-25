package cn.coppea.mytool.core.registry

data class FeatureDescriptor(
    val id: FeatureId,
    val title: String,
    val subtitle: String,
    val iconName: String,
    val accentColor: Long,
    val plannedPhase: String,
    val usageFacts: List<Pair<String, String>>,
)
