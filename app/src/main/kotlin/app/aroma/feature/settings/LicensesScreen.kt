package app.aroma.feature.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class License(val component: String, val license: String, val asset: String)

private fun underApache(component: String) = License(component, "Apache License 2.0", "licenses/Apache-2.0.txt")

private val licenses =
    listOf(
        License("Literata", "SIL Open Font License 1.1", "licenses/OFL-Literata.txt"),
        License("Mona Sans", "SIL Open Font License 1.1", "licenses/OFL-MonaSans.txt"),
        underApache("Android Jetpack (AndroidX, Compose, Room, WorkManager)"),
        underApache("Kotlin, kotlinx.coroutines, kotlinx.serialization"),
        underApache("OkHttp, Okio, Retrofit"),
        underApache("Coil, Accompanist"),
        underApache("Anthropic Java SDK, Jackson, OpenTelemetry"),
        License("jsoup", "MIT License", "licenses/MIT-jsoup.txt"),
        License("Protocol Buffers", "BSD 3-Clause License", "licenses/BSD-ProtocolBuffers.txt"),
        License("Public Suffix List", "Mozilla Public License 2.0", "licenses/MPL-PublicSuffixList.txt"),
    )

@Composable
internal fun LicensesScreen(onBack: (() -> Unit)?) {
    var opened by rememberSaveable { mutableStateOf<Int?>(null) }
    TopicPage(SettingsTopic.Licenses, onBack) {
        Group(title = null, first = true) {
            licenses.forEachIndexed { index, item ->
                if (index > 0) Separator()
                SettingsRow(title = item.component, description = item.license, onClick = { opened = index })
            }
        }
    }
    opened?.let { LicenseDialog(licenses[it], onDismiss = { opened = null }) }
}

@Composable
private fun LicenseDialog(license: License, onDismiss: () -> Unit) {
    val assets = LocalResources.current.assets
    val text by produceState<String?>(null, license) {
        value = withContext(Dispatchers.IO) { assets.open(license.asset).bufferedReader().use { reflow(it.readText()) } }
    }
    val shown = text ?: return
    AromaAlertDialog(
        onDismiss = onDismiss,
        title = license.component,
        confirmLabel = stringResource(R.string.action_close),
        onConfirm = onDismiss,
        dismissLabel = null,
        content = {
            Text(shown, style = AromaTheme.type.bodySmall, modifier = Modifier.verticalScroll(rememberScrollState()))
        },
    )
}

private fun reflow(text: String): String =
    text
        .split(Regex("""\n\s*\n"""))
        .map { paragraph -> paragraph.lines().map(String::trim).filter { line -> line.any { it != '-' } } }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n") { lines ->
            val heading = lines.first().takeIf { lines.size > 1 && it.length <= 24 && it.none(Char::isLowerCase) }
            if (heading != null) heading + "\n" + lines.drop(1).joinToString(" ") else lines.joinToString(" ")
        }
