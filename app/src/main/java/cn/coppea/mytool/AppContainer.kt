package cn.coppea.mytool

import android.content.Context
import cn.coppea.mytool.core.network.HttpClientFactory
import cn.coppea.mytool.core.registry.FeatureOrderStore
import cn.coppea.mytool.core.security.AndroidKeystoreSecretStore
import cn.coppea.mytool.core.security.SecretStore
import cn.coppea.mytool.core.theme.AppearanceStore
import cn.coppea.mytool.core.ui.ClipboardHelper
import okhttp3.OkHttpClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val appearanceStore: AppearanceStore = AppearanceStore(appContext)
    val featureOrderStore: FeatureOrderStore = FeatureOrderStore(appContext)
    val secretStore: SecretStore = AndroidKeystoreSecretStore(appContext)
    val clipboardHelper: ClipboardHelper = ClipboardHelper(appContext)
    val httpClient: OkHttpClient = HttpClientFactory.createDefaultClient()
}
