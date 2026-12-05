package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.place

/** What goes to the AI at [setup], as the user is told before it first does: to a service, with their key, or to their Mealie. */
@Composable
fun aiDisclosure(setup: AiSetup): String =
    if (setup.provider == AiProvider.Mealie) {
        stringResource(R.string.ai_disclose_message_mealie, setup.host ?: setup.address)
    } else {
        stringResource(R.string.ai_disclose_message, setup.place())
    }
