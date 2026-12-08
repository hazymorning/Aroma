package app.aroma.screenshots

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.Pantry
import app.aroma.core.model.Cookbook
import app.aroma.core.model.Filing
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.Organizers
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.Staple
import app.aroma.data.AromaError
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.AiSetup
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.BackupStatus
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import app.aroma.data.repository.OrganizerUse
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncStatus
import app.aroma.data.update.UpdateState
import app.aroma.feature.cook.CookActions
import app.aroma.feature.cook.CookScreen
import app.aroma.feature.cook.CookTimerUi
import app.aroma.feature.cook.CookUiState
import app.aroma.feature.editor.AddRecipeActions
import app.aroma.feature.editor.AddRecipeScreen
import app.aroma.feature.editor.AddRecipeUiState
import app.aroma.feature.editor.EditorActions
import app.aroma.feature.editor.EditorForm
import app.aroma.feature.editor.EditorScreen
import app.aroma.feature.editor.EditorUiState
import app.aroma.feature.editor.ImportJob
import app.aroma.feature.editor.ImportOutcome
import app.aroma.feature.editor.ImportPhoto
import app.aroma.feature.editor.PasteOffer
import app.aroma.feature.editor.PhotosNote
import app.aroma.feature.editor.ReworkJob
import app.aroma.feature.editor.ReworkRequest
import app.aroma.feature.home.Greeting
import app.aroma.feature.home.HomeActions
import app.aroma.feature.home.HomeScreen
import app.aroma.feature.home.HomeUiState
import app.aroma.feature.home.RateReminder
import app.aroma.feature.mealplan.AddMealSheet
import app.aroma.feature.mealplan.MealPlanActions
import app.aroma.feature.mealplan.MealPlanScreen
import app.aroma.feature.mealplan.MealPlanUiState
import app.aroma.feature.mealplan.PlanSearchState
import app.aroma.feature.pantry.OfferedFood
import app.aroma.feature.pantry.PantryActions
import app.aroma.feature.pantry.PantryScreen
import app.aroma.feature.pantry.PantryUiState
import app.aroma.feature.recipe.AddToListSheet
import app.aroma.feature.recipe.CookbookChoice
import app.aroma.feature.recipe.CookbookSheet
import app.aroma.feature.recipe.IngredientsToBuy
import app.aroma.feature.recipe.OrganizerSheet
import app.aroma.feature.recipe.PlanSheet
import app.aroma.feature.recipe.RatingSheet
import app.aroma.feature.recipe.RecipeActions
import app.aroma.feature.recipe.RecipeActionsMenu
import app.aroma.feature.recipe.RecipeScreen
import app.aroma.feature.recipe.RecipeUiState
import app.aroma.feature.recipe.ReworkSheet
import app.aroma.feature.recipes.CollectionActions
import app.aroma.feature.recipes.CollectionKind
import app.aroma.feature.recipes.CollectionScreen
import app.aroma.feature.recipes.CollectionsPane
import app.aroma.feature.recipes.CollectionsWidth
import app.aroma.feature.recipes.CookbookEditorSheet
import app.aroma.feature.recipes.CookbooksActions
import app.aroma.feature.recipes.CookbooksScreen
import app.aroma.feature.recipes.RecipeFilter
import app.aroma.feature.recipes.RecipesActions
import app.aroma.feature.recipes.RecipesScreen
import app.aroma.feature.recipes.RecipesUiState
import app.aroma.feature.settings.AiSettingsActions
import app.aroma.feature.settings.AiSettingsScreen
import app.aroma.feature.settings.AiSettingsUiState
import app.aroma.feature.settings.BackupActions
import app.aroma.feature.settings.BackupScreen
import app.aroma.feature.settings.BackupUiState
import app.aroma.feature.settings.ConnectionTest
import app.aroma.feature.settings.LicensesScreen
import app.aroma.feature.settings.MealieActions
import app.aroma.feature.settings.MealieScreen
import app.aroma.feature.settings.MealieUiState
import app.aroma.feature.settings.OrganizersActions
import app.aroma.feature.settings.OrganizersScreen
import app.aroma.feature.settings.OrganizersUiState
import app.aroma.feature.settings.PrivacyActions
import app.aroma.feature.settings.PrivacyScreen
import app.aroma.feature.settings.SettingsActions
import app.aroma.feature.settings.SettingsScreen
import app.aroma.feature.settings.SettingsUiState
import app.aroma.feature.shopping.AislesSheet
import app.aroma.feature.shopping.ItemSheet
import app.aroma.feature.shopping.ShoppingActions
import app.aroma.feature.shopping.ShoppingModeScreen
import app.aroma.feature.shopping.ShoppingScreen
import app.aroma.feature.shopping.ShoppingUiState
import app.aroma.onNodeWithWords
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalTabBarLift
import app.aroma.ui.components.TabBarLift
import app.aroma.ui.navigation.RailWidth
import app.aroma.ui.navigation.Tab
import app.aroma.ui.navigation.TabBar
import app.aroma.ui.navigation.TabBarHeight
import app.aroma.ui.navigation.TabRail
import app.aroma.ui.theme.LocalWindowLayout
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Every screen and sheet in its states, with sample content and [Extremes], in each [Look]. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ScreensScreenshotTest(private val look: Look) : ScreenshotTest() {
    private val german = look.locale == "de"
    private val sample = SampleData(german)

    /** In the larger windows, only the tests marked [InWindows] render; the others are skipped. */
    @get:Rule
    val windows =
        TestRule { base, description ->
            object : Statement() {
                override fun evaluate() {
                    assumeTrue(!look.isWindow || description.getAnnotation(InWindows::class.java) != null)
                    base.evaluate()
                }
            }
        }

    private fun t(de: String, en: String) = if (german) de else en

    @Before
    fun applyLook() {
        RuntimeEnvironment.setQualifiers(look.qualifiers)
        RuntimeEnvironment.setFontScale(look.fontScale)
        // The add screen offers the camera only when the device has one.
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }

    private fun shoot(name: String, interact: () -> Unit = {}, content: @Composable () -> Unit) =
        snapshot("${name}_$look", look, interact, content)

    /** Captures the whole page in a window tall enough to hold it. */
    private fun shootWhole(name: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("+h${WHOLE_PAGE}dp")
        shoot("${name}_whole", content = content)
    }

    /** Scrolls the list that holds [key]; with two panes, each has a list of its own. */
    private fun scrollTo(key: String): () -> Unit =
        {
            val holdsKey =
                SemanticsMatcher("holds the key $key") { node ->
                    (
                        node.config.getOrNull(SemanticsProperties.IndexForKey)?.invoke(key)
                            ?: -1
                    ) >=
                        0
                }
            composeRule.onNode(hasScrollToKeyAction() and holdsKey).performScrollToKey(key)
        }

    /** Scrolls a non-lazy page to its end. */
    private fun scrollToEnd() {
        composeRule.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, SCROLL_TO_END) }
    }

    /** Local device time, so dates and times read the same in any time zone. */
    private fun at(day: LocalDate, hour: Int, minute: Int): Instant = day.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()

    private val homeFull
        get() =
            HomeUiState(
                greeting = Greeting.Evening,
                name = "Mara",
                date = sample.today,
                week = sample.mealPlan,
                recent = sample.recipes.reversed(),
                meal = Meal.Dinner,
                suggestions = sample.recipes,
                suggestionsForMeal = true,
                quick = sample.recipes.reversed(),
                openItems = 8,
                toRate = sample.recipes.first().let { RateReminder(it.id, it.name, it.photo) },
                isLoading = false,
            )

    @Test
    @InWindows
    fun home() = shoot("home") { TabFrame(Tab.Home) { HomeScreen(homeFull, HomeActions()) } }

    /** The "nothing planned" card aligns to the page edge like every other card. */
    @Test
    fun homeNothingPlanned() =
        shoot("home_empty") {
            val state =
                HomeUiState(
                    greeting = Greeting.Morning,
                    date = sample.today,
                    week = sample.mealPlan.filter { it.date != sample.today },
                    recent = sample.recipes,
                    meal = Meal.Breakfast,
                    suggestions = sample.recipes.take(4),
                    suggestionsForMeal = true,
                    isLoading = false,
                )
            TabFrame(Tab.Home) { HomeScreen(state, HomeActions()) }
        }

    /** Late at night with a name: the greeting stays beside the buttons, its lines in balance. */
    @Test
    fun homeNight() =
        shoot("home_night") {
            TabFrame(Tab.Home) { HomeScreen(homeFull.copy(greeting = Greeting.Night, name = "Ben"), HomeActions()) }
        }

    /** A long name: the greeting is set a step smaller rather than pushing the buttons away. */
    @Test
    fun homeLongName() =
        shoot("home_long_name") {
            TabFrame(Tab.Home) { HomeScreen(homeFull.copy(greeting = Greeting.Afternoon, name = "Maximiliane"), HomeActions()) }
        }

    /** First launch without recipes: the greeting and the prompt to add one. */
    @Test
    @InWindows
    fun homeFirst() =
        shoot("home_first") {
            val state = HomeUiState(greeting = Greeting.Morning, date = sample.today, hasRecipes = false, isLoading = false)
            TabFrame(Tab.Home) { HomeScreen(state, HomeActions()) }
        }

    /** Right after the first recipe: what Home makes of a single one. */
    @Test
    fun homeOneRecipe() =
        shoot("home_one") {
            val first = sample.recipes.first()
            val state =
                HomeUiState(
                    greeting = Greeting.Morning,
                    date = sample.today,
                    recent = listOf(first),
                    suggestions = listOf(first),
                    isLoading = false,
                )
            TabFrame(Tab.Home) { HomeScreen(state, HomeActions()) }
        }

    /** Long compound titles for today and the suggestions, whole page. */
    @Test
    fun homeExtreme() =
        shootWhole("home_extreme") {
            val state =
                homeFull.copy(
                    date = Extremes.today,
                    week = Extremes.entries,
                    suggestions = Extremes.recipes,
                    openItems = 12,
                    toRate = Extremes.recipes[5].let { RateReminder(it.id, it.name, it.photo) },
                )
            TabFrame(Tab.Home) { HomeScreen(state, HomeActions()) }
        }

    /** Home with today's pantry picks in the box that finds what to cook. */
    @Test
    fun homePantry() =
        shoot("home_pantry") {
            TabFrame(Tab.Home) { HomeScreen(homeFull.copy(pantry = listOf("Zucchini", "Feta", t("Reis", "Rice"))), HomeActions()) }
        }

    /** Foods of the sample recipes, most used first. */
    private val pantryWords
        get() =
            listOf(
                t("Zwiebeln", "Onions"),
                t("Eier", "Eggs"),
                t("Tomaten", "Tomatoes"),
                t("Nudeln", "Pasta"),
                t("Reis", "Rice"),
                t("Kartoffeln", "Potatoes"),
                "Feta",
                t("Hähnchen", "Chicken"),
                "Zucchini",
                t("Sahne", "Cream"),
                t("Mehl", "Flour"),
                t("Knoblauch", "Garlic"),
            )

    private val pantryHave get() = listOf("Zucchini", "Feta", t("Eier", "Eggs"))

    private val pantryMatches
        get() =
            listOf(
                PantryMatch(sample.recipes[0], uses = 3, missing = emptyList()),
                PantryMatch(sample.recipes[2], uses = 2, missing = emptyList()),
                PantryMatch(sample.recipes[3], uses = 2, missing = listOf(t("Pinienkerne", "pine nuts"))),
                PantryMatch(sample.recipes[4], uses = 2, missing = listOf(t("Lachs", "salmon"), t("Sesam", "sesame"))),
                PantryMatch(
                    sample.recipes[1],
                    uses = 1,
                    missing = listOf(t("Kokosmilch", "coconut milk"), t("rote Currypaste", "red curry paste"), "Limette"),
                ),
                PantryMatch(
                    sample.recipes[5],
                    uses = 1,
                    missing = listOf(t("Hähnchen", "chicken"), "Mozzarella", t("rote Zwiebeln", "red onions")),
                ),
            )

    private val pantryFound
        get() =
            PantryUiState(
                have = pantryHave,
                words = pantryWords.map { OfferedFood(it, chosen = it in pantryHave) },
                meals = listOf(Meal.Breakfast, Meal.Dinner, Meal.Dessert),
                matches = pantryMatches,
                read = 6,
                total = 6,
                isLoaded = true,
            )

    private fun pantry(state: PantryUiState): @Composable () -> Unit = { PushedFrame(Tab.Home) { PantryScreen(state, PantryActions()) } }

    /** Nothing picked yet: recipe foods to tap, and the staples. */
    @Test
    @InWindows
    fun pantry() =
        shoot(
            "pantry",
            content =
                pantry(
                    PantryUiState(words = pantryWords.map { OfferedFood(it, chosen = false) }, read = 6, total = 6, isLoaded = true),
                ),
        )

    /** First run: placeholder pills until every recipe is read, with progress in the header. */
    @Test
    fun pantryGathering() =
        shoot(
            "pantry_gathering",
            content = pantry(PantryUiState(isGathering = true, read = 120, total = 340, isLoaded = true)),
        )

    @Test
    @InWindows
    fun pantryFound() = shoot("pantry_found", content = pantry(pantryFound))

    @Test
    fun pantryFoundWhole() = shootWhole("pantry_found", pantry(pantryFound))

    @Test
    fun pantryDinner() = shoot("pantry_dinner", content = pantry(pantryFound.copy(meal = Meal.Dinner)))

    @Test
    fun pantryTyping() =
        shoot(
            "pantry_typing",
            content =
                pantry(
                    pantryFound.copy(
                        query = "zuc",
                        words = listOf(t("Zucker", "Sugar"), t("Zuckerschoten", "Sugar snap peas")).map { OfferedFood(it, chosen = false) },
                    ),
                ),
        )

    /** Re-reading: matches from the recipes read so far while the rest load. */
    @Test
    fun pantryReading() =
        shoot("pantry_reading", content = pantry(pantryFound.copy(matches = pantryMatches.take(2), read = 120, total = 340)))

    @Test
    fun pantryNothing() =
        shoot(
            "pantry_nothing",
            content =
                pantry(
                    pantryFound.copy(
                        have = listOf("Quinoa"),
                        words = listOf(OfferedFood("Quinoa", chosen = true)) + pantryWords.map { OfferedFood(it, chosen = false) },
                        matches = emptyList(),
                    ),
                ),
        )

    /** The staples sublevel, with flour added to the first choice. */
    @Test
    fun pantryStaples() =
        shoot(
            "pantry_staples",
            interact = { composeRule.onNodeWithWords(t("Ändern", "Change")).performClick() },
            content = pantry(pantryFound.copy(staples = pantryFound.staples + Staple.Flour)),
        )

    /** Long compound words and names, whole page. */
    @Test
    fun pantryExtreme() =
        shootWhole("pantry_extreme") {
            val words =
                listOf(
                    "Frühlingszwiebeln",
                    "Rinderhackfleisch",
                    "Crème fraîche",
                    "Kichererbsen",
                    "Kirschtomaten",
                    "Mozzarella",
                    "Ei",
                )
            val matches =
                Extremes.recipes.mapIndexed { index, recipe ->
                    PantryMatch(recipe, uses = 1, missing = listOf("Zitronenabrieb", "Baiserpulver", "Erdbeerkonfitüre").take(index % 4))
                }
            PantryScreen(
                PantryUiState(
                    have = words.take(3),
                    words = words.mapIndexed { index, word -> OfferedFood(word, chosen = index < 3) },
                    meals = Meal.entries,
                    matches = matches,
                    read = 7,
                    total = 7,
                    isLoaded = true,
                ),
                PantryActions(),
            )
        }

    private fun recipe(state: RecipeUiState): @Composable () -> Unit = { PushedFrame(Tab.Recipes) { RecipeScreen(state, RecipeActions()) } }

    /** Unsaved and without stars unless given, as the page shows the user's own. */
    private fun recipeState(recipe: Recipe, favorite: Boolean = false, rating: Double? = null) =
        RecipeUiState(recipe = recipe.copy(isFavorite = favorite, rating = rating), isLoading = false)

    /** Favorited, with one ingredient checked. */
    private val pancakes get() = recipeState(sample.recipe, favorite = true).copy(checkedIngredients = setOf(1))

    @Test
    @InWindows
    fun recipe() = shoot("recipe", content = recipe(pancakes))

    /** Scrolled to the facts, under the collapsed header. */
    @Test
    @InWindows
    fun recipeScrolled() = shoot("recipe_scrolled", scrollTo("facts"), recipe(pancakes))

    /** Every field filled, favorited, with 30 grouped ingredients and a titled step. */
    @Test
    fun recipeFull() = shootWhole("recipe_full", recipe(recipeState(Extremes.full, favorite = true)))

    @Test
    fun recipeExtreme() = shoot("recipe_extreme", content = recipe(recipeState(Extremes.longTitle)))

    @Test
    @InWindows
    fun recipeBare() = shoot("recipe_bare", content = recipe(recipeState(Extremes.bare)))

    @Test
    @InWindows
    fun recipeLoading() = shoot("recipe_loading", content = recipe(RecipeUiState(isLoading = true)))

    /** Amounts in steps at six servings instead of four, e.g. "375 g Mehl" and "¾ Banane". */
    @Test
    fun recipeStepsWithAmounts() =
        shoot("recipe_steps_amounts", scrollTo("stepsHead"), recipe(recipeState(sample.recipe).copy(scale = 1.5, amountsInSteps = true)))

    /** US measures: the chip shows the choice, and metric amounts read as cups and ounces. */
    @Test
    fun recipeInUsMeasures() = shoot("recipe_us", scrollTo("facts"), recipe(recipeState(sample.recipe).copy(measures = MeasureSystem.US)))

    /** Editing categories and tags on the recipe page, dish kind first. */
    @Test
    fun recipeOrganizers() {
        fun organizer(name: String) = Organizer(name.lowercase(), name)
        val recipe = sample.recipe
        val group =
            Organizers(
                categories =
                    recipe.categories + listOf(t("Italienisch", "Italian"), t("Backen", "Baking"), t("Suppen", "Soups")).map(::organizer),
                tags = recipe.tags + organizer(t("Ofen", "Oven")),
            )
        shoot("recipe_organizers") {
            RecipeScreen(recipeState(recipe), RecipeActions())
            OrganizerSheet(Filing(recipe.categories + group.categories[1], recipe.tags), group, onFile = {}, onDismiss = {})
        }
    }

    /** A previous rating, with the hint on how to remove it. */
    @Test
    fun recipeRating() =
        shoot("recipe_rating") {
            RecipeScreen(recipeState(sample.recipe, rating = 4.0), RecipeActions())
            RatingSheet(rating = 4.0, onRate = {}, onDismiss = {})
        }

    /** The AI rework sheet over its recipe. */
    @Test
    fun recipeRework() =
        shoot("recipe_rework") {
            RecipeScreen(recipeState(sample.recipe).copy(aiAvailable = true), RecipeActions())
            ReworkSheet(translate = false, sendsTo = null, onRework = {}, onDismiss = {})
        }

    /** A rework in progress, its step under the actions while the recipe stays unchanged. */
    @Test
    fun recipeReworking() {
        val recipe = sample.recipe
        val rework =
            ReworkJob(
                id = UUID(0, 1),
                request = ReworkRequest(recipe.id, recipe.name, translateTo = null),
                // 12.5 s ago, so the clock shows 0:12 however long rendering takes.
                startedAt = System.currentTimeMillis() - 12_500,
                steps = listOf(ImportStep.ReadingRecipe),
            )
        shoot("recipe_reworking", content = recipe(recipeState(recipe).copy(aiAvailable = true, rework = rework)))
    }

    /** Plan sheet: a day of the coming week and the meal. */
    @Test
    @InWindows
    fun recipePlan() =
        shoot("recipe_plan") {
            RecipeScreen(recipeState(sample.recipe), RecipeActions())
            PlanSheet(today = sample.today, onPlan = { _, _ -> }, onDismiss = {})
        }

    /** Shop sheet: target list, servings, and what is at home left out. */
    @Test
    fun recipeShop() =
        shoot("recipe_shop") {
            RecipeScreen(recipeState(sample.recipe), RecipeActions())
            AddToListSheet(
                recipe = sample.recipe,
                scale = 1.0,
                lists =
                    listOf(
                        ShoppingListInfo("l1", t("Wocheneinkauf", "Weekly shop")),
                        ShoppingListInfo("l2", t("Drogerie", "Drugstore")),
                    ),
                onAdd = { _, _ -> },
                onDismiss = {},
            )
        }

    /** After planning, the same sheet moves on to the ingredients, staples unchecked. */
    @Test
    fun recipePlanned() =
        shoot("recipe_planned") {
            RecipeScreen(recipeState(sample.recipe), RecipeActions())
            PlanSheet(
                today = sample.today,
                onPlan = { _, _ -> },
                onDismiss = {},
                planned = LocalDate.now().plusDays(2),
                offer = {
                    IngredientsToBuy(
                        recipe = sample.recipe,
                        scale = 1.0,
                        lists = listOf(ShoppingListInfo("l1", t("Wocheneinkauf", "Weekly shop"))),
                        onAdd = { _, _ -> },
                        atHand =
                            sample.recipe.ingredients.indices.filterTo(mutableSetOf()) {
                                Pantry.atHand(sample.recipe.ingredients[it], emptyList(), Staple.DEFAULT)
                            },
                    )
                },
            )
        }

    /** Cookbook sheet: one holding the recipe, one to add it to, and one filled by a Mealie-only rule. */
    @Test
    fun recipeCookbooks() {
        val recipe = sample.recipe
        val filing = Filing(recipe.categories, recipe.tags)
        val organizers = Organizers(sample.categories, sample.tags)
        shoot("recipe_cookbooks") {
            RecipeScreen(recipeState(recipe), RecipeActions())
            CookbookSheet(
                choices = sample.cookbooks.map { CookbookChoice.of(it, filing, organizers, held = false) },
                onToggle = {},
                onCreate = {},
                onDismiss = {},
            )
        }
    }

    /** The long-press menu of a recipe in the list. */
    @Test
    @InWindows
    fun recipeMenu() =
        shoot("recipe_menu") {
            TabFrame(Tab.Recipes) { RecipesScreen(RecipesUiState(recipes = sample.recipes, isLoading = false), RecipesActions()) }
            RecipeActionsMenu(
                open = true,
                recipe = sample.recipes[1],
                anchor = null,
                isFavorite = true,
                onCook = {},
                onPlan = {},
                onShop = {},
                onCookbook = {},
                onToggleFavorite = {},
                onShare = {},
                onDismiss = {},
            )
        }

    private fun recipes(state: RecipesUiState): @Composable () -> Unit =
        { TabFrame(Tab.Recipes) { RecipesScreen(state, RecipesActions()) } }

    /** Library: search, cookbook shelf, then all recipes. */
    @Test
    @InWindows
    fun recipes() =
        shoot(
            "recipes",
            content =
                recipes(
                    RecipesUiState(
                        recipes = sample.recipes,
                        isLoading = false,
                        categories = sample.categories,
                        tags = sample.tags,
                        cookbooks = sample.cookbookCovers,
                    ),
                ),
        )

    /** From 1200 dp the collections stand beside the library, [cookbook] shown beside them if chosen. */
    private fun library(cookbook: Cookbook? = null): @Composable () -> Unit =
        {
            TabFrame(Tab.Recipes) {
                Row(Modifier.fillMaxSize()) {
                    CollectionsPane(
                        cookbooks = sample.cookbookCovers,
                        cookbook = cookbook?.id,
                        favoritesShown = false,
                        onShowAll = {},
                        onShowFavorites = {},
                        onShowCookbook = {},
                        onNewCookbook = {},
                        modifier = Modifier.width(CollectionsWidth),
                    )
                    Box(Modifier.weight(1f)) {
                        if (cookbook == null) {
                            val state =
                                RecipesUiState(
                                    recipes = sample.recipes,
                                    isLoading = false,
                                    categories = sample.categories,
                                    tags = sample.tags,
                                    cookbooks = sample.cookbookCovers,
                                )
                            RecipesScreen(state, RecipesActions(), shelf = false)
                        } else {
                            CollectionScreen(
                                kind = CollectionKind.Cookbook,
                                name = cookbook.name,
                                description = cookbook.description,
                                state = RecipesUiState(recipes = sample.recipes.take(4), isLoading = false),
                                actions = CollectionActions(onBack = null, onEdit = {}),
                            )
                        }
                    }
                }
            }
        }

    /** Only windows from 1200 dp show the collections beside the library. */
    @Test
    @InWindows
    fun recipesBesideCollections() {
        assumeTrue(look.width >= WIDE)
        shoot("recipes_collections", content = library())
    }

    @Test
    @InWindows
    fun cookbookBesideCollections() {
        assumeTrue(look.width >= WIDE)
        shoot("cookbook_collections", content = library(sample.cookbooks.first()))
    }

    /** Filtered to quick dinners: the subtitle says so, and matches replace the cookbooks. */
    @Test
    @InWindows
    fun recipesFiltered() =
        shoot(
            "recipes_filtered",
            content =
                recipes(
                    RecipesUiState(
                        recipes = sample.recipes.drop(2).take(3),
                        isLoading = false,
                        categories = sample.categories,
                        tags = sample.tags,
                        cookbooks = sample.cookbookCovers,
                        filter = RecipeFilter(meal = Meal.Dinner, quick = true),
                    ),
                ),
        )

    /** The filter sublevel: dish kind, quick and saved toggles, categories, tags, order and match count. */
    @Test
    @InWindows
    fun recipesFilter() =
        shoot("recipes_filter", interact = { composeRule.onNodeWithContentDescription("Filter").performClick() }) {
            TabFrame(Tab.Recipes) {
                RecipesScreen(
                    RecipesUiState(
                        recipes = sample.recipes.drop(2).take(3),
                        isLoading = false,
                        categories = sample.categories,
                        tags = sample.tags,
                        cookbooks = sample.cookbookCovers,
                        filter = RecipeFilter(meal = Meal.Dinner, favoritesOnly = true, tags = setOf(sample.tags.first())),
                    ),
                    RecipesActions(),
                )
            }
        }

    /** An unused filter: no reset, and the button shows all recipes. */
    @Test
    fun recipesFilterUnused() =
        shoot("recipes_filter_unused", interact = { composeRule.onNodeWithContentDescription("Filter").performClick() }) {
            TabFrame(Tab.Recipes) {
                RecipesScreen(
                    RecipesUiState(
                        recipes = sample.recipes,
                        isLoading = false,
                        categories = sample.categories,
                        tags = sample.tags,
                        cookbooks = sample.cookbookCovers,
                    ),
                    RecipesActions(),
                )
            }
        }

    /** A meal with no recipes yet, as in a new collection: the page explains how to file some. */
    @Test
    fun recipesMealUnfiled() =
        shoot("recipes_meal_unfiled", content = recipes(RecipesUiState(isLoading = false, filter = RecipeFilter(meal = Meal.Lunch))))

    /** Long compound titles and the shortest in the grid, two favorited. */
    @Test
    fun recipesExtreme() {
        val saved = setOf("k0", "k5")
        shoot(
            "recipes_extreme",
            content = recipes(RecipesUiState(recipes = Extremes.recipes.map { it.copy(isFavorite = it.id in saved) }, isLoading = false)),
        )
    }

    /** Search results as rows. */
    @Test
    @InWindows
    fun recipesSearch() =
        shoot(
            "recipes_search",
            content =
                recipes(
                    RecipesUiState(filter = RecipeFilter(query = "Blech"), recipes = Extremes.recipes.take(3), isLoading = false),
                ),
        )

    /** First launch: no recipes yet. */
    @Test
    @InWindows
    fun recipesFirst() = shoot("recipes_first", content = recipes(RecipesUiState(isLoading = false)))

    /** The library with its first recipe. */
    @Test
    fun recipesOne() = shoot("recipes_one", content = recipes(RecipesUiState(recipes = sample.recipes.take(1), isLoading = false)))

    /** A search without results. */
    @Test
    fun recipesEmpty() =
        shoot(
            "recipes_empty",
            content = recipes(RecipesUiState(filter = RecipeFilter(query = "Zwetschgendatschi"), recipes = emptyList(), isLoading = false)),
        )

    /** A cookbook page with its edit button. */
    private fun cookbookPage(): @Composable () -> Unit =
        {
            val book = sample.cookbooks.first()
            PushedFrame(Tab.Recipes) {
                CollectionScreen(
                    kind = CollectionKind.Cookbook,
                    name = book.name,
                    description = book.description,
                    state = RecipesUiState(recipes = sample.recipes.take(4), isLoading = false),
                    actions = CollectionActions(onEdit = {}),
                )
            }
        }

    @Test
    @InWindows
    fun cookbook() = shoot("cookbook", content = cookbookPage())

    /** Every cookbook by its cover, opened from the library's head. */
    @Test
    @InWindows
    fun cookbooks() = shoot("cookbooks") { PushedFrame(Tab.Recipes) { CookbooksScreen(sample.cookbookCovers, CookbooksActions()) } }

    /** No cookbook yet: the page offers to start one. */
    @Test
    fun cookbooksNone() = shoot("cookbooks_none") { PushedFrame(Tab.Recipes) { CookbooksScreen(emptyList(), CookbooksActions()) } }

    /** The saved recipes, opened from the library's head. */
    private fun savedPage(recipes: List<RecipeSummary>): @Composable () -> Unit =
        {
            PushedFrame(Tab.Recipes) {
                CollectionScreen(
                    kind = CollectionKind.Saved,
                    name = t("Gemerkt", "Saved"),
                    description = "",
                    state = RecipesUiState(recipes = recipes, isLoading = false),
                    actions = CollectionActions(),
                )
            }
        }

    @Test
    @InWindows
    fun saved() = shoot("saved", content = savedPage(sample.recipes.take(3).map { it.copy(isFavorite = true) }))

    @Test
    fun savedNone() = shoot("saved_none", content = savedPage(emptyList()))

    /** Editing a cookbook: name, description, and the categories and tags it collects. */
    @Test
    fun cookbookEdit() =
        shoot("cookbook_edit") {
            cookbookPage()()
            CookbookEditorSheet(
                cookbook = sample.cookbooks.first(),
                organizers = Organizers(sample.categories, sample.tags),
                onSave = { _, _, _ -> },
                onDismiss = {},
                onDelete = {},
            )
        }

    private fun plan(state: MealPlanUiState): @Composable () -> Unit =
        { TabFrame(Tab.MealPlan) { MealPlanScreen(state, MealPlanActions()) } }

    @Test
    @InWindows
    fun mealPlan() =
        shoot(
            "mealplan",
            content = plan(MealPlanUiState(today = sample.today, weekStart = sample.today, days = sample.week, isLoading = false)),
        )

    /** A week in progress, whole page: a past day, today's longest and shortest titles, and empty slots. */
    @Test
    fun mealPlanExtreme() =
        shootWhole(
            "mealplan_extreme",
            plan(
                MealPlanUiState(
                    today = Extremes.today,
                    weekStart = Extremes.monday,
                    days = Extremes.week,
                    weekItems = 46,
                    isLoading = false,
                ),
            ),
        )

    @Test
    @InWindows
    fun mealPlanEmpty() =
        shoot(
            "mealplan_empty",
            content =
                plan(MealPlanUiState(today = Extremes.today, weekStart = Extremes.monday, days = Extremes.emptyWeek, isLoading = false)),
        )

    /** The week crossing into December, with the link back to this week. */
    @Test
    fun mealPlanNextMonth() =
        shoot(
            "mealplan_next_month",
            content =
                plan(
                    MealPlanUiState(
                        today = Extremes.today,
                        weekStart = Extremes.nextMonday,
                        days = Extremes.turnOfMonth,
                        isLoading = false,
                    ),
                ),
        )

    /** Adding to a day: meal, recipe or note, and tappable recipes on the margin, 12 dp apart. */
    @Test
    @InWindows
    fun mealPlanAdd() =
        shoot("mealplan_add") {
            AddMealSheet(
                date = sample.today.plusDays(3),
                today = sample.today,
                search = PlanSearchState(results = sample.recipes),
                onSearch = {},
                onAdd = { _, _, _, _ -> },
                onAddRecipe = {},
                onDismiss = {},
            )
        }

    /** Planning a dish by its name instead of a recipe: what there is and a note, each asked inside its field. */
    @Test
    fun mealPlanAddByName() =
        shoot("mealplan_add_name", interact = { composeRule.onNodeWithWords(t("Ohne Rezept", "Without a recipe")).performClick() }) {
            AddMealSheet(
                date = sample.today.plusDays(3),
                today = sample.today,
                search = PlanSearchState(results = sample.recipes),
                onSearch = {},
                onAdd = { _, _, _, _ -> },
                onAddRecipe = {},
                onDismiss = {},
            )
        }

    /** Adding to a day before there are recipes: a note is the way. */
    @Test
    fun mealPlanAddFirst() =
        shoot("mealplan_add_first") {
            AddMealSheet(
                date = sample.today,
                today = sample.today,
                search = PlanSearchState(hasRecipes = false),
                onSearch = {},
                onAdd = { _, _, _, _ -> },
                onAddRecipe = {},
                onDismiss = {},
            )
        }

    private fun shopping(list: ShoppingList?, settling: Map<String, Boolean> = emptyMap()): @Composable () -> Unit =
        {
            TabFrame(Tab.Shopping) {
                ShoppingScreen(
                    ShoppingUiState(
                        lists =
                            listOfNotNull(
                                list?.let { ShoppingListInfo(it.id, it.name) },
                                ShoppingListInfo("2", t("Drogerie", "Pharmacy")),
                            ),
                        list = list,
                        isLoading = false,
                        settlingChecks = settling,
                        openCounts = mapOf("2" to 3),
                    ),
                    ShoppingActions(),
                )
            }
        }

    /** Shopping mode over [list], checking [tick] after it opens so the rows stay in place. */
    @Composable
    private fun ShoppingModeFrame(list: ShoppingList, tick: Set<String>) {
        var shown by remember { mutableStateOf(list) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            shown = shown.copy(items = shown.items.map { if (it.id in tick) it.copy(checked = true) else it })
        }
        ShoppingModeScreen(
            state = ShoppingUiState(lists = listOf(ShoppingListInfo(list.id, list.name)), list = shown, isLoading = false),
            onToggle = {},
            onClose = {},
        )
    }

    /** One item just checked, struck through a moment before it moves to the basket. */
    @Test
    @InWindows
    fun shopping() = shoot("shopping", content = shopping(sample.shoppingList, mapOf(sample.shoppingList.items[1].id to true)))

    /** List menu: whole-list actions first, then the lists. */
    @Test
    @InWindows
    fun shoppingMenu() =
        shoot(
            "shopping_menu",
            interact = { composeRule.onNodeWithContentDescription(t("Weitere Optionen", "More options")).performClick() },
            content = shopping(sample.shoppingList),
        )

    /** Three items checked and struck through in place, the progress bar a third full. */
    @Test
    @InWindows
    fun shoppingMode() = shoot("shopping_mode") { ShoppingModeFrame(sample.shoppingList, tick = setOf("i1", "i2", "i5")) }

    /** Everything checked: the header says so and "Done" sits at the bottom. */
    @Test
    @InWindows
    fun shoppingModeDone() =
        shoot("shopping_mode_done") {
            ShoppingModeFrame(
                sample.shoppingList,
                tick =
                    sample.shoppingList.items
                        .map { it.id }
                        .toSet(),
            )
        }

    /** Deep in a long list, the aisle header sticks to the top. */
    @Test
    fun shoppingModeScrolled() =
        shoot(
            "shopping_mode_scrolled",
            interact = { composeRule.onNode(hasScrollToKeyAction()).performScrollToKey(Extremes.longList.items[SCROLLED_INTO_AISLE].id) },
        ) { ShoppingModeFrame(Extremes.longList, tick = setOf("i1", "i2")) }

    /** Item sheet: text and aisle, with the hint that Aroma remembers the aisle. */
    @Test
    @InWindows
    fun shoppingItem() =
        shoot("shopping_item") {
            shopping(sample.shoppingList)()
            ItemSheet(sample.shoppingList.items.last(), aisles = sample.shoppingList.aisles, onSave = { _, _ -> }, onDismiss = {})
        }

    /** Aisles in shop order with drag handles and the add button. */
    @Test
    fun shoppingAisles() =
        shoot("shopping_aisles") {
            shopping(sample.shoppingList)()
            AislesSheet(sample.shoppingList.aisles, onOrder = {}, onCreate = {}, onRename = { _, _ -> }, onDelete = {}, onDismiss = {})
        }

    /** An item dragged down its aisle, lifted with a shadow while the passed row glides up. */
    @Test
    fun shoppingDrag() =
        shoot(
            "shopping_drag",
            interact = {
                val avocados = composeRule.onNodeWithWords(t("2 Avocados", "2 avocados"), substring = true)
                avocados.performTouchInput { down(center) }
                composeRule.mainClock.advanceTimeBy(HOLD_MILLIS)
                avocados.performTouchInput { moveBy(Offset(0f, 80.dp.toPx())) }
                composeRule.mainClock.advanceTimeBy(HOLD_MILLIS)
            },
            content = shopping(sample.shoppingList),
        )

    @Test
    fun shoppingExtreme() = shootWhole("shopping_extreme", shopping(Extremes.longList))

    @Test
    @InWindows
    fun shoppingEmptyList() = shoot("shopping_empty", content = shopping(sample.shoppingList.copy(items = emptyList())))

    /** First launch: the one list made on demand, still empty. */
    @Test
    fun shoppingFirst() =
        shoot("shopping_first") {
            val list = ShoppingList("1", t("Einkaufsliste", "Shopping list"), emptyList())
            TabFrame(Tab.Shopping) {
                ShoppingScreen(
                    ShoppingUiState(lists = listOf(ShoppingListInfo(list.id, list.name)), list = list, isLoading = false),
                    ShoppingActions(),
                )
            }
        }

    @Test
    fun shoppingNoList() =
        shoot("shopping_no_list") { TabFrame(Tab.Shopping) { ShoppingScreen(ShoppingUiState(isLoading = false), ShoppingActions()) } }

    /** The curry's nine-ingredient step with inline amounts, two checked, and a running timer. */
    @Test
    @InWindows
    fun cook() =
        shoot("cook") {
            val timer = CookTimerUi(1, t("Schritt 2", "Step 2"), remainingSeconds = 432, isRunning = true, totalSeconds = 600)
            val state =
                CookUiState(
                    recipe = sample.curry,
                    isLoading = false,
                    amountsInSteps = true,
                    checkedIngredients = setOf(1, 6),
                )
            CookScreen(state, CookActions(), timers = { listOf(timer) }, initialPage = 1)
        }

    /** All ingredients by section in the step's box. */
    @Test
    @InWindows
    fun cookAllIngredients() =
        shoot("cook_all_ingredients") {
            val state =
                CookUiState(
                    recipe = sample.recipe,
                    isLoading = false,
                    ingredientsInSteps = IngredientsInSteps.All,
                    checkedIngredients = setOf(0, 2),
                )
            CookScreen(state, CookActions(), initialPage = 1)
        }

    /** A titled step of the 30-ingredient recipe. */
    @Test
    fun cookTitled() =
        shoot("cook_titled") { CookScreen(CookUiState(recipe = Extremes.full, isLoading = false), CookActions(), initialPage = 2) }

    @Test
    fun cookLandscape() {
        RuntimeEnvironment.setQualifiers("+w${Look.PHONE_HEIGHT}dp-h${look.width}dp-land")
        shoot("cook_landscape") { CookScreen(CookUiState(recipe = sample.curry, isLoading = false), CookActions(), initialPage = 1) }
    }

    @Test
    @InWindows
    fun cookDone() =
        shoot("cook_done") {
            CookScreen(
                CookUiState(recipe = sample.recipe.copy(rating = 4.0), isLoading = false),
                CookActions(),
                initialPage = sample.recipe.steps.size,
            )
        }

    /** Mealie reads links the phone can't parse and, with its AI, anything including photos. */
    private val mealieReading = ServerReading(address = MEALIE, links = true, ai = true, aiPhotos = true)

    /** The built-in AI service, on, with a saved key. */
    private val ownAi = AiSettingsState(AiSetup(), on = true, hasKey = true, disclosed = true, configured = true, server = mealieReading)

    /** Weekly automatic backup to a folder. */
    private val autoBackup
        get() =
            AutoBackupState(
                folder = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAroma",
                folderName = t("Aroma-Backups", "Aroma backups"),
                interval = BackupInterval.Weekly,
            )

    /** The last backup, made at night. */
    private val backupStatus get() = BackupStatus(last = at(sample.today, 3, 12))

    /** Named household, AI on, Mealie connected and weekly backups. */
    private val settingsState
        get() =
            SettingsUiState(
                name = "Mara",
                recipeCount = 128,
                dynamicColorAvailable = true,
                version = "1.2.0",
                ai = ownAi,
                backup = backupStatus,
                sync = connectedMealie.status,
            )

    @Test
    @InWindows
    fun settings() = shoot("settings") { PushedFrame(Tab.Home) { SettingsScreen(settingsState, SettingsActions()) } }

    /** The page top with no name set, Mealie unconnected and no backup made. */
    @Test
    fun settingsFirst() =
        shoot("settings_first") {
            PushedFrame(Tab.Home) { SettingsScreen(SettingsUiState(dynamicColorAvailable = true, version = "1.2.0"), SettingsActions()) }
        }

    /** The page end: the signature, with room below it. */
    @Test
    fun settingsEnd() =
        shoot("settings_end", interact = ::scrollToEnd) {
            PushedFrame(Tab.Home) { SettingsScreen(settingsState, SettingsActions()) }
        }

    /** The cooking settings sheet. */
    @Test
    @InWindows
    fun settingsCooking() =
        shoot(
            "settings_cooking",
            interact = { composeRule.onNodeWithWords(t("Kochmodus und Mengen", "Cook mode and amounts")).performScrollTo().performClick() },
        ) {
            PushedFrame(Tab.Home) { SettingsScreen(settingsState, SettingsActions()) }
        }

    /** An AI on the local network, named by its long host, whole page. */
    @Test
    fun settingsExtreme() =
        shootWhole("settings_extreme") {
            val ai = AiSetup(AiProvider.OpenAiCompatible, "http://server.familie-berger-schoenfeld.fritz.box:8080/v1", model = "")
            PushedFrame(Tab.Home) { SettingsScreen(settingsState.copy(ai = ownAi.copy(setup = ai, hasKey = false)), SettingsActions()) }
        }

    @Test
    fun settingsUpdate() =
        shoot(
            "settings_update",
            interact = { composeRule.onNodeWithWords(t("Open-Source-Lizenzen", "Open source licenses")).performScrollTo() },
        ) {
            val state = settingsState.copy(update = UpdateState.Available("1.2.1", "", 1), checkUpdatesAtStart = true)
            PushedFrame(Tab.Home) { SettingsScreen(state, SettingsActions()) }
        }

    /** What leaves the phone with AI and Mealie on, what never happens, and how the rest is kept. */
    @Test
    @InWindows
    fun privacy() =
        shootWhole("privacy") {
            PushedFrame(
                Tab.Home,
            ) { PrivacyScreen(settingsState.copy(checkUpdatesAtStart = true), mealieReadsLinks = true, PrivacyActions()) }
        }

    /** Nothing set up yet: only imports leave the phone. */
    @Test
    fun privacyFirst() =
        shoot("privacy_first") {
            PushedFrame(Tab.Home) { PrivacyScreen(SettingsUiState(version = "1.2.0"), mealieReadsLinks = false, PrivacyActions()) }
        }

    /** Categories and tags with recipe counts, and rows to add new ones. */
    @Test
    @InWindows
    fun organizers() =
        shoot("organizers") {
            val state =
                OrganizersUiState(
                    categories = sample.categories.zip(listOf(14, 23, 6, 9), ::OrganizerUse),
                    tags = sample.tags.zip(listOf(31, 7), ::OrganizerUse),
                )
            PushedFrame(Tab.Home) { OrganizersScreen(state, OrganizersActions()) }
        }

    /** The built-in AI service on: key saved, model chosen, test passed. */
    @Test
    @InWindows
    fun aiSettings() =
        shoot("ai") {
            PushedFrame(Tab.Home) {
                AiSettingsScreen(
                    AiSettingsUiState(ai = ownAi, test = ConnectionTest.Answered(listOf(ownAi.setup.model))),
                    AiSettingsActions(),
                )
            }
        }

    /** The key's sheet: its title names the field, which says the rest inside it. */
    @Test
    fun aiKey() =
        shoot("ai_key", interact = { composeRule.onNodeWithWords(t("Schlüssel", "Key")).performClick() }) {
            PushedFrame(Tab.Home) { AiSettingsScreen(AiSettingsUiState(ai = ownAi), AiSettingsActions()) }
        }

    /** The model's sheet, named the same way. */
    @Test
    fun aiModel() =
        shoot("ai_model", interact = { composeRule.onNodeWithWords(t("Modell", "Model")).performClick() }) {
            PushedFrame(Tab.Home) { AiSettingsScreen(AiSettingsUiState(ai = ownAi), AiSettingsActions()) }
        }

    /** Mealie's AI chosen: ready for text, links and photos without a key in Aroma. */
    @Test
    fun aiSettingsMealie() =
        shoot("ai_mealie") {
            val ai = ownAi.copy(setup = AiSetup(AiProvider.Mealie, MEALIE, model = ""), hasKey = false)
            PushedFrame(Tab.Home) { AiSettingsScreen(AiSettingsUiState(ai = ai), AiSettingsActions()) }
        }

    /** Not connected: what Mealie adds, with an address typed in to search. */
    @Test
    @InWindows
    fun mealie() = shoot("mealie") { PushedFrame(Tab.Home) { MealieScreen(MealieUiState(address = MEALIE_TYPED), MealieActions()) } }

    /** Mealie found: its version, and sign-in by password or token. */
    @Test
    fun mealieSignIn() =
        shoot("mealie_sign_in") {
            val state =
                MealieUiState(
                    address = MEALIE_TYPED,
                    server = FoundServer(MEALIE, MEALIE_VERSION, passwordSignIn = true),
                    username = "mara@example.com",
                )
            PushedFrame(Tab.Home) { MealieScreen(state, MealieActions()) }
        }

    /** A Mealie typed with http:// on the internet: the sign-in warns that it is not encrypted. */
    @Test
    fun mealieSignInClear() =
        shoot("mealie_sign_in_clear") {
            val state =
                MealieUiState(
                    address = "http://mealie.example.com",
                    server = FoundServer("http://mealie.example.com", MEALIE_VERSION, passwordSignIn = true, inTheClear = true),
                    username = "mara@example.com",
                )
            PushedFrame(Tab.Home) { MealieScreen(state, MealieActions()) }
        }

    /** Connected: account, last sync, all photos kept on the device, and Mealie reading links. */
    private val connectedMealie
        get() =
            MealieUiState(
                status =
                    SyncStatus(
                        account = SyncAccount(MEALIE, "Mara Berger", MEALIE_VERSION),
                        lastSynced = at(sample.today, 18, 42),
                        photosOffline = true,
                    ),
                reading = mealieReading,
            )

    @Test
    fun mealieConnected() = shoot("mealie_connected") { PushedFrame(Tab.Home) { MealieScreen(connectedMealie, MealieActions()) } }

    @Test
    fun mealieConnectedWhole() = shootWhole("mealie_connected") { PushedFrame(Tab.Home) { MealieScreen(connectedMealie, MealieActions()) } }

    /** Manual backup, and weekly automatic backups with the last run time. */
    @Test
    @InWindows
    fun backup() =
        shoot("backup") {
            PushedFrame(Tab.Home) { BackupScreen(BackupUiState(status = backupStatus, auto = autoBackup), BackupActions()) }
        }

    /** A backup to restore: contents, creation time and app version, and both restore modes. */
    @Test
    fun backupRestore() =
        shoot("backup_restore") {
            val preview =
                BackupPreview(
                    createdAt = at(sample.today.minusDays(7), 3, 12),
                    app = "1.2.0",
                    recipes = 48,
                    cookbooks = 3,
                    meals = 12,
                    shoppingLists = 2,
                )
            PushedFrame(
                Tab.Home,
            ) { BackupScreen(BackupUiState(status = backupStatus, auto = autoBackup, preview = preview), BackupActions()) }
        }

    @Test
    fun licenses() = shoot("licenses") { PushedFrame(Tab.Home) { LicensesScreen(onBack = {}) } }

    private fun add(state: AddRecipeUiState): @Composable () -> Unit = { AddRecipeScreen(state, AddRecipeActions()) }

    private val addReady = AddRecipeUiState(aiAvailable = true, photosAvailable = true)

    /** The opened add screen: one field, the AI options as pills, and the non-link sources below. */
    @Test
    @InWindows
    fun addRecipe() = shoot("add", content = add(addReady))

    /** As a new user first sees it: no AI set up yet, so photos ask for one. */
    @Test
    fun addRecipeFirst() = shoot("add_first", content = add(AddRecipeUiState()))

    /** A link copied elsewhere, offered under the empty field. */
    @Test
    fun addRecipeClipboard() = shoot("add_clipboard", content = add(addReady.copy(copied = PasteOffer.Link)))

    /** A pasted link for AI reading and translation, with a since-copied caption offered below. */
    @Test
    fun addRecipeLink() =
        shoot("add_link", content = add(addReady.copy(input = sample.importLink, translate = true, copied = PasteOffer.Text)))

    /** A caption below its link, read without AI, which also turns off translation. */
    @Test
    fun addRecipeText() =
        shoot("add_text", content = add(addReady.copy(input = "${sample.importPost}\n\n${sample.importCaption}", useAi = false)))

    /** Two photos for the AI with tiles for more; the AI chip hides, as photos always need AI. */
    @Test
    fun addRecipeWithPhotos() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photos =
            sample.importPhotos.map { name ->
                val file = File(context.cacheDir, name)
                file.outputStream().use { photo(name).compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                ImportPhoto(file)
            }
        shoot("add_photos", content = add(addReady.copy(photos = photos)))
    }

    /** Photos shared without an AI to read them are set aside, with the reason shown. */
    @Test
    fun addRecipePhotosUnreadable() = shoot("add_photos_unreadable", content = add(AddRecipeUiState(photosNote = PhotosNote.Unreadable)))

    /** A post importing on the device: the import button becomes its progress, and the rest hides. */
    @Test
    @InWindows
    fun addRecipeImporting() {
        val job =
            ImportJob(
                request = ImportRequest(sample.importPost, useAi = true),
                // 23.5 s ago, so the clock shows 0:23 however long rendering takes.
                startedAt = System.currentTimeMillis() - 23_500,
                steps = listOf(ImportStep.ReadingPost, ImportStep.ReadingRecipe, ImportStep.AddingPhoto),
            )
        shoot("add_importing", content = add(addReady.copy(input = sample.importPost, import = job)))
    }

    /** The same post read by Mealie's AI while the phone waits. */
    @Test
    fun addRecipeImportingAtMealie() {
        val job =
            ImportJob(
                request = ImportRequest(sample.importPost, useAi = true),
                startedAt = System.currentTimeMillis() - 23_500,
                steps = listOf(ImportStep.ReadingPost, ImportStep.ToServer, ImportStep.ReadingRecipe),
            )
        shoot("add_importing_mealie", content = add(addReady.copy(input = sample.importPost, import = job)))
    }

    /** An unreadable post: advice below the button, and a since-copied caption offered to paste. */
    @Test
    fun addRecipeError() {
        val job =
            ImportJob(
                request = ImportRequest(sample.importPost, useAi = true),
                startedAt = System.currentTimeMillis() - 41_000,
                steps = listOf(ImportStep.ReadingPost),
                outcome = ImportOutcome.Failed(AromaError.ImportFailed(AromaError.ImportFailed.Reason.PostUnreadable)),
            )
        shoot("add_error", content = add(addReady.copy(input = sample.importPost, copied = PasteOffer.Text, import = job)))
    }

    private val editorState: EditorUiState
        get() {
            val recipe = sample.recipe
            val form =
                EditorForm(
                    name = recipe.name,
                    description = recipe.description,
                    servings = "4",
                    prepMinutes = "10",
                    cookMinutes = "15",
                    totalMinutes = "25",
                    ingredients =
                        t(
                            "# Für den Teig\n250 g Mehl\n2 EL Zucker\n1 ½ TL Backpulver\n1 Prise Salz\n2 Eier\n300 ml Milch",
                            "# For the batter\n250 g flour\n2 tbsp sugar\n1 ½ tsp baking powder\n1 pinch salt\n2 eggs\n300 ml milk",
                        ),
                    steps = recipe.steps.map { it.text },
                    categories = recipe.categories,
                    tags = recipe.tags,
                )
            return EditorUiState(
                form = form,
                allCategories = recipe.categories,
                allTags = recipe.tags + recipe.tools,
                currentImage = recipe.photo,
                isLoading = false,
            )
        }

    @Test
    @InWindows
    fun editor() = shoot("editor") { EditorScreen(editorState, EditorActions()) }

    /** The whole editor: facts, dish kind, ingredient and step rows, categories and tags. */
    @Test
    fun editorWhole() = shootWhole("editor") { EditorScreen(editorState, EditorActions()) }

    /** A snackbar with its action, in inverted colours readable in both themes. */
    @Test
    @InWindows
    fun snackbar() =
        shoot("snackbar") {
            val state = remember { SnackbarHostState() }
            LaunchedEffect(state) {
                state.showSnackbar(
                    t("Nicht mehr gemerkt", "No longer saved"),
                    actionLabel = t("Rückgängig", "Undo"),
                    duration = SnackbarDuration.Indefinite,
                )
            }
            Box(Modifier.fillMaxSize()) { AromaSnackbarHost(state, Modifier.align(Alignment.BottomCenter).padding(bottom = SNACKBAR_LIFT)) }
        }

    /** A tab page with the tab bar at the bottom, above typical gesture navigation. */
    @Composable
    private fun TabFrame(tab: Tab, page: @Composable () -> Unit) {
        if (LocalWindowLayout.current.tabsAtSide) {
            RailFrame(tab, page)
            return
        }
        val lift = remember { TabBarLift() }
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalBottomBarInset provides TabBarHeight + GESTURE_NAVIGATION,
                LocalTabBarLift provides lift,
                content = page,
            )
            TabBar(
                selected = tab,
                onSelect = {},
                navigationInset = GESTURE_NAVIGATION,
                raised = { lift.raised },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    /** A page pushed on [tab]'s stack: beside the rail in a window from 600 dp, alone on a phone. */
    @Composable
    private fun PushedFrame(tab: Tab, page: @Composable () -> Unit) {
        if (LocalWindowLayout.current.tabsAtSide) RailFrame(tab, page) else page()
    }

    @Composable
    private fun RailFrame(tab: Tab, page: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomBarInset provides GESTURE_NAVIGATION) {
                Box(Modifier.padding(start = RailWidth)) { page() }
            }
            TabRail(selected = tab, onSelect = {})
        }
    }

    companion object {
        private const val WHOLE_PAGE = 4200

        /** Where the collections stand beside the library. */
        private const val WIDE = 1200

        /** Longer than a long press, so a row is held. */
        private const val HOLD_MILLIS = 700L

        /** A row deep inside an aisle, so the aisle header sticks at the top. */
        private const val SCROLLED_INTO_AISLE = 22
        private const val SCROLL_TO_END = 100_000f
        private const val JPEG_QUALITY = 90
        private val SNACKBAR_LIFT = 96.dp
        private val GESTURE_NAVIGATION = 24.dp

        /** A home-network Mealie: as typed, as found, and its version. */
        private const val MEALIE_TYPED = "192.168.178.20:9000"
        private const val MEALIE = "http://192.168.178.20:9000"
        private const val MEALIE_VERSION = "3.32.0"

        /**
         * German light and dark for the longest words, English, and the narrowest supported phone (360 dp)
         * at 130 %, Android's largest font scale before 14. Then the larger [Look.windows], for the tests marked
         * [InWindows].
         */
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() =
            listOf(
                Look("de", dark = false),
                Look("de", dark = true),
                Look("en", dark = false),
                Look("de", dark = false, fontScale = 1.3f, width = 360),
            ) + Look.windows
    }
}
