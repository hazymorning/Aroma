# Changelog

## 1.7.0 – 2026-12-31

**New**
- A new look with large photos, for the app and the widgets
- Cook mode opens at the step where it was left, and a bar above the tabs leads back to it
- Timers count down in the notifications and can be paused or extended there
- "What can I cook?" puts missing ingredients on the shopping list
- Sorting ingredients and steps by dragging in the editor
- Search shows where in a recipe a word was found
- The meal plan shows when a week's ingredients are on the shopping list
- Settings open beside their list on tablets

**Better**
- A faster first sync with a large Mealie
- All recipes to choose from when planning a meal
- More amounts, units and times are recognized in recipes and steps
- The editor asks before unsaved changes are lost
- Cook mode says so when notifications are off and timers can't ring
- TalkBack names text fields and can move planned dishes
- A message when the phone is full, a photo can't be read or an app is missing

**Fixed**
- Photos no longer flash when a page opens
- Changes made while the AI reworks a recipe are kept, also when the rework is undone
- Recipes imported with AI keep their nutrition values and source
- Text typed for a new recipe stays when Android closes Aroma in the background
- A category or tag that was typed but not added is saved with the recipe
- Steps show the right ingredients and amounts, and keep their titles when edited
- Decimal amounts stay as the recipe has them, also in Mealie
- Recipes in posts with bold letters are read correctly
- A double tap no longer plans a dish twice or marks it as cooked twice
- Stopping a finished timer in cook mode also stops its alarm
- Shopping items stay checked when the page is left right away
- Undo in the meal plan puts a dish back in its place
- Cookbooks can be filled again after their category or tag was deleted
- Home, the meal plan and the Today widget move on to the new day
- Widgets and shortcuts open the right page
- Merging a backup no longer doubles recipes, lists and aisles that are there already
- Backups finish when Mealie is out of reach
- One change that Mealie refuses no longer stops the sync
- A bad connection to Mealie no longer doubles recipes, and deleted ones no longer come back
- Changes made in Mealie while a sync runs are kept
- Two different recipes of one name stay two when connecting to Mealie
- Recipes stay filed when categories or tags are put together in Mealie
- Ingredients and shopping items keep their names and amounts with Mealie
- Planned snacks, drinks and desserts sync with older versions of Mealie
- Signing in to another Mealie keeps the recipes on the phone

## 1.6.0 – 2026-12-20

**New**
- Home's sections can be moved, renamed and shown in other ways, on Home itself
- Recipes can be pinned to lists of their own on Home
- More sections for Home, such as dishes not cooked in a while
- Cookbooks and saved recipes on Home, in an order set by hand
- Recipes can be added to an empty cookbook from its page

**Better**
- Recipes can also be sorted by how often they were cooked
- Bolder section titles
- A few design improvements

## 1.5.0 – 2026-12-09

**New**
- Cookbooks and saved recipes on pages of their own

**Better**
- A floating "Add" button in the recipe list
- Tabs open their page at the top
- A few design improvements

**Fixed**
- Backups made by hand show as the last backup

## 1.4.0 – 2026-12-07

**New**
- Layouts for tablets, desktop windows and phones held sideways
- Ingredients beside the steps on large screens, on recipe pages and in cook mode
- The whole week at a glance in the meal plan on large screens
- Cookbooks and shopping lists in a column of their own on large screens
- Keyboard shortcuts and right-click menus

**Better**
- A note when your Mealie address isn't encrypted
- A few design improvements

**Fixed**
- Cookbooks keep their recipes when you rename a category or tag to one that already exists
- Recipes you keep after disconnecting from Mealie keep their photos
- Disconnecting from Mealie while it's out of reach signs Aroma out there later
- A shopping item you change while Mealie deletes it goes back to Mealie
- Quick taps on staples in the pantry no longer get lost

## 1.3.0 – 2026-12-07

**Better**
- Redesigned widgets
- Planning and moving dishes up to two weeks ahead
- An easier start for new users
- A few design improvements

**Fixed**
- Unsaved new recipes no longer stay in the recipe list

## 1.2.0 – 2026-12-06

Aroma now works on its own, and Mealie becomes optional.

**New**
- Everything works offline, without an account
- Import recipes from websites, texts and social media posts
- Optional AI with your own key, also for photos of recipes
- Backups by hand or on a schedule
- Two-way sync with Mealie, if you use it
- Your own cookbooks
- Share recipes as text
- Privacy overview in the settings

**Better**
- New logo and app icon
- Updating from 1.1 keeps all your data and your Mealie connection
- A few design improvements, especially on Home and in the settings

## 1.1.0 – 2026-11-29

**New**
- "What can I cook?" on Home: tap the ingredients you have and see which recipes you can make, and what's missing for the others.
- After you plan a dish, Aroma asks whether to add its ingredients to your shopping list. Basics like salt and oil are already unticked.

**Better**
- More natural German throughout the app.
- Importing a recipe shows each step with a check mark as it's done.

**Fixed**
- Imported recipes no longer get English cooking times when Aroma is set to German.
- The greeting on Home no longer asks what's for dinner when dinner is already planned.

## 1.0.0 – 2026-11-26

This is the first proper version of Aroma. It's now the app it was meant to be.

## 0.9.0 – 2026-11-25

**New**
- Home greets you with a few words that suit the time of day.
- Tap the logo at the end of the settings to open Aroma on GitHub.

**Better**
- Pages, sheets, menus and messages fade and glide into place instead of jumping or zooming, and the back gesture moves the page with your finger.
- The settings are tidier: cooking has a sheet of its own, and your account, its server and signing out share one box.
- Counts and amounts change softly, lists make room as items come and go, and a running timer shows its time on a dial.
- The week in the meal plan follows your finger when you swipe it.
- The shopping list stays above the keyboard while you add to it.

**Fixed**
- Today's date sits in the middle of its circle on Home.

## 0.8.1 – 2026-11-25

**Better**
- Signing out leaves nothing of the account on the phone, even when it was cut short, and takes back Aroma's access to Mealie as soon as Mealie answers again.
- Changes to a shopping list made without a connection wait for Mealie instead of trying again with every edit.

**Fixed**
- Signing out while Mealie is out of reach no longer closes the app.
- Cooking mode shows your own rating, not the recipe's average.
- "2 bis 3 EL Öl" scales both amounts, and a small amount scaled down no longer reads 0.
- Times like "1:20 h" count as an hour and twenty minutes among the quick recipes, for step timers and in the editor, which now also shows times like "PT45M".
- Filtering for quick recipes no longer lists one twice, which could close the app.
- The filter button also marks "long ago", and resetting the filters loads the list once.
- Messages with an undo no longer go missing.
- Home shows what is left to buy right after signing in.
- Timers already running ring on time once exact alarms are allowed.
- Widgets and timer alerts use the language chosen in the app, also on Android 8 to 12.
- A cancelled import stops at once.
- With the largest text on a small phone, menus no longer flicker.

## 0.8.0 – 2026-11-25

**New**
- A new logo, and a round app icon on a clear background; the settings end with a quiet version of the logo.
- Tap an ingredient where a step names it to tick it off, as in the list.
- Home greets you with a kitchen nickname that changes every day.
- Choose in the settings what Home shows; the shopping list is no longer on it unless you add it.
- Choose whether cooking mode shows the next step.

**Better**
- The meal plan is set on a clean grid: the days line up on the margin, every row is as tall as a picture, today says "Today" in sage, and an empty day has a slot to plan a dish in. Past days no longer offer to plan one.
- "Back to this week" has a line of its own under the week.

**Fixed**
- Search on Home now lands right in the search field.
- The recipes to plan for a day stand on the page margin and apart again, and "Deselect all" says what it does.

## 0.7.0 – 2026-11-24

**New**
- A new look, like a well-set cookbook: paper, ink and sage, a book face for recipes and calm, even spacing on every screen, in light and dark.
- Screens change with a quick, quiet fade.
- The meal plan shows the calendar week from Monday to Sunday: swipe to turn the week, and put the week's ingredients on your list at its end.

**Better**
- The recipe page reads like a cookbook: the times at a glance, amounts in their own column, and everything to manage it in the ⋯ menu.
- Home leads with today's meal, the week at a glance and ideas, each recipe once; save recipes with a bookmark ribbon instead of a heart.
- Large text and TalkBack work everywhere: nothing is cut off, and every button says what it does.

**Fixed**
- Long names break at sensible points, and short words are no longer hyphenated.
- Nothing runs under the status bar any more, and times like "PT1H20M" or "10–15 min" show as they should.

## 0.6.0 – 2026-11-24

**New**
- Say what kind of dish a recipe is, and pick or create categories and tags, in the editor or right on the recipe page.
- Home inspires: ideas for the time of day, dishes ready in 30 minutes, new and favourite recipes.

**Better**
- The Recipes tab helps you find something to cook: filter by meal, quick dishes or favourites, and add a recipe with a clear button.
- Pull down to refresh on every page, a calm tab bar across the bottom, and plan and shop stand out on a recipe.
- Amounts show in every step, where the recipe first names an ingredient.

**Fixed**
- Tap your star again to take a rating back.

## 0.5.0 – 2026-11-24

**New**
- Amounts in the steps: turn it on in the settings to read "75 g couscous" right in the step.
- The meal plan widget leads with the photo: just the photo at 1×1, the photo behind the name at 2×1 and 2×2.

**Better**
- Offline, your saved recipes show at once, and Aroma reconnects by itself when the server is back.
- Plan and shop are two large buttons, and the greeting stays on one line where it fits.
- In cooking mode, a swipe on the ingredient panel turns the step too.

## 0.4.2 – 2026-11-23

**New**
- Rework a recipe with AI: Mealie's AI puts its ingredients and steps in order.
- Share photos from other apps to Aroma to make a recipe from them.

**Better**
- Adding a recipe is calmer, and with AI on, Instagram posts go through Mealie's AI too.
- In cooking mode, the ingredients wait on a steady panel at the bottom.
- Smoother motion everywhere, the cook button at the bottom right, and your initial instead of your photo.

**Fixed**
- Long recipe names stay whole.

## 0.4.1 – 2026-11-23

**New**
- Import a recipe from photos, read by Mealie's AI.
- See which ingredients each step uses, in cooking mode and on the recipe page.

**Better**
- Instagram posts import in seconds. Aroma reads them itself and asks the AI only for posts in running text or to translate.

**Fixed**
- Emoji stay out of recipes, and amounts behind them scale again.

## 0.4.0 – 2026-11-23

**New**
- Widgets for today's meals and your shopping list, in every size. Tick items off right on the home screen.
- Recipes in your measures: as written, metric or US. Oven temperatures and pan sizes in the steps change too.

**Better**
- A calmer look that is the same on every screen.

**Fixed**
- Instagram posts import again, also when Instagram hides them from the app.

## 0.3.0 – 2026-11-23

**New**
- Posts from Instagram, TikTok and Facebook now arrive as one finished recipe. You can watch each step, and a notification tells you when it's ready.
- Cookbooks, the timeline and quick filters for each meal in the Recipes tab.
- Long-press a recipe or the app icon for what you do most.
- Put the whole week on your shopping list, and move planned meals.

**Better**
- Home suggests what fits the time of day, and the ingredients can show under every cooking step.
- A new app icon, and updates install right from the settings.

**Fixed**
- Lists refresh by themselves, and signing out works without a connection.

## 0.2.0 – 2026-11-23

**New**
- A calm new look, with hand-drawn icons and a floating navigation bar.
- Plan a recipe or put it on your shopping list right below its title.
- After cooking, Home asks how it tasted.

**Better**
- Imports from Instagram and other social media are much more reliable, even when the connection drops.
- Scrolling is smoother, photos appear faster, and recipes saved offline stay up to date.

**Fixed**
- Signing out also removes saved photos and timers, and shared links no longer carry tracking.

## 0.1.0 – 2026-11-22

The first version to try out.
- Browse, search and filter your recipes, and open your cookbooks.
- Scale servings, tick off ingredients and cook with large text and timers.
- Plan your week and shop with lists that also work offline.
- Import recipes from a link, from shared text or with Mealie's AI, or write your own.
