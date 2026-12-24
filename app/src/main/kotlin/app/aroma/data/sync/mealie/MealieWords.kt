package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed
import app.aroma.data.AromaError.ImportFailed
import app.aroma.data.sync.ImportStep
import java.util.Locale

/** What Mealie says while it imports, in English and German as its versions from 3.13 on word it. */
internal object MealieWords {
    fun step(message: String): ImportStep? = Steps[key(message)]

    /** An error Aroma does not know is shown in Mealie's words. */
    fun error(message: String?): AromaError = Errors[key(message.orEmpty())]?.invoke() ?: ImportFailed(detail = message?.trim()?.ifEmpty { null })

    private fun key(message: String): String = message.trim().trimEnd('.', '…', ' ').lowercase(Locale.ROOT)

    private fun <T> table(vararg meanings: Pair<T, List<String>>): Map<String, T> =
        meanings.flatMap { (meaning, messages) -> messages.map { key(it) to meaning } }.toMap()

    private val Steps: Map<String, ImportStep> =
        table(
            ImportStep.LoadingPage to
                listOf("Fetching webpage", "Webseite wird abgerufen", "Downloading video", "Video wird heruntergeladen"),
            ImportStep.ReadingRecipe to
                listOf(
                    "Extracting recipe data",
                    "Entpacken von Rezeptdaten",
                    "Rezeptdaten werden extrahiert",
                    "Reading source with AI",
                    "Lese Quelle mit KI",
                    "Quelle wird mit KI ausgelesen",
                    "Transcribing audio with AI",
                    "Transkribiere Audio mit KI",
                    "Audio wird mit KI transkribiert",
                    "Creating recipe",
                    "Rezept erstellen",
                    "Rezept wird erstellt",
                    "Creating recipe with AI",
                    "Erstelle Rezept mit KI",
                    "Creating recipe from webpage data",
                    "Erstelle Rezept aus Website-Daten",
                    "Rezept wird aus Webseitendaten erstellt",
                    "Creating recipe from transcript with AI",
                    "Erstelle Rezept aus Transkript mit KI",
                    "Rezept wird mit KI aus dem Transkript erstellt",
                    "Adding step details",
                    "Schrittdetails werden ergänzt",
                    "Organizing recipe",
                    "Rezept organisieren",
                    "Rezept wird strukturiert",
                ),
            ImportStep.ReadingPhotos to listOf("Reading images with AI", "Lese Bilder mit KI", "Bilder werden mit KI ausgelesen"),
            ImportStep.Translating to listOf("Translating recipe", "Rezept wird übersetzt"),
            ImportStep.AddingPhoto to listOf("Downloading image", "Bild wird heruntergeladen"),
        )

    private val Errors: Map<String, () -> AromaError> =
        table(
            { ImportFailed() } to
                listOf(
                    "BAD_RECIPE_DATA",
                    "NO_RECIPE_DATA",
                    "Recipe creation failed",
                    "No recipe was found in the provided source",
                    "Es wurde kein Rezept in der angegebenen Quelle gefunden",
                    "The AI provider did not return a recipe",
                    "Der KI-Anbieter hat kein Rezept zurückgegeben",
                    "Unable to read any content from the provided source",
                    "Es können keine Inhalte von der angegebenen Quelle extrahiert werden",
                    "Aus der angegebenen Quelle konnten keine Inhalte extrahiert werden",
                    "No content, images, or URL were provided",
                    "Keine Inhalte, Bilder oder URL angegeben",
                ),
            { ImportFailed(ImportFailed.Reason.PageUnreachable) } to listOf("CONNECTION_ERROR"),
            { ImportFailed(ImportFailed.Reason.VideoUnavailable) } to
                listOf(
                    "Unable to download the video. It may be private, removed, or from an unsupported site",
                    "Das Video kann nicht heruntergeladen werden. Es kann privat, entfernt oder von einer nicht unterstützten Seite sein",
                    "Das Video konnte nicht heruntergeladen werden. Möglicherweise ist es privat, wurde entfernt oder stammt von einer " +
                        "nicht unterstützten Seite",
                ),
            { AiFailed(AiFailed.Reason.Busy) } to
                listOf(
                    "The AI provider was unable to complete the request. Please try again",
                    "Der KI-Anbieter konnte die Anfrage nicht abschließen. Bitte versuche es erneut",
                    "Der KI-Provider konnte die Anfrage nicht abschließen. Bitte versuche es erneut",
                    "Der KI-Provider konnte die Anfrage nicht abschließen. Bitte versuchen Sie es erneut",
                ),
            { AiFailed(AiFailed.Reason.Limit) } to
                listOf(
                    "The AI provider is rate limiting requests. Please wait a moment and try again",
                    "Der KI-Anbieter begrenzt die Anfragen. Bitte warte einen Moment und versuche es erneut",
                    "Der KI-Anbieter limitiert die Anfragen. Bitte warten Sie einen Moment und versuchen es erneut",
                ),
            { AiFailed(AiFailed.Reason.Off) } to
                listOf(
                    "AI services are not enabled",
                    "KI-Dienste sind nicht aktiviert",
                    "AI image services are not enabled",
                    "KI-Bilddienste sind nicht aktiviert",
                ),
            { AromaError.Unknown() } to
                listOf(
                    "Something went wrong while creating the recipe. Please try again",
                    "Beim Erstellen des Rezepts ist etwas schiefgelaufen. Bitte versuche es erneut",
                    "Beim Erstellen des Rezepts ist etwas schiefgelaufen. Bitte versuchen Sie es erneut",
                ),
        )
}
