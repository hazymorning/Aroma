# Aroma design

A well-set cookbook in two colours: warm paper, ink and one sage, a book face (Newsreader) for names
and recipes, a calm sans (Instrument Sans) for everything that is read or tapped. Ink is for text,
icons and the one main action. Sage marks amounts, links, progress and what is chosen, and red is
kept for errors and for removing something: in a menu, on a swipe and on the button that confirms
it. The photos bring all other colour. Light and dark follow the system; "Colours from your
wallpaper" tints only the sage. The widgets take the same colours. `widget_colors.xml` repeats the
ones from `Color.kt` that the launcher itself needs: for a widget that is loading or has failed, and
for the samples in its widget picker. Launchers don't let a widget use its own fonts, so its names
and figures are drawn as Newsreader images in the text colour, and its other words use the system's
sans.

The values live in `ui/theme` (`Color.kt`, `Type.kt`, `Tokens.kt`, `Shadows.kt`, `Theme.kt`), the
pieces in `ui/components`, one of each. Screens under `feature/` are built from those two only:
colours from the theme, text set with Aroma's `Text` in roles that hyphenate, controls, shapes and
motion from Aroma instead of Material, no outlines but the monogram's, no dividers but the
separator, no floating button but the library's "Add", no capitals or letter spacing, text at least
4.5 : 1 and meaningful shapes at least 3 : 1 against their ground.

## Rules

- **Space.** 4, 8, 12, 16, 20, 24, 32, 40, 48, 64 dp. Page margin 24, box padding 16, boxes 12
  apart, sections 40 apart, 12 from a section's title to its content. Box padding runs to what is
  seen, such as a button's pill rather than its touch target. Home's week strip centres each day in
  its column, so it keeps as much room under the days as beside them. From the status bar to a title
  16, title to subtitle 4, head to content 24, back button row to title 16, eyebrow to title 8.
  A card's meta stands above its name, 16 below the photo and 8 above the name.
  Recipe grid: as many columns as fit at 160 dp or more, 2 on a phone, 16 apart, rows 28 apart. The
  28 is the one distance off the scale: a row of cards carries its times and names under the photos
  and needs a little more than 24. Content that scrolls ends 64 above any bar, so its last lines
  never sit against it. The settings end with the emblem, with as much space above it as below, the
  gesture bar included. Touch targets at least 48. The ingredients on a recipe's page are lines of
  40, as a cookbook sets its list: at 48 they read like a list of settings. They meet without a gap
  across the page, so a tap still finds its line.
- **Edges.** Text, boxes, fields and the first pill of a row of choices all start on the page
  margin, with nothing reaching past it. The meal plan sets its days on that margin, every row as
  tall as a meal's 64 dp picture; today says "Heute" in sage over its date in full ink. Only the
  week strip on Home puts today's date in an ink circle.
- **Surfaces.** On the page's paper stand boxes in `surface`; inside a box, `surfaceInBox`. No
  borders. A box holds a state, an action or figures, such as today's meal, the week or the shopping
  list. What is read, recipes, ingredients and steps, stands open on the paper, as in a cookbook.
  The one line is `separator`, inset to the text, between rows of a grouped list in a box. Bottom
  bars and sheets cast a soft warm shadow, twice as dense in the dark, and have no line. The tab bar
  casts it only while content scrolls beneath it, like the head's edge. Only what floats over the
  page casts a shadow, never a box. A saved recipe's ribbon casts a small, close one. Photos have a
  fine outline at 6 % inside their edge, so a light one does not melt into the paper. Today's photo
  on Home is twice as wide as tall. A recipe's photo at the head of its page is shaded at the top,
  so the status bar and the buttons read on it.
- **Bars.** Navigation bar 80 dp (16 above the pill, 12 below the label), labels grow to 130 %.
  From 600 dp the tabs stand in a rail at the window's side instead, 104 dp wide, on the page's
  paper and in the middle of its height. Action bars have 16 dp all around their buttons. From
  600 dp they float in the window's bottom right corner, 24 from its edges, with 8 around their
  buttons and the main one at least 160 wide. The page runs on beneath a floating bar, and a field
  that takes focus stops above it. The collapsed head is 64 dp, so its circles keep 12 dp of air
  above and below and never crowd its foot. One button floats: "Add", an ink pill with a plus, in
  the library's bottom end corner. It hides while typing. The library's head leads to its cookbooks
  and saved recipes, unless they stand beside it. A tab chosen from another opens its page at the
  top. Chosen again, it scrolls back up.
- **Larger windows.** The window decides, never the device, at Material's widths of 600, 840 and
  1200 dp; under 480 dp it counts as short. Text and forms keep to a column of 600 dp, grids to
  1400, both centred. From 840 dp a page with two kinds of content shows them side by side: what
  is looked up on the left, 40 % of the page from 320 to 480 dp, and what is read on the right, up
  to 600. Each side scrolls on its own and keeps its margin, so the texts stand 48 apart. A recipe
  has its photo and ingredients on the left and its head over both sides. Cook mode has its timers
  and ingredients beside the step, the editor the photo and ingredients beside the rest, and "What
  can I cook?" the foods beside the recipes. Home sets its boxes in two columns, with the ideas
  running across under them. The shopping lists stand beside the open list where the window is
  tall enough. From 1200 dp the library's collections stand beside its grid, and the plan shows its
  week in seven columns. A short window keeps photos small: the recipe sets its photo beside the
  title, Home's takes at most 45 % of the height, and cook mode names the step in its head instead
  of setting its number large. A row that scrolls sideways runs on to the page's edges.
- **Icons.** Aroma draws its own on a 24 dp grid, in 1.5 dp strokes with round ends, and a new one
  is drawn the same way, so they stay one set. A chosen tab's icon has 2 dp strokes. An icon button
  on the page stands on a 40 dp circle, on photos too, 48 in the bottom bars and 56 beside cook
  mode's taller buttons, always in a 48 dp target. On a floating bar it stands bare, since the bar
  is its ground. In a page's head, large or collapsed, icon buttons are bare 24 dp glyphs whose
  circle shows only while pressed, so every head looks alike and stays quiet. Home's way to the
  settings is the user's initial in the serif inside a hairline ring, the one outlined element in
  the app; without a name it holds a person. A field's button stands in the middle of the field's
  round end, and a field of one line stays 48 dp as long as its line fits in it. The back button
  keeps one size and place as the head collapses: over a recipe's photo, its buttons stand in the
  row the collapsed head will have. Icons in a button with words, a row or a line of meta have no
  circle of their own.
- **Sheets.** A sheet has a title like a section's. A sheet about one thing, such as a planned dish,
  is titled with its name. Choices come in groups 24 apart, each 12 under its label. A choice is a
  filled pill. The pills wrap within the margins, so all choices stay visible, and the chosen one
  turns sage with a tick. Spacing is measured from the pills, and their touch targets reach into it.
  A day is picked on a calendar of the next two weeks, with the date under each weekday. The button
  sits 24 from the content above it, from the sides and from the bottom edge, and stays visible
  while the choices scroll. A field has one name: its group's label, or, where the title already
  says what it is for, the text inside it. Never a label above text that says the same.
- **Actions.** A screen has at most one primary button, in ink, for its main action. A screen
  without one, such as the plan or the shopping list, has none rather than one made up for it. What
  manages a thing rather than uses it waits a level down, in the ⋯ menu, a sheet or the editor, so
  pages stay calm and nothing is lost. On a page, a row that removes something for good, such as
  deleting all data, looks like any other row. Only the button in its confirmation is red. On a
  sheet of choices, the way to undo them all, such as resetting the filter, stands at the end of its
  title while there is anything to undo. A change to many things at once, such as ticking off a
  whole list, says what it did and offers to undo it. A section title's action is a bare icon at its
  end: three dots to all of its recipes, a plus to add one, a turning arrow for other picks. Its
  strokes end on the content's edge and centre on the title's capitals. Words there would draw the
  eye from the title. A text button that stands alone, such as "Reset", is centred.
- **Modes.** Cook mode and shopping mode are pages of their own, over the bars: a close button in
  the head, large type and large targets, the screen kept on, and nothing to remove or edit by
  mistake. Shopping mode keeps every row where it stood as shopping began: a row ticked off is
  struck through in its place, the aisle's name stays at the top while its rows go by, and the head
  counts what is in the basket, in words and in a fine sage bar. Once all of it is, "Done" stands at
  the foot. Home is arranged where it stands, from the settings or by holding a section's title:
  each section shows on a card as it looks, a size smaller, with a handle and a way to take it off.
  The title and how it works keep to the width beside "Done", as Home's greeting does, and every
  change shows at once.
- **Widgets.** Each widget size has its own layout instead of a squeezed one: the next meal like
  Home's Today box, the week like Home's week strip, the coming days like the plan, and a shopping
  list under its name with shopping mode's sage bar. Names use the serif and may take two lines
  where there is room. Other words switch to a shorter form before they are cut off. A button in a
  widget's header is a bare icon on the content's edge, and its touch target reaches to the widget's
  edge.
- **States.** A page with nothing in it yet shows where its first item will go, in the shape that
  item will have, instead of saying that nothing is there. On a first start, Home shows a box for
  the first recipe with the one ink button, and links to restore a backup or connect Mealie for
  people who already have recipes. The week follows. The recipe library shows the place of its first
  card. The plan offers a dish only on its next free day and leaves out past days with nothing
  planned. The shopping list opens on its field. Until there is something to import, the add page
  explains how to share recipes from other apps. Search, filters and counts appear only once there
  is something to search, filter or count, so no page shows a "0". Emptiness after use is quiet: one
  line and its action, no picture, never taller than what it stands for. Where the two do not fit on
  one line, the action moves under the words instead of squeezing them. A page that cannot load says
  so the same way, with "Try again". An error of a field or a button stands under it, where it
  happened. What loads shows a skeleton in the shape of what is coming. The only spinner turns in a
  button, or in its place, while its action runs. What a recipe does not have is left out, not shown
  empty: empty stars would read as a poor rating, and "0 min" as a dish that takes no time. A recipe
  without a photo opens like any pushed page.
- **Type.** Only the roles in `Type.kt`, on one scale of six sizes: 13, 15, 17, 22, 28 and 34 sp.
  The serif names: page titles at 34, a recipe's title and figures at 28, section titles and the
  collapsed head at 22, names in cards and rows, group labels and headnotes at 17. Section titles
  are its one semibold, so a page's sections read at a glance over photos and names. A recipe
  named large keeps the regular cut, so it never reads as a section's title. Everything else
  is the sans: running text at 17, buttons, descriptions and the line under a title at 15, meta at
  13. Home's greeting takes 28 where 34 would cost it a line. Cook mode sets its step at 22, or 28
  on a tablet. Off the scale are only cook mode's step number at 64 and the tab labels at 12, as on
  Android. The sans has two weights: medium for buttons, links, the heads of boxes and groups, the
  chosen tab and today in a week, regular for everything else.
  Titles hyphenate and break balanced; words of four to seven letters are never hyphenated. A
  compound breaks after a hyphen, never before one, and each part hyphenates on its own: by itself,
  Android never hyphenates a word that holds a hyphen and would break it anywhere. Text that is cut
  ends after a whole word with "…", not in the middle of one.
- **Numbers.** Set as a typesetter sets them. Amounts, times and counts have tabular figures, so
  they stand in columns and do not jitter. A narrow no-break space holds a number to its unit,
  "500 g", so the two never part at a line's end. A span takes an en dash, "10–15 min", and a
  fraction its own character, "½". The dot between facts keeps to the word before it, so no line
  starts with "·". The narrow space is for the screen alone: times written back to Mealie keep
  plain spaces.
- **Motion.** 150 ms for edges, 250 ms for a change of state and the selection pill, 220 ms for a
  page: the old page fades out, the new one fades in and drifts a few dp into place. The back
  gesture plays the same under the finger, and the tab bar comes and goes with its page. Nothing
  zooms, grows or travels between screens. Sheets follow the back gesture down. A sheet's shadow
  goes with it and fades as it leaves, so the page is clear the moment the sheet has gone. Menus,
  snackbars and dialogs fade in and drift about 8 dp into place, and Material's parts settle on
  springs that never overshoot. Content scrolls into a soft 16 dp edge under the status bar, and the
  collapsed head fades in with its paper. A skeleton shows only after 150 ms and fades out as the
  content fades in. A new look dissolves in 250 ms. Cards and boxes give way to 0.98 when pressed
  and tint with ink at 6 %, and a quick tap shows the whole press. With the system's animations off,
  pages only cross-fade. A resting pointer tints with ink at 4 %, and the keyboard's focus with sage
  at 16 %, in the shape of what has it.
- **Motion in a page.** A change happens where it is. A figure that changes rolls 40 % of its line,
  up as it counts up and down as it counts down, and the words around it stand still. A label that
  changes in its place fades out before the new one fades in. A row that comes fades in where it
  lands while the rows after it glide aside, or, outside a list, opens its room as it fades in. A
  row that goes fades, then gives its room up. A row held a moment rises out of its box a step
  lighter, with the soft shadow of what floats, and follows the finger; the rows it passes glide
  aside, and let go, it settles into its place. A tick fades with its circle. A switch's knob glides
  and its track takes on its colour. A row that scrolls sideways fades out over the margin where
  more of it lies beyond. A recipe's photo slides away at half the page's pace. A week swiped
  sideways follows the finger, held back, and springs back where letting go would not turn it. A
  timer's dial runs down with the clock, the one thing that keeps an even pace. Each time the emblem
  comes into view, its leaves and ring grow out from under the mark. They turn fast at first and
  slow down smoothly into their usual turn, and the name writes itself once the leaves are half
  open. The phone gives a tap where something is done: a tick, a switch, a step reached, a timer
  started, a dish planned.
- **Keyboard and mouse.** Everything works without touch. Esc goes back, out of a mode, a sheet or a
  page, and clears a field first; where there is no way back it does nothing rather than close
  Aroma. Ctrl with F searches, with N adds a recipe and with 1 to 4 opens a tab; in cook mode the
  arrows, space and the page keys turn the steps. A right click opens what holding opens, at the
  pointer. A row that scrolls sideways shows arrows at its ends while the pointer rests on it.
- **Access.** Everything that takes a tap has words or a description for TalkBack; the screenshot
  tool checks it on every screen it renders. Up to 130 % font size, Android's largest before
  version 14, text reads in full; rows move an action under their words where the column would get
  too narrow. Larger sizes, up to 200 %, must not break anything, but a long word may end in "…".

## Writing

For every text people read: the README, the changelog, release notes, commit messages, pull
requests and the app's own words.

- **Facts.** Every claim is checked in the code first, not taken from memory or the changelog.
- **Content.** What Aroma does for the user, not how it works. No numbers and no technical detail.
  Only what Aroma adds: what Mealie does by itself is neither listed as Aroma's nor explained. As
  of Mealie 3.31 that is scaling, the meal planner (also adding a week to a list), shopping lists
  sorted by aisle, a cook view that keeps the screen on, importing links (also through the share
  menu of its web app), AI imports from text and photos, categories, tags, cookbooks, a random
  recipe and app shortcuts.
- **Voice.** Written from the reader's side: what they do and what they get, not what the app does
  by itself. A feature goes by the name the app shows. One short example is welcome where it makes
  a line clear, such as "basics like salt and oil", but a list of them is not.
  - Not: Home finds what you can cook with what you have and says what each dish still needs.
  - But: "What can I cook?" on Home: tap the ingredients you have and see which recipes you can
    make, and what's missing for the others.
- **Tone.** Calm, modest and plain, for readers who aren't technical. Short sentences, common words
  and one thing to a sentence. No sales tone, no lists whose every line starts with a verb, no ",
  with X and Y" tacked onto a line, no filler such as "right in", "seamless" or "only ever", no
  dashes or semicolons where two sentences would do, and no jokes that need explaining. No metaphors
  or literary turns, such as "scrolling comes to a gentle stop", and no words that only praise, such
  as "calmer", "friendlier" or "finer": say what changed. The German texts say "du" and read the way
  people talk at home, never like a translation. The terse style of the code's comments stays in the
  code.
- **Length.** As short as it can be while it still reads at first glance. A clear sentence beats a
  short one. In the README, details go into toggles, and only if a reader needs them. The owner's
  own sentences stay as they are.
- **Release notes.** One short line for each change a user notices and cares about, as in "Backups
  by hand or on a schedule". They describe the app, never the reader: no "you", no "your" and no
  instructions, so "Planning dishes up to two weeks ahead", not "Plan dishes up to two weeks ahead".
  Design polish gets one line, such as "A few design improvements". Nothing about how it is built,
  nothing a user would not notice, no reasons and no summary sentence unless the version changes
  what Aroma is.
- **Review.** Before a text is shown, every line is checked: is it about Aroma, is it true, does a
  reader need it, and would they get it on first reading? Then the whole text is read again. It is
  shown in full before it is merged or released, release notes included.
- **Commits and pull requests.** Commit messages are short plain English in the imperative and say
  what changes, as in `git log`. No prefixes and no trailers. Pull request descriptions are in
  English and at most 300 characters.

## Checking a change

`scripts/check.sh` runs what CI runs: formatting, lint, the tests and the APK. Screenshots of every
screen, sheet and widget render on demand for a design review, with
`./gradlew :app:recordRoborazziDebug -Pscreenshots --tests 'app.aroma.screenshots.*'` or the
Screenshots workflow; the images land in `app/build/outputs/roborazzi`. Each screen shows in German,
light and dark, in English, and at 130 % font size on a 360 dp phone, with the sample content and
with German edge cases, such as long compound titles and a recipe with nothing but its name. The
screens that change in larger windows also show in German and light as a phone held sideways (891 ×
411 dp), a tablet held upright (800 × 1280), tablets held sideways (1024 × 768 and 1280 × 800) and a
desktop window (1600 × 1000). The tool lives in `app/src/screenshots` and builds only with
`-Pscreenshots`.
