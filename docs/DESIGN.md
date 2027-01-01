# Aroma design

Aroma is black, white and photos. A page is neutral, light or dark, and the dish is what stands out
on it. Its photo is the largest thing there, and the one colour of the page, the accent, comes from
it. Titles are set in Literata and everything else in Aroma Sans. Bars and round buttons are glass
and float over the page. Nothing is there only to decorate: no frames, no drawings, no patterns. The
emblem at the end of the settings is the one exception.

Light and dark follow the system. "Colours from your wallpaper" takes the ground, the buttons and
the accent from the wallpaper instead, and then no photo changes them.

The values live in `ui/theme` (`Color.kt`, `DishColors.kt`, `Type.kt`, `Tokens.kt`, `Shadows.kt`,
`Theme.kt`), and the parts in `ui/components`, one of each. Screens under `feature/` are built from
those two only: colours from the theme, text set with Aroma's `Text` in the roles of `Type.kt`, and
controls, shapes and motion from Aroma instead of Material. Text has at least 4.5:1 against its
ground, shapes that mean something at least 3:1. The faintest grey is for hints, empty circles and
what is done. No word is set in capitals or spaced out.

`scripts/fonts/build_fonts.py` makes the font files: Literata in one cut for large, one for middle
and one for small titles, and the four weights of Aroma Sans from Mona Sans.

## Rules

### Photos and colour

- **Photos.** On a page about a dish its photo runs from edge to edge at the top, with the name on
  it: 61 % of the window's height for today's dish on Home, 53 % for a recipe, 42 % for a cookbook,
  and at most 1.42 times as high as wide. In the dark it runs out into the page, by day it ends in
  round corners. Among other recipes a dish is a photo of 5:6 with its name below, in a row a square
  of 76 dp. The first answer to a question, such as today in the plan or "What can I cook?", has a
  photo as wide as the page.
- **Words on a photo.** They are white in both themes. The photo gets darker behind them, from a
  little above the first line down, however many lines there are, so they can be read on a white
  plate, too. The same goes for the greeting and the signs of the status bar. Between them the photo
  is as bright as it is. When the page scrolls, the words fade out before the bar and the photo goes
  on below it. Buttons there are dark glass, or stand on a dark circle.
- **A dish without a photo.** It has a quiet colour that its name chooses, always the same one, and
  its first letter in a small picture. Its page starts with the name, on a glow of that colour.
- **The accent.** On the page of a dish it has the hue of the food, looked for around the middle of
  the photo and never pink. It marks amounts, the number of a step, times, timers and stars. In the
  dark the ground of that page has a trace of the same hue. Where a page is about no single dish,
  the accent is the colour of the text. Cook mode has the blurred photo behind the whole page.
- **Black and white.** What is pressed or chosen never has the accent. The main button, a tick and
  the chosen pill are black by day and white in the dark. Red is for what went wrong and for what
  deletes.

### The page

- **Space.** 4, 8, 12, 16, 20, 24, 32, 40, 48 or 64 dp, and between them only what `Tokens.kt`
  names. The page margin is 24. Round buttons and the buttons at the foot of a page stand on it,
  too. Cards, wide photos and the tab bar stand 16 from the side of the window and have 20 inside.
  Sections stand 36 apart, with 14 between a title and what it is about. Recipes stand 14 apart, and
  their rows 24. A row with one line is 58 high. Touch targets are at least 48. What scrolls ends 64
  above the bar below it.
- **Edges.** What is read starts and ends on the page margin. Only touch areas reach past it, so an
  arrow, a chevron and the last stroke of an icon line up with the text. A row of cards that goes on
  runs off the edge of the window and always shows a part of the next one.
- **Surfaces.** What is read stands open on the page. A card holds what can be set or done: a group
  of settings, a question, the way to "What can I cook?". It is a little lighter than the page in
  the dark and a little darker by day. It has no outline, but its upper edge is a little lighter.
  The line between two rows is thin and begins where their words begin.
- **Corners.** The larger a surface, the rounder: 12 for a day of the week, 20 for a photo in a row,
  26 for one on a card, 28 for a card, 32 for a large photo, 36 for a sheet. Buttons, pills and the
  bars are fully round.
- **Glass.** Bars and round buttons that float over a page are glass, which blurs what lies below
  and takes on its colours. The page fades out before it reaches a bar, so no word is ever half
  covered: at the top it is gone at the lower edge of the bar and all there 40 below it, at the foot
  it begins to fade 56 above. Of two columns only the one that has scrolled fades out at the top.
  Rows fade out below a heading that stays in place, too. Phones before Android 12 can't blur, and
  there the glass lets little through. What is glass must not lie inside the `BelowGlass` it blurs.
- **Shadows.** Only what lies over something else casts one: bars, round buttons, menus, sheets and
  the photos of a fan. They have two layers, that of a photo has one, and in the dark they are
  twice as dense.
- **Type.** Only the roles in `Type.kt`. Literata is for the names of pages, sections, sheets, lists
  and dishes, and for nothing else. Text, buttons, amounts, figures and the steps of a recipe are
  Aroma Sans. The name of a dish on its photo has 36 sp, the title of a page 34, a dish on a card
  24, a section 21.5, a title in a bar 19, a group 17.5 and a name in a list 17. Running text has
  17, what goes with it 15, facts 14. The short line above a name, such as "Heute Abend · 35 Min.",
  is semibold and has the accent. A title goes down a size where a word would not fit its line and
  where it would need a third line. Names in a row that runs sideways have two lines at most, or
  three in large letters. Cook mode sets a step as large as it fits, from 34 down to 23, and on
  tablets from 48.
- **Breaking lines.** Words stay whole. A compound such as "Curry-Suppe" breaks after its hyphen,
  never before one, and in a title only where it saves a line. Only a word wider than its line is
  hyphenated. Titles and centred texts break into lines of about the same length. A small word such
  as "mit" stays with the word after it, unless that takes a line more. Only the greeting breaks
  wherever its lines come out even, though "Good evening" stays together. Text that is cut ends
  after a whole word with "…", and never with "mit" or "und". Labels of buttons and menus are never
  cut. They take a second line.
- **Numbers.** Figures have one width only where they change in their place, such as in a timer. A
  number never parts from its unit at a line's end: before a sign such as "g" stands a narrow
  no-break space, before a word such as "Bund" or "Min." a whole one. A span takes an en dash,
  "10–15 min", and a fraction its own character, close to the number, "1½". The dot between facts
  keeps to the word before it, so no line starts with "·". These spaces are for the screen alone:
  times written back to Mealie keep plain ones.
- **Icons.** Aroma draws its own on a 24 dp grid, in 1.5 dp strokes with round ends. Only a star and
  the bookmark of a saved recipe are filled. An icon in a row or beside a title stands bare, and its
  circle shows only while it is pressed.

### Controls

- **Buttons.** The main action is a full pill, 56 dp high. A screen has one at most, and a screen
  without a main action has none. A second way beside it is a grey pill, and round buttons beside it
  have a sign only. In a text or at the end of a title an action is semibold words. In cook mode and
  shopping mode buttons are 64 high.
- **Choices.** One of several in a sheet is a row with a tick at its end. A few short ones are
  pills, and the chosen one is filled. One of them is always chosen, so where there need not be one,
  the first pill says "All". Where any number can be chosen, a row has a circle for its tick. The
  meals of a day always come in the same order.
- **Fields.** A field is a grey surface that gets a line around it while writing. A field that
  searches or adds is a pill. In the editor a recipe is written where it will stand, the amount of
  an ingredient takes on the accent as soon as Aroma knows it, and words between asterisks turn
  bold.
- **Actions.** What manages a thing rather than uses it waits in the ⋯ menu, a sheet or the editor.
  Three dots always open a menu, six dots are what a thing is dragged by, a chevron always leads on,
  from anywhere on its line, and a pin always means Home. A minus takes something off a list and is
  never red. Red with a bin means gone for good. It stands alone at the end, and asks first or can
  be undone. The editor asks before something unsaved is lost. A change to many things at once says
  what it did and offers to undo it.
- **Sheets.** A sheet has a title and then what there is to choose. A sheet about a dish is headed
  by the dish, with what the sheet is for in a grey line above it and a cross at the end. The button
  at its foot stays in view while the choices scroll, with a line above it as long as more of them
  lies below, and says what it does. While it can't be used, a short line above it says what is
  missing. What deletes stands last among the choices and never beside the button. Where one tap is
  the whole answer there is no button.
- **Menus.** A menu opens at what was tapped, and behind three dots it ends where they do. It keeps
  24 dp from the top and the sides of the window and 40 from its foot, as much as its shadow needs.

### Pages

- **Heads.** A tab begins with its title at 34, on one line with the round buttons over the page. A
  page inside a tab has its title below the way back. Once the title has scrolled away, it stands
  small in the bar, whose buttons stay where they are, and in white for as long as a photo lies
  below. A title in a bar always begins at the left, on the page margin or right after the way back
  or the cross. One that is too long for its line is set smaller, then in two lines.
- **Bars.** The tabs stand on a glass bar, 70 dp high, and a lighter pill slides to the one that is
  open. The actions of a page float at its foot, the main one on the right. While a dish is being
  cooked, a second bar above the tabs has its photo, says which step it is at and how long its timer
  runs, and leads back there. Once a timer has rung it says which one, and has a button that turns
  the timer off.
- **Home.** It begins with today's dish and the way to cook it. Several dishes lie beside each
  other, one swipe apart. Without a plan it offers dishes. The week follows as seven small photos,
  where the plus of a free day asks for its dish. Then come the sections the cook has chosen. They
  are arranged on Home itself, where each one stands on a card with a handle and a minus.
- **The plan.** Today is a wide photo. The other days are rows, each with its date in front and a
  small plus below it for another dish. A day that is still free has a grey row to tap.
- **"What can I cook?"** First the foods, as pills in groups, then the answer, which starts with
  what needs nothing else. The basket at the end of a dish puts what is missing on the list.
- **Modes.** Cook mode and shopping mode are pages of their own over everything else: a cross in the
  head, large type and large targets, the screen kept on, and nothing to remove or edit by mistake.
  A timer is a dial whose ring runs out, and its whole face lights up when it rings. It stands below
  the words of its step, or beside them in a wide window. Where they leave no room for it, and on
  every other step, it is a row above the buttons. Shopping mode keeps every row where it stood as
  shopping began, and its head says how many are left. Cook mode opens at the step where it was
  left.
- **Larger windows.** The window decides, never the device, at widths of 600, 840 and 1200 dp. Under
  480 dp it counts as low. From 600 dp the tabs stand in a rail at the side, 104 dp wide, and every
  tab starts at the same left edge. Beside the rail a page begins below the status bar, so the photo
  of a recipe has round corners at its top, too. A single column of text is 600 dp wide and stands
  in the middle. From 840 dp a page with two kinds of content shows them side by side, each
  scrolling on its own: ingredients beside the steps, the lists beside the open one, the settings
  beside the page that is open. When the window gets narrower, that page stays, with all that is
  typed on it. The actions of a recipe stand in its head. From 1200 dp the cookbooks stand beside
  the recipes, and the plan has seven columns.
- **Low windows.** A phone held sideways has the actions in the head as well. In a window that is
  low and narrow, such as half of a split screen, they stay at the foot. Photos are flatter. A
  recipe has a small one beside its name, and cook mode sets its timers in rows instead of a dial.
  The editor keeps its one column, so that the keyboard stays open when the phone is turned. Where
  the keyboard leaves a sheet little room, the sheet shows only what is typed and what it finds.
- **Widgets.** Each size has its own layout instead of a squeezed one. The next dish is a photo with
  its name on it, as on Home, and the shopping list is rows with a circle to tap. A launcher can't
  load the app's typeface, so the words are drawn as pictures. They switch to a shorter form before
  they are cut, and in a narrow widget the name of the list has a row of its own below the plus.
  `widget_colors.xml` repeats the colours of `Color.kt` that the launcher itself needs, for a widget
  that is loading or has failed and for the samples in its widget picker.

### States

- **Nothing here yet.** A page with nothing in it yet shows three empty cards with the signs of what
  can go there, one sentence and the button that starts it. A list shows a few rows without words.
  Search, filters and counts appear only once there is something to search, filter or count, so no
  page shows a "0". A section of Home that waits for something is left out.
- **Nothing found.** One line, and the way on. After a search that is writing the recipe under the
  name that was searched for, after a filter it is taking the filter off.
- **What is left out.** What a recipe does not have is left out, not shown empty: empty stars would
  read as a poor rating, and "0 min" as a dish that takes no time.
- **Done.** What is ticked is struck through and turns grey. It stays where it is. An action that
  has done its work, such as adding a week to the list, turns into words with a tick, which lead to
  what it did. An icon without words gets the tick where its plus was.
- **Loading.** What loads shows its shape after 150 ms, headings and all, since mostly it is there
  sooner. A photo that is in memory in another size stands in until it is read. Work that takes
  longer says what it is doing, step by step, and that Aroma can be left meanwhile. The only spinner
  turns in a button, or in its place, while its action runs.
- **What went wrong.** An error of a field or a button stands under it, where it happened, and says
  what to do next. A page that cannot load says so with "Try again".

### Motion

- **Pages.** 150 ms for edges, 250 for a change of state, 220 for a page. Only the upper one of two
  pages moves: one that opens fades in over the one before it and drifts into place, and one that
  closes fades out and shows the one below. So no photo ever flickers. The back gesture plays the
  same under the finger. Nothing zooms or travels between screens. A sheet follows the back gesture
  down, and its shadow goes with it. Menus and messages fade in and drift, and Material's parts
  settle on springs that never overshoot. With the system's animations off, a page is there at once,
  and under the back gesture the upper one only fades.
- **What is done.** A tick is drawn from its short end to its long one, a line through a word from
  its start to its end. Stars fill one after the other. Each time the emblem in the settings comes
  into view, its leaves and ring grow out from under the mark and the name writes itself.
- **Lists.** A row that comes fades in where it lands, while the rows after it glide aside. A row
  that goes fades, then gives its room up. A row that is held rises with a shadow and follows the
  finger. A figure that changes rolls 40 % of its line, up as it counts up and down as it counts
  down.
- **Scrolling.** A photo at the top of a page slides away at half its pace. A week swiped sideways
  follows the finger, held back, and springs back where letting go would not turn it.
- **Pressing.** Buttons and cards give way to 0.97 and take a tint at 6 %, and a quick tap shows the
  whole press. A resting pointer tints at 4 %, and the keyboard's focus at 16 %, in the shape of
  what has it. The phone gives a tap where something is done: a tick, a switch, a step reached, a
  timer started, a dish planned.

### For everyone

- **Keyboard and mouse.** Everything works without touch. Esc goes back, out of a mode, a sheet or a
  page, and clears a field first; where there is no way back it does nothing rather than close
  Aroma. Ctrl with F searches, with N adds a recipe and with 1 to 4 opens a tab; in cook mode the
  arrows, space and the page keys turn the steps. Alt with an arrow moves a row where rows can be
  sorted. On the shopping list F2 opens an item and Del removes it. A right click opens what holding
  opens, at the pointer. What scrolls sideways shows arrows at its ends while the pointer rests on
  it.
- **Access.** Everything that takes a tap has words or a description for TalkBack; the screenshot
  tool checks it on every screen it renders. Icons beside words stay silent. Up to 130 % font size,
  Android's largest before version 14, text reads in full; rows move an action under their words
  where the column would get too narrow. Larger sizes, up to 200 %, must not break anything, but a
  long word may end in "…".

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
- **Voice.** The README, its pictures, the changelog and release notes are neutral: they describe
  Aroma and never address the reader, so no "you" and no "your". Only the app's own words do that. A
  line says what a feature is good for, not how it works. A feature goes by the name the app shows.
  One short example is welcome where it makes a line clear, such as "basics like salt and oil", but
  a list of them is not.
  - Not: "What can I cook?" on Home: tap the ingredients you have to see which recipes you can make.
  - But: "What can I cook?" shows which recipes can be made with the ingredients at hand.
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
screens that change with the window also show in German and light in a phone's split screen (411 ×
411 dp), on a phone held sideways (891 × 411), a tablet held upright (800 × 1280), tablets held
sideways (1024 × 768 and 1280 × 800) and in a desktop window (1600 × 1000). The tool lives in
`app/src/screenshots` and builds only with `-Pscreenshots`.
