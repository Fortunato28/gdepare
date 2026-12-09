package dev.anton.finance

import android.os.Bundle
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import android.graphics.Color
import dev.anton.finance.ui.FinanceNavHost
import dev.anton.finance.ui.theme.FinanceTheme

class MainActivity : ComponentActivity() {
    /** Screen requested by a notification ("camera", "payments"); consumed by the nav host. */
    private val destination = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        destination.value = intent.getStringExtra(EXTRA_DESTINATION)
    }

    override fun onStart() {
        super.onStart()
        // Opening the app (also from the background): products still without a category get another try,
        // e.g. after a run that was stopped halfway. Cheap when there is nothing to do.
        val c = (application as FinanceApp).container
        c.appScope.launch { c.startersReady.await(); runCatching { c.autoCategorizer.run() } }
        c.retryStaleDownloads()
        // The notification listener may have been dropped by Android while the process lived on.
        dev.anton.finance.wallet.WalletListenerService.ensureConnected(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Starter category names follow the app language (my own names stay).
        val app = application as FinanceApp
        val lang = dev.anton.finance.data.StarterNames.langOf(resources.configuration.locales[0])
        app.container.appScope.launch {
            runCatching { dev.anton.finance.data.StarterNames.apply(app.container.database.openHelper.writableDatabase, lang) }
        }
        app.container.developerNews.relocalize(dev.anton.finance.news.DeveloperNews.language(this))
        if (savedInstanceState == null) {
            destination.value = intent.getStringExtra(EXTRA_DESTINATION)
                // Fresh launch: the camera first if chosen in Settings (Expenses stays underneath, one back away).
                ?: if ((application as FinanceApp).container.appSettings.startOnCamera) DEST_CAMERA else null
        }
        setContent {
            val container = (application as FinanceApp).container
            val privacy by container.privacy.collectAsState()
            androidx.compose.runtime.CompositionLocalProvider(
                dev.anton.finance.ui.LocalPrivacy provides privacy,
                dev.anton.finance.ui.LocalPrivacyToggle provides container::setPrivacy,
            ) {
            val scale by container.uiScale.collectAsState()
            val mode by container.themeMode.collectAsState()
            val dark = when (mode) {
                dev.anton.finance.ui.theme.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                dev.anton.finance.ui.theme.ThemeMode.DARK -> true
                dev.anton.finance.ui.theme.ThemeMode.LIGHT -> false
            }
            // System bar icons follow the app's theme, not the phone's.
            androidx.compose.runtime.LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            val base = androidx.compose.ui.platform.LocalDensity.current
            // Display size: scales dp and sp together, like Android's own "screen zoom", but for this app only.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(base.density * scale, base.fontScale),
            ) {
            FinanceTheme(dark = dark) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val intro by container.showIntro.collectAsState()
                    if (intro) {
                        dev.anton.finance.ui.onboarding.OnboardingScreen(onDone = { container.setIntroShown(true) })
                    } else {
                        FinanceNavHost(destination = destination, onDestinationHandled = { destination.value = null })
                    }
                }
            }
            }
            }
        }
    }

    companion object {
        const val EXTRA_DESTINATION = "destination"
        const val DEST_CAMERA = "camera"
        const val DEST_PAYMENTS = "payments"
        const val DEST_NEWS = "news"
        const val DEST_RECEIPT_PREFIX = "receipt:"
    }
}
