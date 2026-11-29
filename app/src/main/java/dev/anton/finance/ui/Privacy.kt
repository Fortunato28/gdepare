package dev.anton.finance.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Settings
import dev.anton.finance.R

/** Privacy mode (eye icon): when true, every amount in the app is blurred. */
val LocalPrivacy = compositionLocalOf { false }

/** Switches privacy mode app-wide (provided by MainActivity). */
val LocalPrivacyToggle = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** Put on every Text that shows money. */
fun Modifier.privateAmount(): Modifier = composed {
    if (LocalPrivacy.current) this.blur(10.dp, BlurredEdgeTreatment.Unbounded) else this
}

/** Card details (last digits, the account's Wallet match text): shown as "••••" in privacy mode. */
@Composable
fun privateCard(text: String): String = if (LocalPrivacy.current) "••••" else text

/** The eye button: put in the top bar of every screen that shows money. Same switch everywhere. */
@Composable
fun PrivacyButton() {
    val hidden = LocalPrivacy.current
    val toggle = LocalPrivacyToggle.current
    IconButton(onClick = { toggle(!hidden) }) {
        Icon(
            painterResource(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye),
            contentDescription = stringResource(if (hidden) R.string.show_amounts else R.string.hide_amounts),
        )
    }
}

/** Opens Settings (provided by the nav host). */
val LocalOpenSettings = staticCompositionLocalOf<() -> Unit> { {} }

/** Gear in the top bar of every main tab: settings are always one tap away. */
@Composable
fun SettingsButton() {
    val open = LocalOpenSettings.current
    IconButton(onClick = open) {
        Icon(androidx.compose.material.icons.Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
    }
}
