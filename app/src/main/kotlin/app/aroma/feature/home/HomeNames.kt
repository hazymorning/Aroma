package app.aroma.feature.home

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.Organizers
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLook
import app.aroma.data.settings.HomeOrder

data class HomeSources(
    val cookbooks: List<Cookbook> = emptyList(),
    val organizers: Organizers = Organizers(),
    val lists: List<ShoppingListInfo> = emptyList(),
) {
    fun namesById(kind: HomeKind): Map<String, String> =
        when (kind) {
            HomeKind.Cookbook -> cookbooks.associate { it.id to it.name }
            HomeKind.Category -> organizers.categories.associate { it.id to it.name }
            HomeKind.Tag -> organizers.tags.associate { it.id to it.name }
            HomeKind.Shopping -> lists.associate { it.id to it.name }
            else -> emptyMap()
        }

    fun name(block: HomeBlock): String? = namesById(block.kind)[block.source]

    /** A section whose cookbook, category or tag is gone waits, unseen, in case it comes back. */
    fun has(block: HomeBlock): Boolean = !block.kind.sourced || name(block) != null
}

/** The days that a week lists can reach into the next one, so it isn't called "This week" then. */
fun HomeBlock.titleIn(sources: HomeSources, resources: Resources): String {
    val name = if (kind == HomeKind.Week && look == HomeLook.Days) R.string.home_look_days else kind.label().name
    return title ?: sources.name(this) ?: resources.getString(name)
}

@Composable
@ReadOnlyComposable
fun HomeBlock.shownTitle(sources: HomeSources = HomeSources()): String = titleIn(sources, LocalResources.current)

internal class KindLabel(
    @param:StringRes val name: Int,
    @param:StringRes val about: Int,
)

internal fun HomeKind.label(): KindLabel =
    when (this) {
        HomeKind.Today -> KindLabel(R.string.home_today, R.string.home_about_today)
        HomeKind.Week -> KindLabel(R.string.home_this_week, R.string.home_about_week)
        HomeKind.Shopping -> KindLabel(R.string.home_shopping_list, R.string.home_about_shopping)
        HomeKind.Pantry -> KindLabel(R.string.pantry_title, R.string.home_about_pantry)
        HomeKind.Rating -> KindLabel(R.string.home_kind_rating, R.string.home_about_rating)
        HomeKind.Ideas -> KindLabel(R.string.home_ideas, R.string.home_about_ideas)
        HomeKind.Quick -> KindLabel(R.string.home_quick, R.string.home_about_quick)
        HomeKind.Newest -> KindLabel(R.string.home_newest, R.string.home_about_newest)
        HomeKind.Random -> KindLabel(R.string.home_kind_random, R.string.home_about_random)
        HomeKind.NotCooked -> KindLabel(R.string.home_kind_not_cooked, R.string.home_about_not_cooked)
        HomeKind.LongAgo -> KindLabel(R.string.recipes_long_ago, R.string.home_about_long_ago)
        HomeKind.CookedLately -> KindLabel(R.string.home_kind_cooked_lately, R.string.home_about_cooked_lately)
        HomeKind.CookedOften -> KindLabel(R.string.home_kind_cooked_often, R.string.home_about_cooked_often)
        HomeKind.TopRated -> KindLabel(R.string.home_kind_top_rated, R.string.home_about_top_rated)
        HomeKind.Pinned -> KindLabel(R.string.home_kind_pinned, R.string.home_about_pinned)
        HomeKind.Saved -> KindLabel(R.string.recipes_saved_open, R.string.home_about_saved)
        HomeKind.Cookbook -> KindLabel(R.string.collection_cookbook, R.string.home_about_cookbook)
        HomeKind.Category -> KindLabel(R.string.home_kind_category, R.string.home_about_category)
        HomeKind.Tag -> KindLabel(R.string.home_kind_tag, R.string.home_about_tag)
        HomeKind.Cookbooks -> KindLabel(R.string.recipes_cookbooks, R.string.home_about_cookbooks)
    }

/** A section that has only one look does not name it. */
@StringRes
fun HomeLook.labelRes(): Int? =
    when (this) {
        HomeLook.Row -> R.string.home_look_row
        HomeLook.List -> R.string.home_look_list
        HomeLook.Grid -> R.string.home_look_grid
        HomeLook.Large -> R.string.home_look_large
        HomeLook.Photo -> R.string.home_look_photo
        HomeLook.Compact -> R.string.home_look_compact
        HomeLook.Strip -> R.string.home_look_strip
        HomeLook.Days -> R.string.home_look_days
        HomeLook.Count -> R.string.home_look_count
        HomeLook.Items -> R.string.home_look_items
        HomeLook.Box -> null
    }

@StringRes
fun HomeOrder.labelRes(): Int =
    when (this) {
        HomeOrder.Own -> R.string.home_order_own
        HomeOrder.Daily -> R.string.home_order_daily
        HomeOrder.Newest -> R.string.sort_newest
        HomeOrder.Rating -> R.string.sort_rating
        HomeOrder.Name -> R.string.sort_name
    }
