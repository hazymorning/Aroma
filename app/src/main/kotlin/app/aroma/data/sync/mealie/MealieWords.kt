package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import java.util.Locale

/** A step of Mealie's import, as Mealie reports it while it works. */
enum class MealieStep {
    FetchingPage,
    ReadingRecipe,
    ReadingPhotos,
    DownloadingVideo,
    Transcribing,
    Building,
    Translating,
    LinkingSteps,
    Organizing,
    DownloadingImage,
}

/**
 * What Mealie's messages during an import say. Mealie sends them as words, already in the language
 * Aroma asks for (see [mealieLanguage]), and with no key, so Aroma tells them by their words, in
 * English and in German as Mealie 3.13 to 3.31 and its next version have them, and shows its own.
 * Words it has not seen tell nothing.
 */
object MealieWords {
    /** The step Mealie's progress [message] tells of, or null. */
    fun step(message: String): MealieStep? = Steps[key(message)]

    /** What went wrong, as Mealie's error [message] tells it, or null. */
    fun error(message: String): AromaError? = Errors[key(message)]?.invoke()

    /** "Rezept wird übersetzt..." and "rezept wird übersetzt" are the same words. */
    private fun key(message: String): String = message.trim().trimEnd('.', '…', ' ').lowercase(Locale.ROOT)

    private fun <T> table(vararg entries: Pair<List<String>, T>): Map<String, T> =
        entries.flatMap { (words, meaning) -> words.map { key(it) to meaning } }.toMap()

    private val Steps: Map<String, MealieStep> =
        table(
            listOf("Fetching webpage...", "Webseite wird abgerufen...") to MealieStep.FetchingPage,
            listOf(
                "Extracting recipe data...",
                "Entpacken von Rezeptdaten...",
                "Rezeptdaten werden extrahiert...",
                "Reading source with AI...",
                "Lese Quelle mit KI...",
                "Quelle wird mit KI ausgelesen...",
            ) to MealieStep.ReadingRecipe,
            listOf("Reading images with AI...", "Lese Bilder mit KI...", "Bilder werden mit KI ausgelesen...") to MealieStep.ReadingPhotos,
            listOf("Downloading video...", "Video wird heruntergeladen...") to MealieStep.DownloadingVideo,
            listOf("Transcribing audio with AI...", "Transkribiere Audio mit KI...", "Audio wird mit KI transkribiert...") to
                MealieStep.Transcribing,
            listOf(
                "Creating recipe...",
                "Rezept erstellen...",
                "Rezept wird erstellt...",
                "Creating recipe with AI...",
                "Erstelle Rezept mit KI...",
                "Creating recipe from webpage data...",
                "Erstelle Rezept aus Website-Daten...",
                "Rezept wird aus Webseitendaten erstellt...",
                "Creating recipe from transcript with AI...",
                "Erstelle Rezept aus Transkript mit KI...",
                "Rezept wird mit KI aus dem Transkript erstellt...",
            ) to MealieStep.Building,
            listOf("Translating recipe...", "Rezept wird übersetzt...") to MealieStep.Translating,
            listOf("Adding step details...", "Schrittdetails werden ergänzt...") to MealieStep.LinkingSteps,
            listOf("Organizing recipe...", "Rezept organisieren...", "Rezept wird strukturiert...") to MealieStep.Organizing,
            listOf("Downloading image...", "Bild wird heruntergeladen...") to MealieStep.DownloadingImage,
        )

    private val Errors: Map<String, () -> AromaError> =
        table(
            listOf(
                "No recipe was found in the provided source",
                "Es wurde kein Rezept in der angegebenen Quelle gefunden",
                "The AI provider did not return a recipe",
                "Der KI-Anbieter hat kein Rezept zurückgegeben",
                "Unable to read any content from the provided source",
                "Es können keine Inhalte von der angegebenen Quelle extrahiert werden",
                "Aus der angegebenen Quelle konnten keine Inhalte extrahiert werden",
                "No content, images, or URL were provided",
                "Keine Inhalte, Bilder oder URL angegeben",
            ) to { AromaError.ImportFailed(Reason.NoRecipe) },
            listOf(
                "The AI provider was unable to complete the request. Please try again",
                "Der KI-Anbieter konnte die Anfrage nicht abschließen. Bitte versuche es erneut",
                "Der KI-Provider konnte die Anfrage nicht abschließen. Bitte versuche es erneut",
                "Der KI-Provider konnte die Anfrage nicht abschließen. Bitte versuchen Sie es erneut",
            ) to { AromaError.AiFailed(AromaError.AiFailed.Reason.Busy) },
            listOf(
                "The AI provider is rate limiting requests. Please wait a moment and try again",
                "Der KI-Anbieter begrenzt die Anfragen. Bitte warte einen Moment und versuche es erneut",
                "Der KI-Anbieter limitiert die Anfragen. Bitte warten Sie einen Moment und versuchen es erneut",
            ) to { AromaError.AiFailed(AromaError.AiFailed.Reason.Limit) },
            listOf(
                "Unable to download the video. It may be private, removed, or from an unsupported site",
                "Das Video kann nicht heruntergeladen werden. Es kann privat, entfernt oder von einer nicht unterstützten Seite sein",
                "Das Video konnte nicht heruntergeladen werden. Möglicherweise ist es privat, wurde entfernt oder stammt von einer " +
                    "nicht unterstützten Seite",
            ) to { AromaError.ImportFailed(Reason.VideoUnavailable) },
            listOf(
                "AI services are not enabled",
                "KI-Dienste sind nicht aktiviert",
                "AI image services are not enabled",
                "KI-Bilddienste sind nicht aktiviert",
            ) to { AromaError.AiFailed(AromaError.AiFailed.Reason.Off) },
            listOf(
                "Something went wrong while creating the recipe. Please try again",
                "Beim Erstellen des Rezepts ist etwas schiefgelaufen. Bitte versuche es erneut",
                "Beim Erstellen des Rezepts ist etwas schiefgelaufen. Bitte versuchen Sie es erneut",
            ) to { AromaError.Unknown() },
        )
}
