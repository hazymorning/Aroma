package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.place

/** Shown before the first request to an AI, so the cook knows where the data goes. */
@Composable
@ReadOnlyComposable
fun aiDisclosure(setup: AiSetup): String =
    if (setup.provider == AiProvider.Mealie) {
        stringResource(R.string.ai_disclose_message_mealie, setup.host ?: setup.address)
    } else {
        stringResource(R.string.ai_disclose_message, setup.place())
    }
