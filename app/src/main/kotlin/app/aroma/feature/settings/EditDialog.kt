package app.aroma.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.NameDialog

/** Creating, renaming or deleting a named thing, such as an aisle; [id] and [name] are empty when creating. */
internal data class Edit(val kind: Kind, val id: String = "", val name: String = "") {
    enum class Kind { Create, Rename, Delete }

    companion object {
        /** Keeps the dialog open across activity recreation. */
        val Saver: Saver<Edit?, List<String>> =
            Saver(
                save = { edit -> edit?.let { listOf(it.kind.name, it.id, it.name) } },
                restore = { saved -> Edit(Kind.valueOf(saved[0]), saved[1], saved[2]) },
            )
    }
}

/**
 * Asks for a new thing's name, for a name to replace [name], or whether to delete it for good. Each answer also closes
 * the dialog through [onDismiss].
 */
@Composable
internal fun EditDialog(
    kind: Edit.Kind,
    name: String,
    createTitle: String,
    renameTitle: String,
    deleteTitle: String,
    deleteText: String,
    onCreate: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    createLabel: String = stringResource(R.string.action_add),
) {
    when (kind) {
        Edit.Kind.Create -> {
            NameDialog(
                title = createTitle,
                initial = "",
                confirmLabel = createLabel,
                onConfirm = {
                    onCreate(it)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        Edit.Kind.Rename -> {
            NameDialog(
                title = renameTitle,
                initial = name,
                onConfirm = {
                    onRename(it)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        Edit.Kind.Delete -> {
            AromaAlertDialog(
                onDismiss = onDismiss,
                title = deleteTitle,
                text = deleteText,
                confirmLabel = stringResource(R.string.action_delete),
                onConfirm = {
                    onDelete()
                    onDismiss()
                },
                dismissLabel = stringResource(R.string.action_cancel),
                destructive = true,
            )
        }
    }
}
