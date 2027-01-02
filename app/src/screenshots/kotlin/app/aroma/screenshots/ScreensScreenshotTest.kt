package app.aroma.screenshots

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.Pantry
import app.aroma.core.format.shownSteps
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookChoice
import app.aroma.core.model.FoundLine
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.OrganizerUse
import app.aroma.core.model.Organizers
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.Staple
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.ServerReading
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.BackupStatus
import app.aroma.data.importer.ImportRequest
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeLook
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.pinning
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncProgress
import app.aroma.data.sync.SyncStatus
import app.aroma.data.update.UpdateState
import app.aroma.feature.cook.AlarmHint
import app.aroma.feature.cook.CookActions
import app.aroma.feature.cook.CookScreen
import app.aroma.feature.cook.CookTimerUi
import app.aroma.feature.cook.CookUiState
import app.aroma.feature.cook.CookingBar
import app.aroma.feature.cook.CookingBarActions
import app.aroma.feature.cook.CookingBarUi
import app.aroma.feature.editor.AddRecipeActions
import app.aroma.feature.editor.AddRecipeScreen
import app.aroma.feature.editor.AddRecipeUiState
import app.aroma.feature.editor.EditorActions
import app.aroma.feature.editor.EditorScreen
import app.aroma.feature.editor.EditorUiState
import app.aroma.feature.editor.ImportJob
import app.aroma.feature.editor.ImportOutcome
import app.aroma.feature.editor.ImportPhoto
import app.aroma.feature.editor.PasteOffer
import app.aroma.feature.editor.PhotosNote
import app.aroma.feature.editor.ReworkJob
import app.aroma.feature.editor.ReworkRequest
import app.aroma.feature.editor.toForm
import app.aroma.feature.home.Greeting
import app.aroma.feature.home.HomeActions
import app.aroma.feature.home.HomeAddSheet
import app.aroma.feature.home.HomeArrangeSheet
import app.aroma.feature.home.HomeBlockSheet
import app.aroma.feature.home.HomeScreen
import app.aroma.feature.home.HomeSources
import app.aroma.feature.home.HomeUiState
import app.aroma.feature.home.PinSheet
import app.aroma.feature.home.PinnedList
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
import app.aroma.feature.recipe.CookbookSheet
import app.aroma.feature.recipe.IngredientsToBuy
import app.aroma.feature.recipe.OrganizerSheet
import app.aroma.feature.recipe.RatingSheet
import app.aroma.feature.recipe.RecipeActions
import app.aroma.feature.recipe.RecipeActionsMenu
import app.aroma.feature.recipe.RecipeScreen
import app.aroma.feature.recipe.RecipeUiState
import app.aroma.feature.recipe.ReworkSheet
import app.aroma.feature.recipe.ShoppingLists
import app.aroma.feature.recipes.CollectionActions
import app.aroma.feature.recipes.CollectionKind
import app.aroma.feature.recipes.CollectionScreen
import app.aroma.feature.recipes.CollectionUiState
import app.aroma.feature.recipes.CollectionsPane
import app.aroma.feature.recipes.CookbookEditorSheet
import app.aroma.feature.recipes.CookbookEditorUiState
import app.aroma.feature.recipes.CookbooksActions
import app.aroma.feature.recipes.CookbooksScreen
import app.aroma.feature.recipes.PickChoice
import app.aroma.feature.recipes.PickRecipesSheet
import app.aroma.feature.recipes.PickRecipesUiState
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
import app.aroma.feature.settings.LicensesScreen
import app.aroma.feature.settings.MealieActions
import app.aroma.feature.settings.MealieScreen
import app.aroma.feature.settings.MealieUiState
import app.aroma.feature.settings.OrganizersActions
import app.aroma.feature.settings.OrganizersScreen
import app.aroma.feature.settings.OrganizersUiState
import app.aroma.feature.settings.PrivacyActions
import app.aroma.feature.settings.PrivacyScreen
import app.aroma.feature.settings.ServiceAnswer
import app.aroma.feature.settings.SettingsActions
import app.aroma.feature.settings.SettingsScreen
import app.aroma.feature.settings.SettingsTopic
import app.aroma.feature.settings.SettingsUiState
import app.aroma.feature.shopping.AislesSheet
import app.aroma.feature.shopping.ItemSheet
import app.aroma.feature.shopping.ShoppingActions
import app.aroma.feature.shopping.ShoppingModeScreen
import app.aroma.feature.shopping.ShoppingScreen
import app.aroma.feature.shopping.ShoppingUiState
import app.aroma.feature.welcome.WelcomeScreen
import app.aroma.onNodeWithWords
import app.aroma.scrollToEnd
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.BarGap
import app.aroma.ui.components.BelowGlass
import app.aroma.ui.components.LocalBackdrop
import app.aroma.ui.components.LocalBelowStatusBar
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PlanSheet
import app.aroma.ui.components.Planning
import app.aroma.ui.components.SidePaneWidth
import app.aroma.ui.components.barLift
import app.aroma.ui.components.rememberBackdrop
import app.aroma.ui.navigation.RailWidth
import app.aroma.ui.navigation.Tab
import app.aroma.ui.navigation.TabBar
import app.aroma.ui.navigation.TabRail
import app.aroma.ui.navigation.barInset
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.DishAccent
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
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
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

@RunWith(ParameterizedRobolectricTestRunner::class)
class ScreensScreenshotTest(look: Look) : ScreenshotTest(look) {
    private val locale = Locale.forLanguageTag(look.locale)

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

    private val t = sample::t

    @Before
    fun addCamera() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
    }

    private fun shootWhole(name: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("+h${WHOLE_PAGE}dp")
        shoot("${name}_whole", content = content)
    }

    private fun scrollTo(key: String): () -> Unit =
        {
            val holdsKey =
                SemanticsMatcher("holds the key $key") { node ->
                    val index = node.config.getOrNull(SemanticsProperties.IndexForKey)?.invoke(key)
                    index != null && index >= 0
                }
            composeRule.onNode(hasScrollToKeyAction() and holdsKey).performScrollToKey(key)
        }

    /** Until the large title has gone and the page runs below the bar. */
    private fun scrollOn(distance: Dp): () -> Unit =
        {
            val pixels = with(composeRule.density) { distance.toPx() }
            composeRule.onAllNodes(hasScrollToKeyAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
        }

    private fun at(day: LocalDate, hour: Int, minute: Int): Instant = day.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()

    private val homeFull
        get() =
            HomeUiState(
                greeting = Greeting.Evening,
                name = "Mara",
                date = sample.today,
                week = sample.mealPlan,
                meal = Meal.Dinner,
                suggestions = sample.recipes,
                suggestionsForMeal = true,
                feeds = mapOf("quick" to sample.recipes.reversed(), "newest" to sample.recipes.reversed()),
                toRate = sample.recipes.first().let { RateReminder(it.id, it.name, it.photo) },
                recipeCount = sample.recipes.size,
                isLoading = false,
            )

    @Composable
    private fun HomePage(state: HomeUiState = homeFull, editing: Boolean = false, cooking: CookingBarUi? = null) =
        TabFrame(Tab.Home, cooking) { HomeScreen(state.copy(cooking = cooking?.recipeId), HomeActions(), editing = editing) }

    @Test
    @InWindows
    fun home() = shoot("home") { HomePage() }

    @Test
    fun homeScrolled() = shoot("home_scrolled", scrollOn(560.dp)) { HomePage() }

    @Test
    fun homeNothingPlanned() =
        shoot("home_empty") {
            HomePage(
                HomeUiState(
                    greeting = Greeting.Morning,
                    date = sample.today,
                    week = sample.mealPlan.filter { it.date != sample.today },
                    meal = Meal.Breakfast,
                    suggestions = sample.recipes.take(4),
                    suggestionsForMeal = true,
                    feeds = mapOf("newest" to sample.recipes),
                    recipeCount = sample.recipes.size,
                    isLoading = false,
                ),
            )
        }

    @Test
    fun homeNight() = shoot("home_night") { HomePage(homeFull.copy(greeting = Greeting.Night, name = "Ben")) }

    @Test
    fun homeLongName() = shoot("home_long_name") { HomePage(homeFull.copy(greeting = Greeting.Afternoon, name = "Maximiliane")) }

    @Test
    @InWindows
    fun welcome() = shoot("welcome") { WelcomeScreen(onBegin = {}, onRestore = {}) }

    private val homeFirst get() = HomeUiState(greeting = Greeting.Morning, date = sample.today, isLoading = false)

    @Test
    @InWindows
    fun homeFirst() = shoot("home_first") { HomePage(homeFirst) }

    @Test
    fun homeOneRecipe() =
        shoot("home_one") {
            val only = sample.recipes.take(1)
            HomePage(homeFirst.copy(suggestions = only, feeds = mapOf("newest" to only), recipeCount = 1))
        }

    @Test
    fun homeExtreme() =
        shootWhole("home_extreme") {
            HomePage(
                homeFull.copy(
                    date = Extremes.today,
                    week = Extremes.entries,
                    suggestions = Extremes.recipes,
                    blocks = HomeLayout.DEFAULT.pinning(HomeKind.Shopping),
                    sources = HomeSources(lists = listOf(ShoppingListInfo("list", "Wocheneinkauf"))),
                    currentList = "list",
                    openItems = mapOf("list" to 12),
                    toRate = Extremes.recipes[5].let { RateReminder(it.id, it.name, it.photo) },
                ),
            )
        }

    @Test
    fun homePantry() = shoot("home_pantry") { HomePage(homeFull.copy(pantry = listOf("Zucchini", "Feta", t("Reis", "Rice")))) }

    private val treats
        get() =
            HomeBlock(
                id = "treats",
                kind = HomeKind.Pinned,
                title = t("Leckereien", "Treats"),
                look = HomeLook.Grid,
                arranged = listOf(0, 2, 3, 4).map { sample.recipes[it].id },
            )

    private val homeSources
        get() =
            HomeSources(
                cookbooks = sample.cookbooks,
                organizers = Organizers(sample.categories, sample.tags),
                lists = listOf(ShoppingListInfo(sample.shoppingList.id, sample.shoppingList.name)),
            )

    private val homeOwn
        get() =
            run {
                val open = sample.shoppingList.items.filterNot { it.checked }
                val list = sample.shoppingList.id
                homeFull.copy(
                    blocks =
                        listOf(
                            HomeBlock("today", HomeKind.Today, look = HomeLook.Compact),
                            HomeBlock("week", HomeKind.Week, look = HomeLook.Days),
                            HomeBlock("shopping", HomeKind.Shopping, look = HomeLook.Items),
                            treats,
                            HomeBlock("saved", HomeKind.Saved, look = HomeLook.List),
                            HomeBlock("cookbooks", HomeKind.Cookbooks),
                            HomeBlock("random", HomeKind.Random),
                        ),
                    feeds =
                        mapOf(
                            "treats" to listOf(0, 2, 3, 4).map(sample.recipes::get),
                            "saved" to listOf(1, 4).map(sample.recipes::get),
                            "random" to sample.recipes.reversed(),
                        ),
                    sources = homeSources,
                    covers = sample.cookbookCovers,
                    currentList = list,
                    openItems = mapOf(list to open.size),
                    items = mapOf(list to open),
                )
            }

    @Test
    @InWindows
    fun homeOwn() = shoot("home_own") { HomePage(homeOwn) }

    @Test
    fun homeOwnWhole() = shootWhole("home_own") { HomePage(homeOwn) }

    private val homeEditing
        get() = homeOwn.let { it.copy(blocks = it.blocks + HomeBlock("toprated", HomeKind.TopRated)) }

    @Test
    @InWindows
    fun homeEdit() = shoot("home_edit") { HomePage(homeEditing, editing = true) }

    @Test
    fun homeEditWhole() = shootWhole("home_edit") { HomePage(homeEditing, editing = true) }

    @Test
    fun homeEditDrag() =
        shoot(
            "home_edit_drag",
            interact = {
                composeRule.onAllNodes(hasContentDescription(t("Heute", "Today"), substring = true)).onFirst().performTouchInput {
                    down(center)
                    advanceEventTime(HOLD_MILLIS)
                    moveBy(Offset(0f, height * 0.8f))
                }
            },
        ) { HomePage(homeEditing, editing = true) }

    @Test
    fun homeAdd() =
        shoot("home_add") {
            HomePage(homeEditing, editing = true)
            HomeAddSheet(homeEditing.blocks, homeSources, onAdd = { _, _ -> }, onNewCookbook = {}, onNewList = {}, onDismiss = {})
        }

    @Test
    fun homeBlock() =
        shoot("home_block") {
            HomePage(homeEditing, editing = true)
            HomeBlockSheet(
                block = treats,
                blocks = homeEditing.blocks,
                sources = homeSources,
                recipeCount = treats.arranged.size,
                onChange = {},
                onArrange = {},
                onPick = {},
                onRemove = {},
                onDismiss = {},
            )
        }

    @Test
    fun homeArrange() =
        shoot("home_arrange") {
            HomePage(homeEditing, editing = true)
            HomeArrangeSheet(treats.title.orEmpty(), sample.recipes.take(5), onOrder = {}, onDismiss = {})
        }

    @Test
    fun homeListPick() =
        shoot("home_list_pick") {
            HomePage(homeOwn)
            PickRecipesSheet(
                PickRecipesUiState(treats.title, choices = sample.recipes.map { PickChoice(it, held = it.id in treats.arranged) }),
                onSearch = {},
                onToggle = {},
                onDismiss = {},
            )
        }

    @Test
    fun homeListEmpty() =
        shoot("home_list_empty") {
            val empty = HomeBlock("favorites", HomeKind.Pinned, title = t("Lieblingsgerichte", "Favorites"))
            val blocks = homeOwn.blocks.take(1) + empty + homeOwn.blocks.drop(1)
            HomePage(homeOwn.copy(blocks = blocks))
        }

    private val pantryFoods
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
                "Butter",
                t("Paprika", "Bell peppers"),
                t("Möhren", "Carrots"),
                t("Milch", "Milk"),
                t("Zitronen", "Lemons"),
                "Parmesan",
                t("Spinat", "Spinach"),
                t("Lachs", "Salmon"),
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
                    missing = listOf(t("Kokosmilch", "coconut milk"), t("rote Currypaste", "red curry paste"), t("Limette", "lime")),
                ),
                PantryMatch(
                    sample.recipes[5],
                    uses = 1,
                    missing = listOf(t("Hähnchen", "chicken"), t("Mozzarella", "mozzarella"), t("rote Zwiebeln", "red onions")),
                ),
            )

    private fun offered(foods: List<String>, chosen: List<String> = emptyList()) = foods.map { OfferedFood(it, chosen = it in chosen) }

    private val pantryFound
        get() =
            PantryUiState(
                have = pantryHave,
                foods = offered(pantryFoods, chosen = pantryHave),
                meals = listOf(Meal.Breakfast, Meal.Dinner, Meal.Dessert),
                matches = pantryMatches,
                onList = setOf(sample.recipes[4].id),
                read = 6,
                total = 6,
                isLoaded = true,
            )

    @Composable
    private fun PantryPage(state: PantryUiState = pantryFound) = PushedFrame(Tab.Home) { PantryScreen(state, PantryActions()) }

    /** With foods chosen the page opens on the answer. */
    private fun openPantryShelf() = composeRule.onNodeWithWords(t("Ändern", "Change")).performClick()

    private fun openStaples() {
        scrollTo("shelf").invoke()
        composeRule.onNodeWithWords(t("Ändern", "Change")).performClick()
    }

    @Test
    @InWindows
    fun pantry() = shoot("pantry") { PantryPage(PantryUiState(foods = offered(pantryFoods), read = 6, total = 6, isLoaded = true)) }

    @Test
    fun pantryChosen() = shoot("pantry_chosen", interact = ::openPantryShelf) { PantryPage() }

    @Test
    fun pantryTyping() =
        shoot("pantry_typing") {
            val foods = t("Zucchini, Zucker, Zuckerschoten", "Sugar, Sugar snap peas, Sun-dried tomatoes").split(", ")
            PantryPage(pantryFound.copy(query = t("zuc", "su"), foods = offered(foods, chosen = pantryHave)))
        }

    @Test
    fun pantryTypingUnknown() = shoot("pantry_typing_unknown") { PantryPage(pantryFound.copy(query = "Quinoa", foods = emptyList())) }

    @Test
    fun pantryGathering() =
        shoot("pantry_gathering") { PantryPage(PantryUiState(isGathering = true, read = 120, total = 340, isLoaded = true)) }

    @Test
    @InWindows
    fun pantryFound() = shoot("pantry_found") { PantryPage() }

    @Test
    fun pantryFoundWhole() = shootWhole("pantry_found") { PantryPage() }

    @Test
    fun pantryDinner() =
        shoot("pantry_dinner") { PantryPage(pantryFound.copy(meal = Meal.Dinner, matches = pantryMatches.slice(listOf(1, 3, 5)))) }

    @Test
    fun pantryMissing() =
        shoot("pantry_missing") { PantryPage(pantryFound.copy(meals = listOf(Meal.Dinner), matches = pantryMatches.drop(2))) }

    @Test
    fun pantryReading() = shoot("pantry_reading") { PantryPage(pantryFound.copy(matches = pantryMatches.take(2), read = 120, total = 340)) }

    @Test
    fun pantryNothing() =
        shoot("pantry_nothing") {
            val have = listOf("Quinoa")
            val foods = offered(have + pantryFoods, chosen = have)
            PantryPage(pantryFound.copy(have = have, foods = foods, meals = emptyList(), matches = emptyList()))
        }

    @Test
    fun pantryNoRecipes() = shoot("pantry_no_recipes") { PantryPage(PantryUiState(isLoaded = true)) }

    @Test
    fun pantryStaples() =
        shoot("pantry_staples", interact = ::openStaples) {
            val staples = Staple.DEFAULT + Staple.Flour
            PantryPage(PantryUiState(foods = offered(pantryFoods), staples = staples, read = 6, total = 6, isLoaded = true))
        }

    private val pantryExtremes: PantryUiState
        get() {
            val foods =
                listOf("Frühlingszwiebeln", "Rinderhackfleisch", "Crème fraîche", "Kichererbsen", "Passierte Tomaten", "Öl", "Ei")
            val matches =
                Extremes.recipes.mapIndexed { index, recipe ->
                    val missing = listOf("Zitronenabrieb", "Baiserpulver", "Erdbeerkonfitüre", "Vanilleschote").take(index % 5)
                    PantryMatch(recipe, uses = 1, missing = missing)
                }
            return PantryUiState(
                have = foods.dropLast(1),
                foods = offered(foods, chosen = foods.dropLast(1)),
                meals = Meal.CHOICES,
                matches = matches.sortedBy { it.missing.size },
                read = 7,
                total = 7,
                isLoaded = true,
            )
        }

    @Test
    fun pantryExtreme() = shootWhole("pantry_extreme") { PantryPage(pantryExtremes) }

    @Test
    fun pantryExtremeShelf() = shoot("pantry_extreme_shelf", interact = ::openPantryShelf) { PantryPage(pantryExtremes) }

    @Composable
    private fun RecipePage(state: RecipeUiState = recipeState(sample.recipe)) =
        PushedFrame(Tab.Recipes) { RecipeScreen(state, RecipeActions()) }

    private fun recipeState(recipe: Recipe, favorite: Boolean = false, rating: Double? = null) =
        RecipeUiState(recipe = recipe.copy(isFavorite = favorite, rating = rating), steps = stepsOf(recipe))

    private fun stepsOf(recipe: Recipe, measures: MeasureSystem = MeasureSystem.AsWritten, amountsAt: Double? = null) =
        recipe.shownSteps(measures, locale, amountsAt)

    private val pancakes get() = recipeState(sample.recipe, favorite = true).copy(checkedIngredients = setOf(1))

    private val cookedOften
        get() =
            sample.recipe
                .copy(
                    lastCooked =
                        sample.today
                            .minusDays(19)
                            .atTime(18, 30)
                            .atZone(ZoneId.systemDefault())
                            .toInstant(),
                ).let {
                    recipeState(it, rating = 5.0).copy(planned = sample.today.plusDays(2), toBuy = true, timesCooked = 4)
                }

    @Test
    @InWindows
    fun recipe() = shoot("recipe") { RecipePage(pancakes) }

    @Test
    @InWindows
    fun recipeScrolled() = shoot("recipe_scrolled", scrollTo("ingredients")) { RecipePage(pancakes) }

    @Test
    @InWindows
    fun recipeEnd() = shoot("recipe_end", scrollTo("record")) { RecipePage(cookedOften) }

    @Test
    fun recipeRescaled() = shoot("recipe_rescaled") { RecipePage(cookedOften.copy(scale = 1.5)) }

    @Test
    fun recipeFull() = shootWhole("recipe_full") { RecipePage(recipeState(Extremes.full, favorite = true)) }

    @Test
    fun recipeExtreme() = shoot("recipe_extreme") { RecipePage(recipeState(Extremes.longTitle)) }

    @Test
    @InWindows
    fun recipeBare() = shoot("recipe_bare") { RecipePage(recipeState(Extremes.bare)) }

    @Test
    @InWindows
    fun recipeLoading() =
        shoot("recipe_loading", interact = { composeRule.mainClock.advanceTimeBy(Motion.LATE * 2) }) { RecipePage(RecipeUiState()) }

    @Test
    fun recipeStepsWithAmounts() {
        val moreServings = recipeState(sample.recipe).copy(scale = 1.5, steps = stepsOf(sample.recipe, amountsAt = 1.5))
        shoot("recipe_steps_amounts", scrollTo("stepsHead")) { RecipePage(moreServings) }
    }

    @Test
    fun recipeInUsMeasures() {
        val converted = recipeState(sample.recipe).copy(measures = MeasureSystem.US, steps = stepsOf(sample.recipe, MeasureSystem.US))
        shoot("recipe_us", scrollTo("ingredients")) { RecipePage(converted) }
    }

    @Test
    fun recipeOrganizers() {
        val recipe = sample.recipe
        val more = listOf(t("Italienisch", "Italian"), t("Backen", "Baking"), t("Suppen", "Soups")).map(::organizer)
        val all = Organizers(recipe.categories + more, recipe.tags + organizer(t("Ofen", "Oven")))
        shoot("recipe_organizers") {
            RecipePage()
            OrganizerSheet(recipe.name, Organizers(recipe.categories + all.categories[1], recipe.tags), all, onFile = {}, onDismiss = {})
        }
    }

    @Test
    fun recipeRating() =
        shoot("recipe_rating") {
            RecipePage(recipeState(sample.recipe, rating = 4.0))
            DishAccent(sample.recipe.photo) { RatingSheet(sample.recipe.name, rating = 4.0, onRate = {}, onDismiss = {}) }
        }

    @Test
    @InWindows
    fun recipeRework() =
        shoot("recipe_rework") {
            RecipePage(recipeState(sample.recipe).copy(aiAvailable = true))
            ReworkSheet(sample.recipe.name, translate = false, sendsTo = AiSetup(), onRework = {}, onDismiss = {})
        }

    @Test
    fun recipeReworking() {
        val recipe = sample.recipe
        val rework =
            ReworkJob(
                id = UUID(0, 1),
                request = ReworkRequest(recipe.id, recipe.name, translateTo = null),
                startedAt = System.currentTimeMillis() - 12_500,
                steps = listOf(ImportStep.ReadingRecipe),
            )
        shoot("recipe_reworking") { RecipePage(recipeState(recipe).copy(aiAvailable = true, rework = rework)) }
    }

    @Test
    @InWindows
    fun recipePlan() =
        shoot("recipe_plan") {
            RecipePage()
            PlanSheet(sample.recipe.name, today = sample.today, onPlan = { _, _ -> }, onDismiss = {})
        }

    @Composable
    private fun ColumnScope.ToBuy(lists: List<ShoppingListInfo>, atHand: Set<Int> = emptySet()) =
        IngredientsToBuy(sample.recipe, scale = 1.0, atHand, ShoppingLists(lists, lastUsed = null), onScaleChange = {}, onAdd = { _, _ -> })

    private val weeklyShop get() = ShoppingListInfo("l1", t("Wocheneinkauf", "Weekly shop"))

    @Test
    @InWindows
    fun recipeShop() =
        shoot("recipe_shop") {
            RecipePage()
            DishAccent(sample.recipe.photo) {
                AromaBottomSheet(onDismiss = {}, title = sample.recipe.name, eyebrow = stringResource(R.string.recipe_add_to_list)) {
                    ToBuy(listOf(weeklyShop, ShoppingListInfo("l2", t("Drogerie", "Drugstore"))))
                }
            }
        }

    @Test
    fun recipePlanned() {
        val ingredients = sample.recipe.ingredients
        val atHand = ingredients.indices.filter { Pantry.atHand(ingredients[it], emptyList(), Staple.DEFAULT) }.toSet()
        shoot("recipe_planned") {
            RecipePage()
            DishAccent(sample.recipe.photo) {
                PlanSheet(
                    dish = sample.recipe.name,
                    today = sample.today,
                    onPlan = { _, _ -> },
                    onDismiss = {},
                    planning = Planning.Offering(sample.today.plusDays(2)),
                    offer = { ToBuy(listOf(weeklyShop), atHand) },
                )
            }
        }
    }

    @Test
    fun recipeMore() =
        shoot(
            "recipe_more",
            interact = { composeRule.onNodeWithContentDescription(t("Weitere Optionen", "More options")).performClick() },
        ) { RecipePage() }

    @Test
    fun recipePins() {
        val recipe = sample.recipe.id
        val others = sample.recipes.map { it.id } - recipe
        val guests =
            HomeBlock("guests", HomeKind.Pinned, title = t("Für Gäste", "For guests"), look = HomeLook.List, arranged = others.take(2))
        val lists = listOf(treats.copy(arranged = listOf(recipe) + treats.arranged), guests)
        shoot("recipe_pins") {
            RecipePage()
            val pinned = lists.map { PinnedList(it, it.arranged.size) }
            PinSheet(recipe, sample.recipe.name, pinned, onToggle = {}, onCreate = {}, onDismiss = {})
        }
    }

    @Test
    fun recipePinsFirst() =
        shoot("recipe_pins_first") {
            RecipePage()
            PinSheet(sample.recipe.id, sample.recipe.name, emptyList(), onToggle = {}, onCreate = {}, onDismiss = {})
        }

    @Test
    fun recipeCookbooks() {
        val organizers = Organizers(sample.categories, sample.tags)
        shoot("recipe_cookbooks") {
            RecipePage()
            CookbookSheet(
                dish = sample.recipe.name,
                choices = sample.cookbooks.map { CookbookChoice.of(it, sample.recipe.organizers, organizers) },
                onFile = {},
                onCreate = {},
                onDismiss = {},
            )
        }
    }

    @Test
    @InWindows
    fun recipeMenu() =
        shoot("recipe_menu") {
            RecipesPage(RecipesUiState(recipes = sample.recipes, isLoading = false))
            RecipeActionsMenu(
                open = true,
                recipe = sample.recipes[1],
                anchor = null,
                isFavorite = true,
                actions = RecipeActions(),
                onDismiss = {},
            )
        }

    private val library
        get() =
            RecipesUiState(
                recipes = sample.recipes,
                isLoading = false,
                organizers = Organizers(sample.categories, sample.tags),
                cookbooks = sample.cookbookCovers,
                saved = sample.savedCover,
            )

    private val quickDinners
        get() = library.copy(recipes = sample.recipes.drop(2).take(3), filter = RecipeFilter(meal = Meal.Dinner, quick = true))

    @Composable
    private fun RecipesPage(state: RecipesUiState = library) = TabFrame(Tab.Recipes) { RecipesScreen(state, RecipesActions()) }

    @Test
    @InWindows
    fun recipes() = shoot("recipes") { RecipesPage() }

    @Test
    fun recipesScrolled() = shoot("recipes_scrolled", scrollOn(240.dp)) { RecipesPage() }

    private fun shootCollections(name: String, cookbook: Cookbook?) {
        assumeTrue(look.width >= WIDE)
        shoot(name) {
            TabFrame(Tab.Recipes) {
                Row(Modifier.fillMaxSize()) {
                    CollectionsPane(
                        cookbooks = sample.cookbookCovers,
                        saved = sample.savedCover,
                        cookbook = cookbook?.id,
                        favoritesShown = false,
                        onShowAll = {},
                        onShowFavorites = {},
                        onShowCookbook = {},
                        onNewCookbook = {},
                        modifier = Modifier.width(SidePaneWidth),
                    )
                    Box(Modifier.weight(1f)) {
                        if (cookbook == null) {
                            RecipesScreen(library, RecipesActions(), shelf = false)
                        } else {
                            val state = CollectionUiState(sample.recipes.take(4))
                            val actions = CollectionActions(onBack = null, onEdit = {})
                            CollectionScreen(CollectionKind.Cookbook, cookbook.name, cookbook.description, state, actions)
                        }
                    }
                }
            }
        }
    }

    @Test
    @InWindows
    fun recipesBesideCollections() = shootCollections("recipes_collections", cookbook = null)

    @Test
    @InWindows
    fun cookbookBesideCollections() = shootCollections("cookbook_collections", sample.cookbooks.first())

    @Test
    @InWindows
    fun recipesFiltered() = shoot("recipes_filtered") { RecipesPage(quickDinners) }

    private fun openFilter() {
        composeRule.onNodeWithContentDescription("Filter").performClick()
    }

    @Test
    @InWindows
    fun recipesFilter() =
        shoot("recipes_filter", ::openFilter) {
            val tag = Organizers(tags = sample.tags.take(1))
            RecipesPage(quickDinners.copy(filter = RecipeFilter(meal = Meal.Dinner, favoritesOnly = true, organizers = tag)))
        }

    @Test
    fun recipesFilterUnused() = shoot("recipes_filter_unused", ::openFilter) { RecipesPage() }

    @Test
    fun recipesMealUnfiled() =
        shoot("recipes_meal_unfiled") { RecipesPage(RecipesUiState(isLoading = false, filter = RecipeFilter(meal = Meal.Lunch))) }

    @Test
    fun recipesExtreme() =
        shoot("recipes_extreme") {
            val saved = setOf("k0", "k5")
            RecipesPage(RecipesUiState(recipes = Extremes.recipes.map { it.copy(isFavorite = it.id in saved) }, isLoading = false))
        }

    @Test
    @InWindows
    fun recipesSearch() =
        shoot("recipes_search") {
            val found = Extremes.recipes.take(4)
            val lines =
                listOf(
                    FoundLine("1 Blech Pizzateig aus dem Kühlregal", listOf(2..6)),
                    FoundLine("… Gemüse auf dem Blech verteilen, mit Öl beträufeln und im heißen Ofen 25 Minuten rösten.", listOf(17..21)),
                )
            RecipesPage(
                RecipesUiState(
                    filter = RecipeFilter(query = "Blech"),
                    recipes = found,
                    foundBy =
                        found
                            .takeLast(2)
                            .map { it.id }
                            .zip(lines)
                            .toMap(),
                    isLoading = false,
                ),
            )
        }

    @Test
    @InWindows
    fun recipesFirst() = shoot("recipes_first") { RecipesPage(RecipesUiState(isLoading = false, isEmptyLibrary = true)) }

    @Test
    fun recipesOne() =
        shoot("recipes_one") {
            RecipesPage(RecipesUiState(recipes = sample.recipes.take(1), isLoading = false, isSingleRecipe = true))
        }

    @Test
    fun recipesEmpty() =
        shoot("recipes_empty") { RecipesPage(RecipesUiState(filter = RecipeFilter(query = "Zwetschgendatschi"), isLoading = false)) }

    @Composable
    private fun CookbookPage(state: CollectionUiState = CollectionUiState(sample.recipes.take(4))) {
        val book = sample.cookbooks.first()
        CollectionScreen(CollectionKind.Cookbook, book.name, book.description, state, CollectionActions(onEdit = {}), onHome = false)
    }

    @Test
    @InWindows
    fun cookbook() = shoot("cookbook") { PushedFrame(Tab.Recipes) { CookbookPage() } }

    @Test
    fun cookbookScrolled() = shoot("cookbook_scrolled", scrollOn(360.dp)) { PushedFrame(Tab.Recipes) { CookbookPage() } }

    @Test
    fun cookbookOfDeletedTag() =
        shoot("cookbook_deleted_tag") {
            CookbookPage(CollectionUiState(emptyList(), sample.cookbooks.first(), missing = OrganizerKind.Tag))
        }

    @Test
    @InWindows
    fun cookbooks() =
        shoot("cookbooks") {
            PushedFrame(Tab.Recipes) { CookbooksScreen(sample.cookbookCovers, sample.savedCover, CookbooksActions()) }
        }

    @Test
    fun cookbooksNone() = shoot("cookbooks_none") { CookbooksScreen(emptyList(), saved = null, CookbooksActions()) }

    @Composable
    private fun SavedPage(recipes: List<RecipeSummary>) =
        PushedFrame(Tab.Recipes) {
            CollectionScreen(
                CollectionKind.Saved,
                t("Gemerkt", "Saved"),
                "",
                CollectionUiState(recipes),
                CollectionActions(onBrowse = {}),
                onHome = true,
            )
        }

    @Test
    @InWindows
    fun saved() = shoot("saved") { SavedPage(sample.recipes.take(3).map { it.copy(isFavorite = true) }) }

    @Test
    fun savedNone() = shoot("saved_none") { SavedPage(emptyList()) }

    @Composable
    private fun CookbookEditor(error: AromaError? = null) {
        CookbookPage()
        CookbookEditorSheet(
            cookbook = sample.cookbooks.first(),
            state = CookbookEditorUiState(Organizers(sample.categories, sample.tags), error = error),
            onSave = { _, _, _ -> },
            onDelete = {},
            onDismiss = {},
        )
    }

    @Test
    fun cookbookEdit() = shoot("cookbook_edit") { CookbookEditor() }

    @Test
    fun cookbookEditFailed() = shoot("cookbook_edit_failed") { CookbookEditor(AromaError.NotFound()) }

    @Composable
    private fun PlanPage(state: MealPlanUiState) = TabFrame(Tab.MealPlan) { MealPlanScreen(state, MealPlanActions()) }

    private val week get() = MealPlanUiState(today = sample.today, weekStart = sample.today, days = sample.week)

    private val extremeWeek get() = MealPlanUiState(today = Extremes.today, weekStart = Extremes.monday, days = Extremes.week)

    /** Nine things to buy for each dish, and the first [onList] dishes are on the shopping list. */
    private fun MealPlanUiState.toShop(onList: Int = 0) =
        copy(toBuy = recipesAhead.associateWith { 9 }, onLists = recipesAhead.take(onList).associateWith { "list" })

    @Test
    @InWindows
    fun mealPlan() = shoot("mealplan") { PlanPage(week.toShop()) }

    @Test
    fun mealPlanScrolled() = shoot("mealplan_scrolled", scrollOn(240.dp)) { PlanPage(week.toShop()) }

    @Test
    fun mealPlanOnList() = shootWhole("mealplan_on_list") { PlanPage(week.toShop(onList = week.recipesAhead.size)) }

    @Test
    fun mealPlanPartlyOnList() = shootWhole("mealplan_partly_on_list") { PlanPage(week.toShop(onList = 2)) }

    @Test
    fun mealPlanExtreme() = shootWhole("mealplan_extreme") { PlanPage(extremeWeek.toShop()) }

    @Test
    @InWindows
    fun mealPlanEmpty() = shoot("mealplan_empty") { PlanPage(extremeWeek.copy(days = Extremes.emptyWeek)) }

    @Test
    fun mealPlanNextMonth() =
        shoot("mealplan_next_month") { PlanPage(extremeWeek.copy(weekStart = Extremes.nextMonday, days = Extremes.turnOfMonth)) }

    @Composable
    private fun AddMeal(recipes: List<RecipeSummary>? = sample.recipes) =
        AddMealSheet(
            date = if (recipes == null) sample.today else sample.today.plusDays(3),
            today = sample.today,
            hasRecipes = recipes != null,
            search = PlanSearchState(results = recipes),
            onSearch = {},
            onAdd = { _, _, _, _, _ -> },
            onAddRecipe = {},
            onDismiss = {},
        )

    @Test
    @InWindows
    fun mealPlanAdd() = shoot("mealplan_add") { AddMeal() }

    @Test
    fun mealPlanAddByName() =
        shoot("mealplan_add_name", interact = { composeRule.onNodeWithWords(t("Ohne Rezept", "Without a recipe")).performClick() }) {
            AddMeal()
        }

    @Test
    fun mealPlanAddFirst() = shoot("mealplan_add_first") { AddMeal(recipes = null) }

    private fun shoppingState(list: ShoppingList = sample.shoppingList) =
        ShoppingUiState(
            lists = listOf(ShoppingListInfo(list.id, list.name), ShoppingListInfo("2", t("Drogerie", "Pharmacy"))),
            list = list,
            isLoading = false,
            openCounts = mapOf("2" to 3),
        )

    @Composable
    private fun ShoppingPage(state: ShoppingUiState = shoppingState(), cooking: CookingBarUi? = null) =
        TabFrame(Tab.Shopping, cooking) { ShoppingScreen(state, ShoppingActions()) }

    @Composable
    private fun ShoppingModePage(list: ShoppingList, tick: Set<String>) {
        var shown by remember { mutableStateOf(list.copy(items = list.items.dropLast(1))) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            shown = list
            withFrameNanos { }
            withFrameNanos { }
            shown = list.copy(items = list.items.map { if (it.id in tick) it.copy(checked = true) else it })
        }
        ShoppingModeScreen(
            state = ShoppingUiState(lists = listOf(ShoppingListInfo(list.id, list.name)), list = shown, isLoading = false),
            onToggle = {},
            onClose = {},
        )
    }

    @Test
    @InWindows
    fun shopping() {
        val items = sample.shoppingList.items
        val ticked = items[1].copy(checked = true)
        val list = sample.shoppingList.copy(items = items.map { if (it.id == ticked.id) ticked else it })
        shoot("shopping") { ShoppingPage(shoppingState(list).copy(movingSoon = mapOf(ticked.id to false))) }
    }

    @Test
    fun shoppingScrolled() = shoot("shopping_scrolled", scrollOn(240.dp)) { ShoppingPage() }

    @Test
    @InWindows
    fun shoppingMenu() =
        shoot(
            "shopping_menu",
            interact = { composeRule.onNodeWithContentDescription(t("Weitere Optionen", "More options")).performClick() },
        ) { ShoppingPage() }

    @Test
    @InWindows
    fun shoppingMode() = shoot("shopping_mode") { ShoppingModePage(sample.shoppingList, tick = setOf("i1", "i2", "i5")) }

    @Test
    @InWindows
    fun shoppingModeDone() {
        val list = sample.shoppingList
        shoot("shopping_mode_done") { ShoppingModePage(list, tick = list.items.map { it.id }.toSet()) }
    }

    @Test
    fun shoppingModeScrolled() =
        shoot(
            "shopping_mode_scrolled",
            interact = { composeRule.onNode(hasScrollToKeyAction()).performScrollToKey(Extremes.longList.items[SCROLLED_INTO_AISLE].id) },
        ) { ShoppingModePage(Extremes.longList, tick = setOf("i1", "i2")) }

    @Test
    @InWindows
    fun shoppingItem() =
        shoot("shopping_item") {
            ShoppingPage()
            ItemSheet(sample.shoppingList.items.last(), aisles = sample.shoppingList.aisles, onSave = { _, _ -> }, onDismiss = {})
        }

    @Test
    fun shoppingAisles() =
        shoot("shopping_aisles") {
            ShoppingPage()
            AislesSheet(sample.shoppingList.aisles, ShoppingActions(), onDismiss = {})
        }

    @Test
    fun shoppingDrag() =
        shoot(
            "shopping_drag",
            interact = {
                val avocados = composeRule.onNodeWithWords("Avocados", substring = true)
                avocados.performTouchInput { down(center) }
                composeRule.mainClock.advanceTimeBy(HOLD_MILLIS)
                avocados.performTouchInput { moveBy(Offset(0f, 80.dp.toPx())) }
                composeRule.mainClock.advanceTimeBy(HOLD_MILLIS)
            },
        ) { ShoppingPage() }

    @Test
    fun shoppingExtreme() = shootWhole("shopping_extreme") { ShoppingPage(shoppingState(Extremes.longList)) }

    @Test
    @InWindows
    fun shoppingEmptyList() = shoot("shopping_empty") { ShoppingPage(shoppingState(sample.shoppingList.copy(items = emptyList()))) }

    @Test
    fun shoppingFirst() =
        shoot("shopping_first") {
            val list = ShoppingList("1", t("Einkaufsliste", "Shopping list"), emptyList())
            ShoppingPage(ShoppingUiState(lists = listOf(ShoppingListInfo(list.id, list.name)), list = list, isLoading = false))
        }

    @Test
    fun shoppingNoList() = shoot("shopping_no_list") { ShoppingPage(ShoppingUiState(isLoading = false)) }

    private fun cookState(recipe: Recipe, amountsAt: Double? = null) =
        CookUiState(recipe = recipe, steps = stepsOf(recipe, amountsAt = amountsAt))

    private fun timer(step: Int, left: Long, of: Int, id: Long = 1) =
        CookTimerUi(
            id,
            step,
            asked = of,
            label = t("Schritt ${step + 1}", "Step ${step + 1}"),
            remainingSeconds = left,
            isRunning = left > 0,
            totalSeconds = of.toLong(),
        )

    @Composable
    private fun CurryStep(step: Int, vararg timers: CookTimerUi) {
        val state = cookState(sample.curry, amountsAt = 1.0).copy(checkedIngredients = setOf(1, 6))
        CookScreen(state, CookActions(), timers = { timers.toList() }, initialPage = step)
    }

    @Test
    @InWindows
    fun cook() = shoot("cook") { CurryStep(1) }

    @Test
    @InWindows
    fun cookTimer() = shoot("cook_timer") { CurryStep(2, timer(step = 2, left = 432, of = 1200)) }

    @Test
    fun cookTimerElsewhere() =
        shoot("cook_timer_elsewhere") { CurryStep(1, timer(step = 2, left = 432, of = 1200), timer(step = 0, left = 0, of = 300, id = 2)) }

    @Test
    fun cookTimerRung() = shoot("cook_timer_rung") { CurryStep(2, timer(step = 2, left = 0, of = 1200)) }

    /** With so many words the page has no room for a dial. */
    @Composable
    private fun LongStep(vararg timers: CookTimerUi) {
        val words =
            t(
                "Das Suppengemüse fein würfeln und in einem großen Topf anrösten, bis es Farbe hat. Das Tomatenmark kurz mitrösten, " +
                    "mit dem Rotwein ablöschen und einkochen lassen. Das Fleisch hineingeben, so viel Brühe angießen, dass es zu zwei " +
                    "Dritteln bedeckt ist, und alles zugedeckt bei kleiner Hitze 2 Stunden schmoren. Dabei ab und zu wenden.",
                "Dice the vegetables finely and brown them in a large pot. Fry the tomato paste with them for a moment, pour in the " +
                    "red wine and let it boil down. Add the meat and enough stock to cover two thirds of it, put the lid on and braise " +
                    "it on a low heat for 2 hours. Turn it now and then.",
            )
        val roast =
            sample.curry.copy(
                name = t("Schmorbraten", "Pot roast"),
                steps =
                    listOf(Step(id = "long", text = words)) + sample.curry.steps,
            )
        CookScreen(cookState(roast), CookActions(), timers = { timers.toList() })
    }

    @Test
    @InWindows
    fun cookLongStep() = shoot("cook_long_step") { LongStep() }

    @Test
    @InWindows
    fun cookLongStepTimer() = shoot("cook_long_step_timer") { LongStep(timer(step = 0, left = 5025, of = 7200)) }

    @Test
    fun cookTimerSilent() =
        shoot("cook_timer_silent") {
            val state = cookState(sample.curry, amountsAt = 1.0).copy(alarmHint = AlarmHint.Silent)
            CookScreen(state, CookActions(), timers = { listOf(timer(step = 2, left = 432, of = 1200)) }, initialPage = 2)
        }

    @Test
    fun cookTimersPaused() =
        shoot("cook_timers_paused") {
            val soup = timer(step = 2, left = 432, of = 1200)
            CurryStep(2, soup, soup.copy(id = 2, isRunning = false), timer(step = 0, left = 0, of = 300, id = 3))
        }

    @Test
    @InWindows
    fun cookAllIngredients() =
        shoot("cook_all_ingredients") {
            val state = cookState(sample.recipe).copy(ingredientsInSteps = IngredientsInSteps.All, checkedIngredients = setOf(0, 2))
            CookScreen(state, CookActions(), initialPage = 1)
        }

    @Test
    fun cookTitled() = shoot("cook_titled") { CookScreen(cookState(Extremes.full), CookActions(), initialPage = 2) }

    @Test
    fun cookLandscape() {
        RuntimeEnvironment.setQualifiers("+w${Look.PHONE_HEIGHT}dp-h${look.width}dp-land")
        shoot("cook_landscape") { CookScreen(cookState(sample.curry), CookActions(), initialPage = 1) }
    }

    @Test
    @InWindows
    fun cookDone() =
        shoot("cook_done") {
            CookScreen(cookState(sample.recipe.copy(rating = 4.0)), CookActions(), initialPage = sample.recipe.steps.size)
        }

    @Test
    fun cookMarked() =
        shoot("cook_marked") {
            val state = cookState(sample.recipe.copy(rating = 4.0)).copy(cookedOn = sample.today, timesCooked = 3)
            CookScreen(state, CookActions(), initialPage = sample.recipe.steps.size)
        }

    private fun cooking(timer: CookTimerUi? = null, step: Int = 3) =
        sample.curry.let { CookingBarUi(it.id, it.name, it.photo, step, it.steps.size, timer) }

    private fun lentils(left: Long) = timer(step = 1, left = left, of = 1200).copy(label = t("Linsen", "Lentils"))

    private fun lentilsDone() = cooking(lentils(left = 0), step = 2)

    @Test
    @InWindows
    fun homeCooking() = shoot("home_cooking") { HomePage(cooking = cooking()) }

    @Test
    fun homeCookingTimer() = shoot("home_cooking_timer") { HomePage(cooking = cooking(lentils(left = 432))) }

    @Test
    fun homeCookingTimerRung() = shoot("home_cooking_timer_rung") { HomePage(cooking = lentilsDone()) }

    @Test
    fun homeCookingLongName() =
        shoot("home_cooking_long_name") {
            val dish = Extremes.longTitle
            val long = timer(step = 0, left = 5025, of = 7200).copy(isRunning = false)
            HomePage(cooking = CookingBarUi(dish.id, dish.name, dish.photo, step = 11, steps = 12, timer = long))
        }

    @Test
    fun homeCookingCompact() = shoot("home_cooking_compact") { HomePage(homeOwn, cooking = cooking(lentils(left = 65))) }

    @Test
    @InWindows
    fun shoppingCooking() = shoot("shopping_cooking") { ShoppingPage(cooking = cooking(lentils(left = 432))) }

    @Test
    @InWindows
    fun shoppingCookingTimerRung() {
        val last = sample.shoppingList.items.last()
        shoot("shopping_cooking_timer_rung", scrollTo(last.id)) { ShoppingPage(cooking = lentilsDone()) }
    }

    @Test
    fun shoppingCookingNoTimer() = shoot("shopping_cooking_no_timer") { ShoppingPage(cooking = cooking()) }

    @Test
    fun recipeCooking() = shoot("recipe_cooking") { RecipePage(pancakes.copy(isCooking = true)) }

    private val mealieReading = ServerReading(address = MEALIE, links = true, ai = true, aiPhotos = true)

    private val ownAi = AiSettingsState(on = true, hasKey = true, server = mealieReading)

    private val autoBackup
        get() =
            AutoBackupState(
                folder = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAroma",
                folderName = t("Aroma-Backups", "Aroma backups"),
                interval = BackupInterval.Weekly,
            )

    private val backupStatus get() = BackupStatus(last = at(sample.today, 3, 12))

    private val settingsState
        get() =
            SettingsUiState(
                AppSettings(name = "Mara"),
                recipeCount = 128,
                dynamicColorAvailable = true,
                version = "1.2.0",
                ai = ownAi,
                backup = backupStatus,
                sync = connectedMealie.status,
            )

    @Composable
    private fun SettingsPage(state: SettingsUiState = settingsState, open: SettingsTopic = SettingsTopic.Backup) =
        PushedFrame(Tab.Home) {
            SettingsScreen(state, SettingsActions(), open) { topic ->
                if (topic == SettingsTopic.Privacy) {
                    PrivacyScreen(state, PrivacyActions(onBack = null))
                } else {
                    BackupScreen(BackupUiState(state.backup, autoBackup), BackupActions(onBack = null))
                }
            }
        }

    @Test
    @InWindows
    fun settings() = shoot("settings") { SettingsPage() }

    @Test
    @InWindows
    fun settingsPrivacy() {
        assumeTrue(look.width >= TWO_PANES)
        shoot("settings_privacy") { SettingsPage(open = SettingsTopic.Privacy) }
    }

    @Test
    fun settingsFirst() = shoot("settings_first") { SettingsPage(SettingsUiState(dynamicColorAvailable = true, version = "1.2.0")) }

    @Test
    fun settingsEnd() = shoot("settings_end", interact = { composeRule.scrollToEnd() }) { SettingsPage() }

    @Test
    @InWindows
    fun settingsCooking() =
        shoot(
            "settings_cooking",
            interact = { composeRule.onNodeWithWords(t("Kochmodus und Mengen", "Cook mode and amounts")).performScrollTo().performClick() },
        ) { SettingsPage() }

    @Test
    fun settingsExtreme() =
        shootWhole("settings_extreme") {
            val ai = AiSetup(AiProvider.OpenAiCompatible, "http://server.familie-berger-schoenfeld.fritz.box:8080/v1", model = "")
            SettingsPage(settingsState.copy(ai = ownAi.copy(setup = ai, hasKey = false)))
        }

    @Test
    fun settingsUpdate() =
        shoot(
            "settings_update",
            interact = { composeRule.onNodeWithWords(t("Open-Source-Lizenzen", "Open source licenses")).performScrollTo() },
        ) {
            val app = settingsState.app.copy(checkUpdatesAtStart = true)
            SettingsPage(settingsState.copy(app, update = UpdateState.Available("1.2.1", "", 1)))
        }

    @Test
    @InWindows
    fun privacy() =
        shootWhole("privacy") {
            val state = settingsState.copy(settingsState.app.copy(checkUpdatesAtStart = true))
            PushedFrame(Tab.Home) { PrivacyScreen(state, PrivacyActions()) }
        }

    @Test
    fun privacyFirst() =
        shoot("privacy_first") {
            PushedFrame(Tab.Home) { PrivacyScreen(SettingsUiState(version = "1.2.0"), PrivacyActions()) }
        }

    private fun used(organizers: List<Organizer>, vararg recipes: Int) =
        organizers.zip(recipes.asList()) { organizer, count -> OrganizerUse(organizer.id, organizer.name, count) }

    @Test
    @InWindows
    fun organizers() =
        shoot("organizers") {
            val state = OrganizersUiState(used(sample.categories, 14, 23, 6, 9), used(sample.tags, 31, 7))
            PushedFrame(Tab.Home) { OrganizersScreen(state, OrganizersActions()) }
        }

    @Composable
    private fun AiPage(ai: AiSettingsState = ownAi, test: ServiceAnswer? = null) =
        PushedFrame(Tab.Home) { AiSettingsScreen(AiSettingsUiState(ai, test), AiSettingsActions()) }

    @Test
    @InWindows
    fun aiSettings() = shoot("ai") { AiPage(test = ServiceAnswer.Models(listOf(ownAi.setup.model))) }

    @Test
    fun aiKey() = shoot("ai_key", interact = { composeRule.onNodeWithWords(t("Schlüssel", "Key")).performClick() }) { AiPage() }

    @Test
    fun aiModel() = shoot("ai_model", interact = { composeRule.onNodeWithWords(t("Modell", "Model")).performClick() }) { AiPage() }

    @Test
    fun aiSettingsMealie() =
        shoot("ai_mealie") { AiPage(ownAi.copy(setup = AiSetup(AiProvider.Mealie, MEALIE, model = ""), hasKey = false)) }

    @Composable
    private fun MealiePage(state: MealieUiState) = PushedFrame(Tab.Home) { MealieScreen(state, MealieActions()) }

    @Test
    @InWindows
    fun mealie() = shoot("mealie") { MealiePage(MealieUiState(address = "192.168.178.20:9000")) }

    private fun found(server: FoundServer) = MealieUiState(address = server.address, server = server, username = "mara@example.com")

    @Test
    fun mealieSignIn() = shoot("mealie_sign_in") { MealiePage(found(FoundServer(MEALIE, MEALIE_VERSION, passwordSignIn = true))) }

    @Test
    fun mealieSignInClear() =
        shoot("mealie_sign_in_clear") {
            MealiePage(found(FoundServer("http://mealie.example.com", MEALIE_VERSION, passwordSignIn = true, inTheClear = true)))
        }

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
    fun mealieConnected() = shoot("mealie_connected") { MealiePage(connectedMealie) }

    @Test
    fun mealieSyncing() =
        shoot("mealie_syncing") {
            val status = connectedMealie.status.copy(running = true, progress = SyncProgress(done = 120, total = 20_800))
            MealiePage(connectedMealie.copy(status = status))
        }

    @Composable
    private fun BackupPage(preview: BackupPreview? = null) =
        PushedFrame(Tab.Home) { BackupScreen(BackupUiState(backupStatus, autoBackup, preview = preview), BackupActions()) }

    @Test
    @InWindows
    fun backup() = shoot("backup") { BackupPage() }

    @Test
    fun backupRestore() =
        shoot("backup_restore") {
            BackupPage(
                BackupPreview(
                    createdAt = at(sample.today.minusDays(7), 3, 12),
                    recipes = 48,
                    cookbooks = 3,
                    meals = 12,
                    shoppingLists = 2,
                ),
            )
        }

    @Test
    fun licenses() = shoot("licenses") { PushedFrame(Tab.Home) { LicensesScreen(onBack = {}) } }

    @Composable
    private fun AddPage(state: AddRecipeUiState) = AddRecipeScreen(state, AddRecipeActions())

    private val addReady = AddRecipeUiState(aiAvailable = true, photosAvailable = true)

    private fun addImporting(vararg steps: ImportStep, outcome: ImportOutcome? = null): AddRecipeUiState {
        val request = ImportRequest(sample.importPost, useAi = true)
        val job = ImportJob(UUID(0, 1), request, startedAt = System.currentTimeMillis() - 23_500, steps.toList(), outcome)
        return addReady.copy(input = sample.importPost, import = job)
    }

    @Test
    @InWindows
    fun addRecipe() = shoot("add") { AddPage(addReady) }

    @Test
    fun addRecipeFirst() = shoot("add_first") { AddPage(AddRecipeUiState()) }

    @Test
    fun addRecipeClipboard() = shoot("add_clipboard") { AddPage(addReady.copy(copied = PasteOffer.Link)) }

    @Test
    fun addRecipeLink() =
        shoot("add_link") { AddPage(addReady.copy(input = sample.importLink, translate = true, copied = PasteOffer.Text)) }

    @Test
    fun addRecipeText() =
        shoot("add_text") { AddPage(addReady.copy(input = "${sample.importPost}\n\n${sample.importCaption}", useAi = false)) }

    @Test
    fun addRecipeWithPhotos() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val photos =
            sample.importPhotos.map { name ->
                val file = File(context.cacheDir, name)
                file.outputStream().use { photo(name).compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                ImportPhoto(file)
            }
        shoot("add_photos") { AddPage(addReady.copy(photos = photos)) }
    }

    @Test
    fun addRecipePhotosUnreadable() = shoot("add_photos_unreadable") { AddPage(AddRecipeUiState(photosNote = PhotosNote.Unreadable)) }

    @Test
    @InWindows
    fun addRecipeImporting() {
        val state = addImporting(ImportStep.ReadingPost, ImportStep.ReadingRecipe, ImportStep.AddingPhoto)
        shoot("add_importing") { AddPage(state) }
    }

    @Test
    fun addRecipeImportingAtMealie() {
        val state = addImporting(ImportStep.ReadingPost, ImportStep.ToServer, ImportStep.ReadingRecipe)
        shoot("add_importing_mealie") { AddPage(state) }
    }

    private val addUnreadable
        get() =
            AromaError.ImportFailed(AromaError.ImportFailed.Reason.PostUnreadable).let {
                addImporting(ImportStep.ReadingPost, outcome = ImportOutcome.Failed(it))
            }

    @Test
    fun addRecipeError() = shoot("add_error") { AddPage(addUnreadable) }

    @Test
    fun addRecipeErrorCopied() = shoot("add_error_copied") { AddPage(addUnreadable.copy(copied = PasteOffer.Text)) }

    private val editorState
        get() =
            EditorUiState(
                form = sample.recipe.toForm(locale),
                allCategories = sample.recipe.categories,
                allTags = sample.recipe.tags + sample.recipe.tools,
                isLoading = false,
            )

    @Test
    @InWindows
    fun editor() = shoot("editor") { EditorScreen(editorState, EditorActions()) }

    @Test
    fun editorWhole() = shootWhole("editor") { EditorScreen(editorState, EditorActions()) }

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

    @Composable
    private fun TabFrame(tab: Tab, cooking: CookingBarUi? = null, page: @Composable () -> Unit) {
        if (LocalWindowLayout.current.tabsAtSide) {
            RailFrame(tab, cooking, page)
            return
        }
        val backdrop = rememberBackdrop()
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomBarInset provides barInset(cooking != null)) {
                BelowGlass(backdrop, Modifier.fillMaxSize()) { page() }
            }
            CompositionLocalProvider(LocalBackdrop provides backdrop) {
                Column(Modifier.align(Alignment.BottomCenter)) {
                    if (cooking != null) {
                        CookingBar(cooking, CookingBarActions(), Modifier.padding(start = BarMargin, end = BarMargin, bottom = BarGap))
                    }
                    TabBar(selected = tab, onSelect = {})
                }
            }
        }
    }

    @Composable
    private fun PushedFrame(tab: Tab, page: @Composable () -> Unit) {
        if (LocalWindowLayout.current.tabsAtSide) RailFrame(tab, page = page) else page()
    }

    @Composable
    private fun RailFrame(tab: Tab, cooking: CookingBarUi? = null, page: @Composable () -> Unit) {
        val backdrop = rememberBackdrop()
        val place = Modifier.padding(start = RailWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomBarInset provides barInset(cooking != null), LocalBelowStatusBar provides true) {
                BelowGlass(backdrop, place.fillMaxSize()) { page() }
            }
            TabRail(selected = tab, onSelect = {})
            if (cooking != null) {
                CompositionLocalProvider(LocalBackdrop provides backdrop) {
                    val above = Modifier.align(Alignment.BottomEnd).padding(start = BarMargin, end = BarMargin, bottom = barLift())
                    CookingBar(cooking, CookingBarActions(), above)
                }
            }
        }
    }

    companion object {
        private const val WHOLE_PAGE = 4200

        private const val WIDE = 1200
        private const val TWO_PANES = 840

        private const val HOLD_MILLIS = 700L

        private const val SCROLLED_INTO_AISLE = 22
        private const val JPEG_QUALITY = 90
        private val SNACKBAR_LIFT = 96.dp

        private const val MEALIE = "http://192.168.178.20:9000"
        private const val MEALIE_VERSION = "3.32.0"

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
