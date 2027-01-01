package app.aroma.feature.home

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLayout
import app.aroma.data.settings.HomeOrder
import app.aroma.data.settings.has
import app.aroma.data.settings.listsFor
import app.aroma.ui.components.AddRow
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.ReorderSheet
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetEnd
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SheetTop
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.onTitleBaseline
import app.aroma.ui.components.scrollsInSheet
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space

private val HomeKind.asksSource: Boolean get() = sourced || this == HomeKind.Shopping

private enum class KindGroup(
    @param:StringRes val label: Int,
) {
    Day(R.string.home_group_day),
    Suggestions(R.string.home_group_suggestions),
    Collections(R.string.home_group_collections),
}

private val HomeKind.group: KindGroup
    get() =
        when {
            boxed -> KindGroup.Day
            ordered || this == HomeKind.Cookbooks -> KindGroup.Collections
            else -> KindGroup.Suggestions
        }

@Composable
internal fun HomeAddSheet(
    blocks: List<HomeBlock>,
    sources: HomeSources,
    onAdd: (HomeKind, String?) -> Unit,
    onNewCookbook: (String) -> Unit,
    onNewList: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf<HomeKind?>(null) }
    var naming by rememberSaveable { mutableStateOf<HomeKind?>(null) }
    var chosen by remember { mutableStateOf<(() -> Unit)?>(null) }
    val dismiss by rememberUpdatedState(onDismiss)
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(choosing?.label()?.name ?: R.string.home_edit_add)) { hideThen ->
        LaunchedEffect(chosen) {
            val add = chosen ?: return@LaunchedEffect
            hideThen {
                dismiss()
                add()
            }
        }
        BackHandler(enabled = choosing != null) { choosing = null }
        AnimatedContent(
            targetState = choosing,
            transitionSpec = { fadeThrough() },
            label = "homeAddStep",
        ) { kind ->
            Column(Modifier.scrollsInSheet().padding(bottom = Space.s16)) {
                if (kind == null) {
                    Kinds(blocks, onPick = { picked ->
                        when {
                            picked == HomeKind.Pinned -> naming = picked
                            picked.asksSource -> choosing = picked
                            else -> chosen = { onAdd(picked, null) }
                        }
                    })
                } else {
                    Sources(kind, blocks, sources, onPick = { chosen = { onAdd(kind, it) } }, onNewCookbook = { naming = kind })
                }
            }
        }
    }
    naming?.let { kind ->
        val cookbook = kind == HomeKind.Cookbook
        NameDialog(
            title = stringResource(if (cookbook) R.string.cookbook_new else R.string.shopping_create_list),
            confirmLabel = stringResource(R.string.action_add),
            onConfirm = { name -> chosen = { if (cookbook) onNewCookbook(name) else onNewList(name) } },
            onDismiss = { naming = null },
        )
    }
}

@Composable
private fun ColumnScope.Kinds(blocks: List<HomeBlock>, onPick: (HomeKind) -> Unit) {
    HomeKind.entries
        .filterNot { it.once && blocks.has(it) }
        .groupBy { it.group }
        .entries
        .forEachIndexed { index, (group, kinds) ->
            val top = if (index == 0) SheetTop else Space.s32
            GroupHead(stringResource(group.label), Modifier.padding(start = PageMargin, end = PageMargin, top = top, bottom = Space.s4))
            kinds.forEachIndexed { place, kind ->
                if (place > 0) Separator()
                val label = kind.label()
                SettingsRow(
                    title = stringResource(label.name),
                    description = stringResource(label.about),
                    onClick = { onPick(kind) },
                    chevron = kind.asksSource,
                )
            }
        }
}

@Composable
private fun ColumnScope.Sources(
    kind: HomeKind,
    blocks: List<HomeBlock>,
    sources: HomeSources,
    onPick: (String?) -> Unit,
    onNewCookbook: () -> Unit,
) {
    val names = sources.namesById(kind)
    if (kind == HomeKind.Category && names.isEmpty()) SmallNote(stringResource(R.string.home_no_categories))
    if (kind == HomeKind.Tag && names.isEmpty()) SmallNote(stringResource(R.string.home_no_tags))
    val choices = if (kind == HomeKind.Shopping) listOf(null) + names.keys else names.keys
    choices.forEachIndexed { index, id ->
        if (index > 0) Separator()
        val present = blocks.has(kind, id)
        SettingsRow(
            title = names[id] ?: stringResource(R.string.home_list_current),
            description = if (present) stringResource(R.string.home_already) else null,
            onClick = if (present) null else ({ onPick(id) }),
            chevron = false,
            titleColor = if (present) AromaTheme.colors.inkSecondary else AromaTheme.colors.ink,
        )
    }
    if (kind == HomeKind.Cookbook && choices.isNotEmpty()) Separator()
    if (kind == HomeKind.Cookbook) AddRow(stringResource(R.string.cookbook_new), onClick = onNewCookbook)
}

@Composable
internal fun HomeBlockSheet(
    block: HomeBlock,
    blocks: List<HomeBlock>,
    sources: HomeSources,
    recipeCount: Int,
    onChange: ((HomeBlock) -> HomeBlock) -> Unit,
    onArrange: () -> Unit,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val kind = block.kind
    val looks = kind.looks.mapNotNull { it.labelRes() }
    val ownName = block.copy(title = null).shownTitle(sources)
    var name by rememberSaveable(block.id) { mutableStateOf(block.title.orEmpty()) }
    val change = { choose: (HomeBlock) -> HomeBlock ->
        // A name like the section's own goes back to following it, in another language or after a cookbook is renamed.
        val title = HomeLayout.titleOf(name)?.takeIf { it != ownName }
        onChange { choose(it.copy(title = title)) }
    }
    val keepName = { change { it } }
    AromaBottomSheet(
        onDismiss = {
            keepName()
            onDismiss()
        },
        title = block.shownTitle(sources),
        meta = { Text(stringResource(kind.label().about), style = AromaTheme.type.bodySmall) },
    ) { hideThen ->
        SheetGroups {
            // Today and the question for a rating show no name on Home.
            if (kind != HomeKind.Today && kind != HomeKind.Rating) {
                SheetGroup(stringResource(R.string.editor_name)) {
                    LabeledTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = null,
                        placeholder = ownName,
                        spokenName = stringResource(R.string.editor_name),
                        modifier = Modifier.padding(horizontal = PageMargin),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        onSubmit = {
                            keepName()
                            focus.clearFocus()
                        },
                    )
                }
            }
            if (kind == HomeKind.Pinned) {
                SheetGroup(
                    title = stringResource(R.string.nav_recipes),
                    actionLabel = stringResource(R.string.action_add),
                    onAction = {
                        keepName()
                        hideThen(onPick)
                    },
                ) {
                    SmallNote(pluralStringResource(R.plurals.recipe_count, recipeCount, recipeCount))
                }
            }
            if (looks.size > 1) {
                SheetGroup(stringResource(R.string.home_block_look)) {
                    ChoicePills(
                        options = looks.map { stringResource(it) },
                        selectedIndex = kind.looks.indexOf(block.look),
                        onSelect = { look -> change { it.copy(look = kind.looks[look]) } },
                    )
                }
            }
            if (kind.ordered) {
                Column {
                    OrderHead(
                        arranges = block.order == HomeOrder.Own,
                        onArrange = {
                            keepName()
                            hideThen(onArrange)
                        },
                    )
                    ChoicePills(
                        options = HomeOrder.entries.map { stringResource(it.labelRes()) },
                        selectedIndex = block.order.ordinal,
                        onSelect = { order -> change { it.copy(order = HomeOrder.entries[order]) } },
                    )
                }
            }
            if (kind == HomeKind.Shopping) {
                val names = sources.namesById(kind)
                val lists = blocks.listsFor(block, names.keys)
                SheetGroup(stringResource(R.string.home_shopping_list)) {
                    ChoicePills(
                        options = lists.map { names[it] ?: stringResource(R.string.home_list_current) },
                        selectedIndex = lists.indexOf(block.source).coerceAtLeast(0),
                        onSelect = { list -> change { it.copy(source = lists[list]) } },
                    )
                }
            }
            SheetEnd(R.drawable.ic_remove, stringResource(R.string.home_remove), destructive = false) {
                hideThen {
                    onDismiss()
                    onRemove()
                }
            }
        }
    }
}

/** Like the head of a [SheetGroup]. Beside the title one word is enough for the action, but TalkBack says all of it. */
@Composable
private fun OrderHead(arranges: Boolean, onArrange: () -> Unit) {
    Row(
        Modifier.padding(start = PageMargin, end = PageMargin, bottom = SectionTitleGap),
        horizontalArrangement = Arrangement.spacedBy(Space.s16),
    ) {
        GroupHead(stringResource(R.string.home_block_order), Modifier.weight(1f).alignByBaseline())
        if (arranges) {
            Box(Modifier.alignByBaseline().onTitleBaseline()) {
                TextAction(stringResource(R.string.action_change), onArrange, spoken = stringResource(R.string.home_block_arrange))
            }
        }
    }
}

@Composable
internal fun HomeArrangeSheet(title: String, recipes: List<RecipeSummary>, onOrder: (List<String>) -> Unit, onDismiss: () -> Unit) {
    ReorderSheet(
        title = title,
        hint = stringResource(R.string.home_arrange_hint),
        items = recipes,
        key = { it.id },
        onOrder = onOrder,
        onDismiss = onDismiss,
        contentPadding = PaddingValues(vertical = Space.s8),
        empty = stringResource(R.string.collection_empty),
    ) { recipe, modifier, handle ->
        RecipeRow(
            recipe,
            onClick = null,
            modifier = modifier.padding(start = Space.s20, top = Space.s8, bottom = Space.s8),
            trailing = { handle() },
        )
    }
}
