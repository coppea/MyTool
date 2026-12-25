package cn.coppea.mytool

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import cn.coppea.mytool.core.network.HttpClientFactory
import cn.coppea.mytool.core.registry.FeatureOrderStore
import cn.coppea.mytool.core.security.AndroidKeystoreSecretStore
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.feature.bili.BiliClient
import cn.coppea.mytool.feature.bili.BiliStore
import cn.coppea.mytool.feature.bili.SharedPrefsBiliLocalStorage
import cn.coppea.mytool.feature.ghpic.GhpicClient
import cn.coppea.mytool.feature.ghpic.GhpicImageProcessor
import cn.coppea.mytool.feature.ghpic.GhpicStore
import cn.coppea.mytool.feature.ghpic.SharedPrefsGhpicHistoryStorage
import cn.coppea.mytool.feature.gist.GistClient
import cn.coppea.mytool.feature.gist.GistStore
import cn.coppea.mytool.feature.mail.MailClient
import cn.coppea.mytool.feature.mail.MailStore
import cn.coppea.mytool.feature.subs.SubsClient
import cn.coppea.mytool.feature.subs.SubsStore
import cn.coppea.mytool.feature.surl.SurlClient
import cn.coppea.mytool.feature.surl.SurlStore
import cn.coppea.mytool.feature.update.SharedPrefsUpdateLocalPrefs
import cn.coppea.mytool.feature.update.SystemApkDownloader
import cn.coppea.mytool.feature.update.UpdateClient
import cn.coppea.mytool.feature.update.UpdateStore
import coil.ImageLoader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicLong

data class SharedTextEvent(
    val id: Long,
    val text: String,
)

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val nextSharedEventId = AtomicLong(1L)
    private val _sharedEvents = MutableStateFlow<SharedTextEvent?>(null)
    val sharedEvents: StateFlow<SharedTextEvent?> = _sharedEvents.asStateFlow()

    val featureOrderStore: FeatureOrderStore = FeatureOrderStore(appContext)
    val secretStore: SecretStore = AndroidKeystoreSecretStore(appContext)
    val clipboardHelper: ClipboardHelper = ClipboardHelper(appContext)
    val httpClient: OkHttpClient = HttpClientFactory.createDefaultClient()
    val imageLoader: ImageLoader = ImageLoader.Builder(appContext)
        .okHttpClient { httpClient }
        .crossfade(true)
        .build()
    val biliStore: BiliStore = BiliStore(
        secretStore = secretStore,
        api = BiliClient(httpClient),
        storage = SharedPrefsBiliLocalStorage(appContext),
    )
    val ghpicImageProcessor: GhpicImageProcessor = GhpicImageProcessor(appContext)
    val ghpicStore: GhpicStore = GhpicStore(
        secretStore = secretStore,
        api = GhpicClient(httpClient),
        historyStorage = SharedPrefsGhpicHistoryStorage(appContext),
    )
    val gistStore: GistStore = GistStore(secretStore, GistClient(httpClient))
    val mailStore: MailStore = MailStore(secretStore, MailClient(httpClient))
    val surlStore: SurlStore = SurlStore(secretStore, SurlClient(httpClient))
    val subsStore: SubsStore = SubsStore(secretStore, SubsClient(httpClient))
    private val appVersion: Pair<String, Int> = readAppVersion(appContext)
    val updateStore: UpdateStore = UpdateStore(
        secretStore = secretStore,
        api = UpdateClient(httpClient),
        downloader = SystemApkDownloader(appContext),
        prefs = SharedPrefsUpdateLocalPrefs(appContext),
        localTag = appVersion.first,
        localVersionCode = appVersion.second,
    )

    private fun readAppVersion(context: Context): Pair<String, Int> {
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
        val rawName = pkgInfo?.versionName?.trim().orEmpty().ifEmpty { "1.00" }
        val tag = if (rawName.startsWith("V", ignoreCase = true)) rawName else "V$rawName"
        val code = pkgInfo?.let { PackageInfoCompat.getLongVersionCode(it).toInt() } ?: 1
        return tag to code
    }

    fun publishSharedText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _sharedEvents.value = SharedTextEvent(nextSharedEventId.getAndIncrement(), clean)
    }

    fun consumeSharedText(id: Long) {
        val current = _sharedEvents.value ?: return
        if (current.id == id) {
            _sharedEvents.value = null
        }
    }
}
