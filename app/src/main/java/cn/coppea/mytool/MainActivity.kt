package cn.coppea.mytool

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ui.feice.mochi.utils.mochiEnableEdgeToEdge

class MainActivity : ComponentActivity() {
    private val container by lazy { AppContainer(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        mochiEnableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)
        setContent {
            MyToolsApp(container = container)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val fromExtra = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            ?.take(AppContainer.MAX_SHARED_TEXT_CHARS)
            ?.toString()
            ?.trim()
            .orEmpty()
        val fromClip = if (fromExtra.isEmpty()) {
            intent.clipData
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.text
                ?.take(AppContainer.MAX_SHARED_TEXT_CHARS)
                ?.toString()
                ?.trim()
                .orEmpty()
        } else {
            ""
        }
        val shared = fromExtra.ifEmpty { fromClip }
        if (shared.isNotEmpty()) {
            container.publishSharedText(shared)
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.clipData = null
        }
    }
}
