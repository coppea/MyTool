package cn.coppea.mytool.core.registry

object FeatureRegistry {
    val all: List<FeatureDescriptor> = listOf(
        FeatureDescriptor(
            id = FeatureId.SUBS,
            title = "订阅管理",
            subtitle = "到期与收支",
            iconName = "credit-card",
            accentColor = 0xFF3949AB,
            plannedPhase = "阶段 2 迁移：滚轮日期、配色、底部面板与日历写入",
            usageFacts = listOf(
                "数据存放" to "由你在设置中填写自有后端地址与凭据",
                "凭据隔离" to "仅读取 subs 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.BILI,
            title = "B 站总结",
            subtitle = "转写与摘要",
            iconName = "tv",
            accentColor = 0xFFE91E63,
            plannedPhase = "阶段 4 迁移：原生分享接收、SSE 进度卡与 Markdown",
            usageFacts = listOf(
                "数据存放" to "后端地址与可选凭据全部由设置页填写",
                "凭据隔离" to "仅读取 bili 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.GHPIC,
            title = "图传",
            subtitle = "图床上传",
            iconName = "image",
            accentColor = 0xFF00897B,
            plannedPhase = "阶段 3 迁移：PhotoPicker、WebP 压缩与灯箱预览",
            usageFacts = listOf(
                "传输目标" to "由你在设置中填写目标仓库与 Token",
                "凭据隔离" to "仅读取 ghpic 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.MAIL,
            title = "邮件追踪",
            subtitle = "打开回执",
            iconName = "mail",
            accentColor = 0xFF1E88E5,
            plannedPhase = "阶段 3 迁移：追踪像素、打开记录与忽略名单",
            usageFacts = listOf(
                "后端地址" to "应用内不内置任何服务域名",
                "凭据隔离" to "仅读取 mail 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.SURL,
            title = "短链",
            subtitle = "一键缩短",
            iconName = "link",
            accentColor = 0xFF5E35B1,
            plannedPhase = "阶段 1 迁移：生成短链、历史列表与删除",
            usageFacts = listOf(
                "鉴权方式" to "Bearer Token 存本机 Android Keystore",
                "凭据隔离" to "仅读取 surl 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.GIST,
            title = "Gist",
            subtitle = "代码编辑",
            iconName = "file-code",
            accentColor = 0xFF455A64,
            plannedPhase = "阶段 4 迁移：Sora Editor 高亮编辑与乐观锁保存",
            usageFacts = listOf(
                "编辑引擎" to "阶段 4 接入 Sora Editor 语法高亮",
                "凭据隔离" to "仅读取 gist 命名空间下的加密密钥",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
        ),
        FeatureDescriptor(
            id = FeatureId.SUBCONV,
            title = "订阅转换",
            subtitle = "离线解析",
            iconName = "shuffle",
            accentColor = 0xFFFB8C00,
            plannedPhase = "阶段 1 迁移：纯离线解析与日志查看器",
            usageFacts = listOf(
                "网络策略" to "纯本地离线运行，节点信息不离开本机",
                "凭据隔离" to "仅读取 subconv 命名空间（通常无需密钥）",
                "当前阶段" to "阶段 0 占位页，可在此测试 Keystore 隔离存取",
            ),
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
}
