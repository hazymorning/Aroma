# Aroma architecture

Aroma is local-first: the Room database and the photo folder on the phone are the source of truth.
There is no account and no Aroma server. The app goes online only for what the user asks for:
pages and posts they import, the AI they set up, their own Mealie if they connect one, and the
update check against GitHub releases. Mealie is a sync partner, never where the data lives.

## Modules

- **`core`**: the model (`core/model`) and text formats (`core/format`): amounts, units, times,
  Markdown and the pantry. No Android, storage or UI dependencies.
- **`data`**: storage and I/O: the database (`local`), repositories (`repository`), photos
  (`photo`), imports (`importer`), the AI (`ai`), backups (`backup`), the Mealie sync (`sync`), the
  dish being cooked (`cooking`), the reminder to rate a dish (`reminder`), the Keystore cipher
  (`secret`), settings (`settings`) and the update check (`update`).
- **`feature`**: screens and their view models. **`ui`**: components, theme and navigation (see
  [DESIGN.md](DESIGN.md)). **`widget`**: home screen widgets. **`timer`**: cooking timers.
- `AppContainer` creates the long-lived objects and hands them to screens and workers.

The model stays free of storage and UI, and Mealie's types stay inside `data/sync/mealie`. Only the
tables of the sync lie with the database. The rest of the app sees a server only through
`ServerSync` and `ServerImports`. Screens are built from `ui/components` and `ui/theme`, not from
each other's parts. The one exception is the AI rework in `feature/editor`, which the recipe page
starts and follows.

## Screens

Every view model builds on `AromaViewModel`. Changes go through `change`, which reports an error
instead of closing the app. What a page shows comes from `whileShown`: a page behind another one or
behind another app reads nothing, and shows what it had when it comes back. Cooking timers tick
outside the page's state, so each second redraws the timer and nothing else. Whether its page is
open also decides how a finished import or AI rework is reported: on the page, or with a
notification. Such a page stops following the job as soon as it is left, while other pages keep
reading for five more seconds.

A page that stays open asks for the day once a minute, because a wait until midnight stands still
while the phone sleeps. A page that closes itself waits until it is in front: while the user is
still going back to it, the page above would be closed in its place. A touch on a list cancels the
scroll that is running there, and with it the code that called it. What has to follow a scroll
therefore starts it separately and waits for it. Navigation reads the text "null" as no text, so a
route never holds words of the user in a value that may be missing. `CollectionKind` keeps its class
name, because navigation looks it up by that name.

## Data

One Room database holds recipes, organizers (categories, tags, tools), cookbooks, cooking history,
the meal plan, shopping lists with aisles, and the pantry. Schemas are exported to `app/schemas`.
`Migrations.kt` migrates the 1.1 database, which mirrored Mealie, and `MealieLegacyImport` moves
that mirror's recipes and lists into the local data on first start, keeping the Mealie connection.
A full-text index keeps search fast for thousands of recipes, and the line that shows where a word
was found comes from it too. Its amounts are written with a point in every language.

Classes in `core/model` are stored as they are, in columns, in the settings and in backups. A field
with a new name therefore needs a migration, and older backups must still be read. The pantry keeps
what it read from each recipe's ingredients. When `core/format` reads them differently,
`PantryRepository.FORMAT` goes up, so every recipe is read again.

Photos are re-encoded JPEGs in two sizes, which drops camera metadata such as location. They are
files already, so the picture loader keeps no copies of its own on disk. Settings live in DataStore,
including the optional name Home greets the user by; it never leaves the phone except in the user's
own backups. Writes happen off the main thread, and related writes share one transaction. Room's
upsert writes nothing, without an error, when a new row clashes with the unique name or Mealie id of
another row, so the other row has to give way first. On a full phone SQLite ends a transaction by
itself. Android then fails to end it a second time, and only that error arrives.

The dish being cooked and the cooking timers are stored beside the settings, so both go on after
Aroma was closed. Backups leave them out.

The editor stores a new recipe only once it is saved. Of a recipe that exists it writes only what
was changed in the form, because the sync, the menu or an AI rework may have changed the rest in the
meantime. A photo picked there is stored at once. If the recipe is not saved, the photo is deleted
when the app starts a day later.

Android reads no database row above 2 MB. Recipes of more than 100,000 letters are therefore not
imported. A recipe from Mealie that would fill such a row is not synced, and a backup that has one
counts as damaged. Keys and tokens are encrypted with the Keystore key `aroma_session`. Under
another name, those already stored could not be read any more.

## Reading texts

`core/format` finds amounts, units, times and foods in what people write. Where it matters, its
patterns name the digits and spaces they mean (`\p{Nd}`, `\p{Z}`), because `\d` and `\s` match more
on Android than in the tests. In texts from others a group repeats at most 99 times, since a very
long text would otherwise fill the stack. The emoji are written out as a table: Android knows them
as a class only since version 10, and newer tables leave out symbols that posts still use as
bullets.

## Imports

`RecipeImporter` reads a recipe from a web page's schema.org data (JSON-LD or Microdata), from a
pasted or shared text, or from a social media post's caption; photos need the AI. Pages are fetched
on the phone without running scripts, within size and time limits. WP Recipe Maker cards contribute
their ingredient group titles, which the JSON-LD omits, and a page's `og:image` stands in when the
data names no photo. Each import runs as background work (`RecipeImports`), survives leaving the
screen, reports its steps, and saves under the import's id so a re-run never saves twice.

Imports and AI reworks wait in one WorkManager queue. WorkManager takes at most 10 KB of input, so
the link and the text of an import lie in a file beside its photos. Cancelling a piece of work would
also cancel everything waiting behind it. Stopping an import therefore ends its run from the inside,
and a run that fails still reports success.

Instagram's page for embedding shows a caption only to programs that do not pose as a browser, so
Aroma gives its own name there. Pages of social networks are cut at 2 MB instead of refused, since
the link preview stands at their start.

The AI is off until set up: Claude via Anthropic's API, any OpenAI-compatible service (OpenAI,
Mistral, OpenRouter, Ollama, LM Studio, custom), or the AI of the connected Mealie. Keys are
encrypted with an Android Keystore key and sent only to the host they were entered for, so requests
to the AI follow no redirects. Aroma warns before sending one unencrypted outside the local network
and tells the user what goes to a service before its first request.

AI answers are parsed against a schema and bounded. A service that refuses the schema is asked once
more with the schema in words. Claude's answers are streamed, because mobile networks drop a
connection on which nothing arrives for a while. Cancelling an import ends its request at once;
otherwise the next import would have to wait for it. This is why Claude is asked through the
asynchronous client of Anthropic's library. An error about an unusable address or key is passed on
without its cause, whose text can hold the key.

Shared recipes are plain text that reads well in messengers and imports back losslessly.

## Backups

A backup is a ZIP with one folder per recipe (`recipe.json`, photo `full.jpg`), the Nextcloud
Cookbook layout that Mealie can import, plus `.aroma.json` for everything else. Backups run by hand
or on a schedule into a folder picked through the system file picker; the last five are kept.
`BackupLog` notes every backup written in full, of either kind, and a scheduled one that failed;
the settings and the backup page both show what it holds. Restore merges or replaces in one
transaction. It reads the file twice, first to check all of it and then to store one recipe after
the other, because those of a large collection may not fit into memory together. Two phones that
sync with one Mealie have the same recipes under different ids, so a merge also finds them by their
words, and lists by their name. Backup files are untrusted input: entries, sizes and paths are
limited, and a damaged or foreign file changes nothing. Keys and tokens are never included.

Device-to-device transfer copies the database and photos from Android 12 on; Google cloud backup is
off. Encrypted keys stay behind because the Keystore key cannot leave the device.

## Sync with Mealie

`MealieSync` syncs with Mealie 2.0 or newer: organizers, recipes, cooking history, cookbooks, the
plan and shopping lists, in that order because each refers to the previous. Runs never overlap. They
start a few seconds after a local change, when the network returns, every six hours and on request.
Each item is written together with its link in one transaction, and recipes that are new in Mealie
in groups of up to 20, so a cancelled or failed run loses nothing. When Mealie refuses a change,
such as one the account may not make, the run goes on with the next item and the settings say so
until the user asks for a sync again. New categories, tags and aisles are an exception: without the
right to add them in Mealie they stay on the phone, and nothing is said. A lost connection, an error
of the server or a sign-in that has ended concerns every item, so it ends the run. OkHttp must not
repeat a request that makes or deletes something, because Mealie may have done it before the
connection broke. The next run sees what became of it.

Every synced item keeps a link holding Mealie's JSON as last agreed (the base). Comparing both sides
with the base shows who changed what. Fields Aroma does not model are sent back as they were or not
at all, so they stay intact in Mealie. When both sides change the same field differently, the newer
version wins and the other is kept as a separate recipe. A recipe deleted in Mealie goes from the
phone only after a full listing misses it and a direct lookup confirms it. The first connection
takes two recipes for the same if source and name match. If only one of them does, at least half of
their ingredients and steps have to match as well, so two different recipes of one name stay two.
After a move to a new phone the links may belong to another Mealie. The first run there looks up a
few linked recipes and forgets all links if Mealie knows none of them. Photos are fetched on first
display, or all at once when kept offline. Their address names the version, because a proxy in front
of Mealie may keep the picture of an address.

Before a change is sent, it is noted beside the base. If the connection breaks before the answer,
the next run can tell what Mealie has of it by now and does not take it for a change made in Mealie,
even if the user has taken it back meanwhile.

A recipe is loaded again before its change is sent. Someone may have changed it since the run began,
and when two foods or categories are put together in Mealie or one is deleted, the recipes that use
it keep their old date. Mealie drops a food it does not know without an error, so a line whose food
was deleted goes as text. If a category or tag is gone in Mealie, all recipes filed under it are
loaded again.

Shopping lists send local changes first, then take Mealie's list. Mealie does not know Aroma's
units and foods, so an item goes there as one line of text. Mealie puts open items with the same
text together and would lose an amount, so Aroma adds them up before.

If a new version of Aroma reads Mealie's JSON differently, the recipes that earlier versions stored
have to be changed as well. Otherwise they differ from their base, and as soon as the user changes
such a recipe, what only reads differently is sent to Mealie too. `RecipeSync` does this at the
start of a run for the amount 1 that Mealie 2.0 hides and for recipes used as ingredients.

Disconnecting asks whether Mealie's data stays on the phone and revokes the token Aroma created.
What Mealie does not have yet stays in any case. The token is stored encrypted and sent only to its
server. `MealieConnection` changes the session one step at a time, because an answer about the
account can arrive after signing out and would otherwise bring the old session back.

## Imports through Mealie

When connected, Mealie can read links the phone finds no recipe in, and its AI can serve as the
user's AI. Because Mealie stores every recipe it creates, Aroma links Mealie's recipe instead of
creating its own. Before asking, Aroma records a `MealieClaim` (Mealie's newest recipe and the
requested link), so it can find the created recipe even if the response is lost or Android killed
the app. Leftovers of cancelled imports and AI drafts are deleted from Mealie, and the sync ignores
claimed recipes until then. While Mealie works it tells how far it is, line by line. Only cancelling
the call ends a read that waits for the next line, so these requests return the call itself. Mealie
tells the photos of a request apart by their file names.

## Android

- Before Android 13, the language chosen in the app reaches its pages, but not its widgets and
  background work. `SettingsRepository` keeps it for them. From Android 13 on, Android tells the
  chosen language only while a page is open, so Aroma notes it at each start of a page. Backups in
  the background read it there.
- Before Android 12, a database statement takes at most 999 values, so long lists of ids are split.
- WorkManager remembers waiting work by the name of its class and the keys of its input, so both
  stay the same from one version to the next.
- A home screen shortcut keeps the words it was published with, so Aroma publishes its shortcuts
  again after an update and when the language changes.
- For about 45 seconds after an update a widget only draws itself again, so it reads its data while
  it draws. The Today widget's next alarm is set outside of that: when Android asks for an update
  and when the app starts.
- Other apps cannot send anything to the widgets. Only the page that sets up the shopping widget
  stays open to them, because the home screen starts it.
- An item ticked off in a widget is saved by the app, since the widget's own work may end first.
- `widget_colors.xml` repeats colours from `Color.kt`, because the launcher itself draws a widget's
  preview and what stands there while it loads.
- Words in widgets are pictures of the text, since a launcher has no access to the app's fonts. They
  get their colour from the launcher, which can turn dark while Aroma isn't running. It takes only
  so many pictures, so after 40 rows a shopping list goes on in the phone's own font.
- The samples in the widget picker change only after an update of the app or a new look. Android
  accepts just a few a day.
- What a page keeps in case Android closes Aroma in the background has to stay small. Text on the
  add page is therefore kept only up to the 100,000 letters that an import may have, and the editor
  keeps nothing of a recipe longer than that.
- Android's picker for several photos fails when only one may be chosen, so the last place is filled
  with the picker for a single photo.
- Exact alarms can be allowed later, and Android 14 denies them at first. Running timers are then
  set again.
- Timers go by the phone's uptime, so setting its clock moves none of them. The uptime begins anew
  when the phone restarts. They are therefore stored by the time of day.
- Android reports an answer that breaks off with the same kind of error as an untrusted certificate.
  Only a failed handshake counts as one.
- Android draws windows and dialogs from XML, so `window_background` repeats the page's colour from
  `Color.kt` and `decelerate.xml` the easing from `Tokens.kt`. Dialogs rise by a share of the
  screen's height, because Android 8 to 12 reads a length there as 0.
- A dialog opened from a sheet is composed beside the sheet. Inside it, the dialog would take its
  motion from the sheet's window instead of the app's.
- Photos for widgets are loaded as software bitmaps, because they are sent to the launcher.

## Tests and builds

Unit and Robolectric tests cover the sync, backups, the database migration, keys and tokens,
imports, updates and the reading of amounts and times. `AppTourTest` goes through every tab, a
recipe, cooking and the settings on a phone and on a tablet held sideways. `FakeMealie` replays
recorded answers of Mealie 2.0 and the latest Mealie (`test/resources/mealie`); live tests run the
same sync against real Mealie servers in the Mealie workflow. The Screenshots workflow renders every
screen, sheet and widget for design review; what only it needs joins the build with `-Pscreenshots`.
Two of its tests capture motion frame by frame: `SignatureMotionScreenshotTest` the settings emblem
and its name, `SheetMotionScreenshotTest` a sheet that closes.

`scripts/check.sh` runs what CI runs, and a release runs the same checks before it publishes the
app. Runs on GitHub always finish, also when a newer push follows, because a cancelled run mails
the owner. Builds ask Google's mirror of Maven Central first, since Maven Central turns busy
addresses such as GitHub's away with "429 Too Many Requests".

One rule in `proguard-rules.pro` is for OpenTelemetry, which Anthropic's library brings along and
which names a class of AutoValue that is not there. The other keeps the two widgets apart. R8 would
make one class of them, but Glance knows a widget by the name of its class, so a change in the
shopping list would show the list in the Today widget too. Retrofit has its own rules.
