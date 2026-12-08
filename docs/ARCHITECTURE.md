# Aroma architecture

Aroma is local-first: the Room database and the photo folder on the phone are the source of truth.
There is no account and no Aroma server. The app goes online only for what the user asks for:
pages and posts they import, the AI they set up, their own Mealie if they connect one, and the
update check against GitHub releases. Mealie is a sync partner, never where the data lives.

## Modules

- **`core`**: the model (`core/model`) and text formats (`core/format`): amounts, units, yields,
  times, Markdown, the pantry, social media captions. No Android, storage or UI dependencies.
- **`data`**: storage and I/O: the database (`local`), repositories (`repository`), photos
  (`photo`), imports (`importer`), the AI (`ai`), backups (`backup`), the Mealie sync (`sync`), the
  Keystore cipher (`secret`), settings and the update check.
- **`feature`**: screens and their view models. **`ui`**: components, theme and navigation (see
  [DESIGN.md](DESIGN.md)). **`widget`**: home screen widgets. **`timer`**: cooking timers.
- `AppContainer` creates the long-lived objects and hands them to screens and workers.

The model stays free of storage and UI, and Mealie's types stay inside `data/sync/mealie`; the rest
of the app sees a server only through `ServerSync` and `ServerImports`. Screens use only
`ui/components` and `ui/theme`.

## Data

One Room database holds recipes, organizers (categories, tags, tools), cookbooks, cooking history,
the meal plan, shopping lists with aisles, and the pantry. Schemas are exported to `app/schemas`.
`Migrations.kt` migrates the 1.1 database, which mirrored Mealie, and `MealieLegacyImport` moves
that mirror's recipes and lists into the local data on first start, keeping the Mealie connection.
A full-text index keeps search fast for thousands of recipes.

Photos are re-encoded JPEGs in two sizes, which drops camera metadata such as location. Settings
live in DataStore, including the optional name Home greets the user by; it never leaves the phone
except in the user's own backups. Writes happen off the main thread, and related writes share one
transaction.

## Imports

`RecipeImporter` reads a recipe from a web page's schema.org data (JSON-LD or Microdata), from a
pasted or shared text, or from a social media post's caption; photos need the AI. Pages are fetched
on the phone without running scripts, within size and time limits. WP Recipe Maker cards contribute
their ingredient group titles, which the JSON-LD omits, and a page's `og:image` stands in when the
data names no photo. Each import runs as background work (`RecipeImports`), survives leaving the
screen, reports its steps, and saves under the import's id so a re-run never saves twice.

The AI is off until set up: Claude via Anthropic's API, any OpenAI-compatible service (OpenAI,
Mistral, OpenRouter, Ollama, LM Studio, custom), or the AI of the connected Mealie. Keys are
encrypted with an Android Keystore key and sent only to the host they were entered for; Aroma warns
before sending one unencrypted outside the local network and tells the user what goes to a service
before its first request. AI answers are parsed against a schema and bounded.

Shared recipes are plain text that reads well in messengers and imports back losslessly.

## Backups

A backup is a ZIP with one folder per recipe (`recipe.json`, photo `full.jpg`), the Nextcloud
Cookbook layout that Mealie can import, plus `.aroma.json` for everything else. Backups run by hand
or on a schedule into a folder picked through the system file picker; the last five are kept.
`BackupLog` notes every backup written in full, of either kind, and a scheduled one that failed;
the settings and the backup page both show what it holds.
Restore merges or replaces in one transaction. Backup files are untrusted input: entries, sizes and
paths are limited, and a damaged or foreign file changes nothing. Keys and tokens are never included.

Device-to-device transfer copies the database and photos; Google cloud backup is off. Encrypted keys
stay behind because the Keystore key cannot leave the device.

## Sync with Mealie

`MealieSync` syncs with Mealie 2.0 or newer: organizers, recipes, cooking history, cookbooks, the
plan and shopping lists, in that order because each refers to the previous. Runs never overlap. They
start a few seconds after a local change, when the network returns, every six hours and on request.
Each item is written together with its link in one transaction, so a cancelled or failed run loses
nothing.

Every synced item keeps a link holding Mealie's JSON as last agreed (the base). Comparing both sides
with the base shows who changed what; only fields the phone changed are sent, so data Aroma does not
model stays intact in Mealie. When both sides change the same field differently, the newer version
wins and the other is kept as a separate recipe. A recipe counts as deleted in Mealie only after a
full listing misses it and a direct lookup confirms it. The first connection matches recipes by
source and name, so nothing is duplicated. Shopping lists send local changes in order, then take
Mealie's list. Photos are fetched on first display, or all at once when kept offline.

Disconnecting asks whether Mealie's data stays on the phone and revokes the token Aroma created. The
token is stored encrypted and sent only to its server.

## Imports through Mealie

When connected, Mealie can read links the phone finds no recipe in, and its AI can serve as the
user's AI. Because Mealie stores every recipe it creates, Aroma links Mealie's recipe instead of
creating its own. Before asking, Aroma records a `MealieClaim` (Mealie's newest recipe and the
requested link), so it can find the created recipe even if the response is lost or Android killed
the app. Leftovers of cancelled imports and AI drafts are deleted from Mealie, and the sync ignores
claimed recipes until then. Create requests use one-shot bodies so a dropped connection never
creates a recipe twice.

## Tests

Unit and Robolectric tests cover the sync, backups, the database migration, keys and tokens,
imports, updates and the reading of amounts and times. `AppTourTest` goes through every tab, a
recipe, cooking and the settings on a phone and on a tablet held sideways. `FakeMealie` replays recorded answers of Mealie 2.0 and the latest Mealie
(`test/resources/mealie`); live tests run the same sync against real Mealie servers in the Mealie
workflow. The Screenshots workflow renders every screen, sheet and widget for design review, and
`SignatureMotionScreenshotTest` captures the settings emblem and its name frame by frame.
