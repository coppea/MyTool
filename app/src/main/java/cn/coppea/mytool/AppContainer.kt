package cn.coppea.mytool

import android.content.Context
import cn.coppea.mytool.core.network.HttpClientFactory
import cn.coppea.mytool.core.registry.FeatureOrderStore
import cn.coppea.mytool.core.security.AndroidKeystoreSecretStore
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.ui.ClipboardHelper
import cn.coppea.mytool.feature.ghpic.GhpicClient
import cn.coppea.mytool.feature.ghpic.GhpicImageProcessor
import cn.coppea.mytool.feature.ghpic.GhpicStore
import cn.coppea.mytool.feature.ghpic.SharedPrefsGhpicHistoryStorage
import cn.coppea.mytool.feature.mail.MailClient
import cn.coppea.mytool.feature.mail.MailStore
import cn.coppea.mytool.feature.subs.SubsClient
import cn.coppea.mytool.feature.subs.SubsStore
import cn.coppea.mytool.feature.surl.SurlClient
import cn.coppea.mytool.feature.surl.SurlStore
import coil.ImageLoader
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val featureOrderStore: FeatureOrderStore = FeatureOrderStore(appContext)
    val secretStore: SecretStore = AndroidKeystoreSecretStore(appContext)
    val clipboardHelper: ClipboardHelper = ClipboardHelper(appContext)
    val httpClient: OkHttpClient = HttpClientFactory.createDefaultClient()
    val imageLoader: ImageLoader = ImageLoader.Builder(appContext)
        .okHttpClient { httpClient }
        .crossfade(true)
        .build()
    val ghpicImageProcessor: GhpicImageProcessor = GhpicImageProcessor(appContext)
    val ghpicStore: GhpicStore = GhpicStore(
        secretStore = secretStore,
        api = GhpicClient(httpClient),
        historyStorage = SharedPrefsGhpicHistoryStorage(appContext),
    )
    val mailStore: MailStore = MailStore(secretStore, MailClient(httpClient))
    val surlStore: SurlStore = SurlStore(secretStore, SurlClient(httpClient))
    val subsStore: SubsStore = SubsStore(secretStore, SubsClient(httpClient))
}
