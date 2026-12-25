package cn.coppea.mytool.core.registry

object FeatureRegistry {
    const val MIN_SPAN = 1
    const val MAX_SPAN = 2

    val all: List<FeatureDescriptor> = listOf(
        FeatureDescriptor(
            id = FeatureId.SUBS,
            title = "订阅管理",
            subtitle = "到期与收支",
            iconName = "wallet",
            defaultSpan = 2,
        ),
        FeatureDescriptor(
            id = FeatureId.BILI,
            title = "B 站总结",
            subtitle = "视频摘要",
            iconName = "tv",
        ),
        FeatureDescriptor(
            id = FeatureId.GHPIC,
            title = "图传",
            subtitle = "图片托管",
            iconName = "image",
        ),
        FeatureDescriptor(
            id = FeatureId.MAIL,
            title = "邮件追踪",
            subtitle = "阅读回执",
            iconName = "mail",
        ),
        FeatureDescriptor(
            id = FeatureId.SURL,
            title = "短链",
            subtitle = "网址缩短",
            iconName = "link",
        ),
        FeatureDescriptor(
            id = FeatureId.GIST,
            title = "Gist",
            subtitle = "代码片段",
            iconName = "code",
        ),
        FeatureDescriptor(
            id = FeatureId.SUBCONV,
            title = "订阅转换",
            subtitle = "离线解析",
            iconName = "repeat",
        ),
    )

    private val byKeyMap: Map<String, FeatureDescriptor> = all.associateBy { it.id.key }

    fun byKey(key: String): FeatureDescriptor? = byKeyMap[key]

    fun resolveOrder(savedKeys: List<String>): List<FeatureDescriptor> {
        val seen = LinkedHashSet<String>()
        val resolved = ArrayList<FeatureDescriptor>(all.size)
        for (key in savedKeys) {
            if (!seen.add(key)) continue
            val descriptor = byKeyMap[key] ?: continue
            resolved.add(descriptor)
        }
        for (descriptor in all) {
            if (seen.add(descriptor.id.key)) {
                resolved.add(descriptor)
            }
        }
        return resolved
    }

    fun resolveSpans(savedSpans: Map<String, Int>): Map<String, Int> {
        val resolved = LinkedHashMap<String, Int>(all.size)
        for (descriptor in all) {
            val raw = savedSpans[descriptor.id.key] ?: descriptor.defaultSpan
            resolved[descriptor.id.key] = raw.coerceIn(MIN_SPAN, MAX_SPAN)
        }
        return resolved
    }
}
