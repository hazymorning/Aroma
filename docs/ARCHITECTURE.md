# Aroma architecture

Aroma keeps everything on the phone. The database and the photo folder are the one truth; there is
no account, no server of Aroma's and nothing that needs the internet to work. Aroma goes online only
for what the user asks of it: a page or post they import, the AI where they switched it on, their
own Mealie where they connected it, and the update check. Mealie is one place to keep the data in
step with, never where it lives.

## Parts

- **`core`** holds the model (`core/model`) and what reads and writes recipes as text
  (`core/format`): amounts and units, yields, times, Markdown, the pantry, captions of posts.
  It knows nothing of Android, storage or screens.
- **`data`** keeps and moves the data: the database (`local`), its repositories (`repository`),
  photos (`photo`), imports (`importer`), the AI (`ai`), backups (`backup`), the sync with a
  server (`sync`), the Keystore cipher (`secret`), settings and the update check.
- **`feature`** holds the screens with their view models, **`ui`** the components, theme and
  navigation they are built from (see [DESIGN.md](DESIGN.md)), **`widget`** the home screen
  widgets and **`timer`** the cooking timers.
- `AppContainer` makes the long-lived objects once and hands them to the screens and workers.

`ArchitectureTest` keeps the model free of storage and screens, and Mealie's types inside
`data/sync/mealie`: the rest of the app sees a server only through `ServerSync` and
`ServerImports` in `data/sync`. `DesignRulesTest` keeps the screens to `ui/components` and
`ui/theme`.

## Data

Recipes, organizers (categories, tags, tools), cookbooks, what was cooked, the meal plan, shopping
lists with their aisles, and what is at hand live in one Room database. Its schemas are exported to
`app/schemas`; `Migrations.kt` takes the database of Aroma 1.1, which mirrored Mealie, over into
this one, and `MealieLegacyImport` brings that mirror's recipes and lists into the phone's own data
at the first start, so nothing is lost and the connection to Mealie stays. A full-text index makes
searching thousands of recipes instant.

Photos are JPEGs in two sizes, kept by id and written anew from the picture, so nothing the camera
wrote into them, such as where it was taken, is kept. Settings
are in DataStore. Everything is written off the main thread, and what belongs together in one
transaction.

## Imports

`RecipeImporter` finds the recipe in what the user shares or pastes: a page's schema.org data, a
text written as a cook writes a recipe, the caption of a social media post, or photos, which only
an AI reads. Every import runs as background work (`RecipeImports`), told step by step on the
screen and in a notification, and goes on when the screen is left. It saves its recipe under the
import's id, so a run that Android ended and started again saves nothing twice.

The AI is off until the user sets it up: Claude through Anthropic's API, any service that answers as
OpenAI's API does (OpenAI, Mistral, OpenRouter, Ollama, LM Studio or an address of their own), or the
AI of their Mealie. A key is kept encrypted with a key of the Android Keystore and goes only to the
server it was entered for; Aroma warns where it would go unencrypted outside the home network.
Before the first request to a service, the user is told what goes there. Answers are read against a
schema, and only what is within reason is kept.

A recipe is shared as plain text that reads well in any messenger and comes back whole when shared
to Aroma again.

## Backups

A backup is a ZIP with a folder for each recipe, its `recipe.json` and its photo `full.jpg`, as
Nextcloud Cookbook keeps recipes, and everything else in `.aroma.json`. Mealie's import of
Nextcloud Cookbook archives reads the recipes and passes over the rest. Backups are made by hand or
by themselves into a folder the user picks through Android's file picker, the last five kept.
Restoring merges with the phone's data or replaces it, in one transaction. A backup is read as
untrusted: the reader limits entries, sizes and paths, and a damaged or foreign file changes
nothing. Keys and tokens are in no backup.

Moving to a new phone takes the database and the photos along; Google's cloud backup is off, and
the encrypted keys stay on the old phone, as the Keystore key cannot leave it.

## Sync with Mealie

`MealieSync` keeps the phone in step with Mealie 2.0 or newer. A run goes through organizers,
recipes, what was cooked, cookbooks, the plan and the shopping lists, in that order, as each names
things of the one before. Runs never overlap. They start some seconds after the phone's data
changed, when the network comes back, every six hours and when the user asks; a run that is stopped
or fails loses nothing, as each thing is written with its link in one transaction.

For each thing the phone keeps a link to Mealie's, with Mealie's JSON as the two last agreed on it.
That base tells which side changed what: what one side changed goes to the other, and only the parts
the phone changed are sent, so what Aroma does not know of a recipe stays in Mealie as it is. Where
both changed a part otherwise, the newer version wins and the other is kept beside it as a recipe of
its own. A recipe gone from Mealie counts as removed only once a whole listing misses it and Mealie
says so of it once more. The first connection joins both sides by source and by name, so nothing is
made twice. Shopping lists send the phone's changes in the order they were made, then take
Mealie's list as it is. Photos come from Mealie when they are first shown, or all at once where the
user keeps them offline.

Disconnecting asks whether Mealie's data stays on the phone or goes, and revokes the token Aroma
made. The token is kept encrypted and sent only to the server it belongs to.

## Imports through Mealie

Where Mealie is connected, it reads links the phone finds no recipe in, and its AI can be the one
the user chose. Mealie keeps every recipe it makes, so its recipe becomes the phone's at once,
linked, rather than one of the phone's own. Before Aroma asks Mealie to make a recipe, it notes what
it asked for (`MealieClaim`). The recipe Mealie makes is the first one of the user's made after
Mealie's newest at that time, from the link asked about. An import takes it even when Mealie's
answer was lost or Android ended the app meanwhile; what a stopped import leaves behind, and the
draft Mealie's AI writes when it goes over a recipe the phone has, goes from Mealie again. The sync
leaves such recipes alone until then. Requests that make a recipe are sent once at most, so a
dropped connection never makes one twice.

## Tests

Unit and Robolectric tests cover the model, the database and its migration, imports, the AI,
backups and the screens' view models. `FakeMealie` answers as Mealie 2.0 and the newest Mealie
did, from recorded answers in `test/resources/mealie`; the live tests run the same sync against a
real Mealie of both versions in the Mealie workflow. The Screenshots workflow renders every screen,
sheet and widget for a design review.
