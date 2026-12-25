package cn.coppea.mytool.feature.surl

import cn.coppea.mytool.core.network.BaseUrl
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SurlLink(
    val slug: String,
    val url: String,
    val note: String = "",
    @SerialName("created_at")
    val createdAt: String = "",
)

@Serializable
data class SurlListResponse(
    val items: List<SurlLink> = emptyList(),
    @SerialName("next_cursor")
    val nextCursor: String? = null,
)

@Serializable
data class SurlCreateRequest(
    val url: String,
    val slug: String = "",
    val note: String = "",
)

@Serializable
data class SurlErrorEnvelope(
    val error: SurlErrorBody? = null,
)

@Serializable
data class SurlErrorBody(
    val code: String = "",
    val message: String = "",
)

data class SurlConfig(
    val base: String = "",
    val apiToken: String = "",
) {
    val normalizedBase: String
        get() = BaseUrl.normalize(base)

    val isReady: Boolean
        get() = normalizedBase.isNotBlank() && apiToken.isNotBlank()

    fun shortUrlOf(slug: String): String =
        if (normalizedBase.isBlank()) "" else "$normalizedBase/$slug"
}

class SurlApiException(
    message: String,
    val code: String = "",
    val status: Int = 0,
) : RuntimeException(message)

data class SurlUiState(
    val config: SurlConfig = SurlConfig(),
    val configError: String? = null,
    val items: List<SurlLink> = emptyList(),
    val nextCursor: String? = null,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val creating: Boolean = false,
    val listError: String? = null,
    val lastCreated: SurlLink? = null,
)
