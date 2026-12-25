package cn.coppea.mytool.feature.subs

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.serialization.Serializable

enum class SubsKind(val wire: String, val label: String) {
    MEMBER("member", "会员"),
    INFRA("infra", "主机"),
    DOMAIN("domain", "域名"),
    INSURANCE("insurance", "商险"),
    OTHER("other", "其他");

    companion object {
        fun fromWire(value: String?): SubsKind =
            entries.firstOrNull { it.wire == value } ?: OTHER
    }
}

enum class SubsDirection(val wire: String, val label: String) {
    EXPENSE("expense", "支出"),
    INCOME("income", "收入");

    companion object {
        fun fromWire(value: String?): SubsDirection =
            entries.firstOrNull { it.wire == value } ?: EXPENSE
    }
}

enum class SubsUnit(val wire: String, val label: String, val approxDays: Double) {
    DAY("day", "天", 1.0),
    WEEK("week", "周", 7.0),
    MONTH("month", "月", 30.4375),
    YEAR("year", "年", 365.25);

    companion object {
        fun fromWire(value: String?): SubsUnit =
            entries.firstOrNull { it.wire == value } ?: YEAR
    }
}

@Serializable
data class SubsField(
    val k: String,
    val v: String,
)

@Serializable
data class SubsItem(
    val id: String,
    val name: String,
    val kind: String = SubsKind.MEMBER.wire,
    val direction: String = SubsDirection.EXPENSE.wire,
    val price: Double = 0.0,
    val every: Int = 1,
    val unit: String = SubsUnit.YEAR.wire,
    val once: Boolean = false,
    val startAt: String = "",
    val nextAt: String,
    val fields: List<SubsField> = emptyList(),
    val avatar: String = "",
    val color: String = "",
    val rateFrom: String = "",
    val rateUntil: String = "",
    val nextPrice: Double? = null,
    val autoRenew: Boolean = false,
    val icon: String = "",
    val createdAt: Long = 0L,
)

@Serializable
data class SubsLedgerDoc(
    val v: Int = 1,
    val rev: Int = 0,
    val updatedAt: String? = null,
    val items: List<SubsItem> = emptyList(),
)

@Serializable
data class SubsPutRequest(
    val baseRev: Int,
    val items: List<SubsItem>,
)

@Serializable
data class SubsPutResponse(
    val rev: Int,
    val updatedAt: String? = null,
)

@Serializable
data class SubsErrorEnvelope(
    val error: SubsErrorBody? = null,
    val rev: Int? = null,
)

@Serializable
data class SubsErrorBody(
    val code: String = "",
    val message: String = "",
)

data class SubsConfig(
    val base: String = "",
    val apiToken: String = "",
) {
    val normalizedBase: String
        get() = BaseUrl.parse(base, strict = true).origin

    val isReady: Boolean
        get() = normalizedBase.isNotBlank() && apiToken.isNotBlank()
}

class SubsApiException(
    message: String,
    val code: String = "",
    val status: Int = 0,
    val serverRev: Int? = null,
) : RuntimeException(message)

data class SubsUiState(
    val config: SubsConfig = SubsConfig(),
    val configError: String? = null,
    val rev: Int = 0,
    val updatedAt: String? = null,
    val items: List<SubsItem> = emptyList(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
)
