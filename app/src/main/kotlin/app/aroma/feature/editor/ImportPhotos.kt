package app.aroma.feature.editor

import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.Skeleton
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Nothing to [take] a photo with on a device without a camera. */
internal class PhotoSources(val pick: () -> Unit, val take: (() -> Unit)?)

@Composable
internal fun rememberPhotoSources(room: Int, onOpenApp: (open: () -> Unit) -> Unit, onAdd: (List<Uri>) -> Unit): PhotoSources {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openApp by rememberUpdatedState(onOpenApp)
    val add by rememberUpdatedState(onAdd)
    val pickOne = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { add(listOf(it)) } }
    val pickSome =
        rememberLauncherForActivityResult(remember(room) { PickMultipleVisualMedia(room.coerceAtLeast(2)) }) { uris ->
            if (uris.isNotEmpty()) add(uris)
        }
    var taking by rememberSaveable { mutableStateOf<Uri?>(null) }
    val camera =
        rememberLauncherForActivityResult(TakePicture()) { taken ->
            val uri = taking ?: return@rememberLauncherForActivityResult
            taking = null
            if (taken) add(listOf(uri)) else scope.launch(Dispatchers.IO) { forgetCameraPhoto(context, uri) }
        }
    val hasCamera = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    return remember(room, hasCamera) {
        PhotoSources(
            pick = {
                val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                openApp { if (room > 1) pickSome.launch(request) else pickOne.launch(request) }
            },
            take =
                if (hasCamera) {
                    {
                        scope.launch {
                            val uri = withContext(Dispatchers.IO) { newCameraPhoto(context) }
                            taking = uri
                            openApp { camera.launch(uri) }
                        }
                    }
                } else {
                    null
                },
        )
    }
}

@Composable
internal fun PhotoStrip(
    photos: List<ImportPhoto>,
    editable: Boolean,
    sources: PhotoSources,
    onRemove: (ImportPhoto) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        photos.forEachIndexed { index, photo ->
            key(photo.id) {
                PhotoThumbnail(photo, index + 1, editable, { onRemove(photo) }, Modifier.weight(1f, fill = false))
            }
        }
        if (editable && photos.size < MAX_IMPORT_PHOTOS) {
            AddPhotoTile(
                R.drawable.ic_add_photo_alternate,
                stringResource(R.string.add_photos_choose),
                sources.pick,
                Modifier.weight(1f, fill = false),
            )
            sources.take?.let { take ->
                AddPhotoTile(R.drawable.ic_photo_camera, stringResource(R.string.add_photos_take), take, Modifier.weight(1f, fill = false))
            }
        }
    }
}

@Composable
private fun PhotoThumbnail(
    photo: ImportPhoto,
    number: Int,
    removable: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.widthIn(max = PhotoTileSize).aspectRatio(1f)) {
        if (photo.file == null) {
            Skeleton(Modifier.matchParentSize(), shape = AromaTheme.shapes.thumbnail)
        } else {
            AsyncImage(
                model = photo.file,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .matchParentSize()
                        .clip(AromaTheme.shapes.thumbnail)
                        .background(AromaTheme.colors.surfacePressed),
            )
            if (removable) {
                RemovePhotoButton(
                    number,
                    onRemove,
                    Modifier.align(Alignment.TopEnd).offset(x = RemoveReach, y = -RemoveReach),
                )
            }
        }
    }
}

@Composable
private fun RemovePhotoButton(number: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.add_photos_remove, number)
    Box(
        modifier
            .size(TouchTarget)
            .clickable(
                interactionSource = null,
                indication = ripple(bounded = false, radius = RemoveMark / 2),
                role = Role.Button,
                onClick = onClick,
            ).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(RemoveMark).background(AromaTheme.colors.bar, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            DecorativeIcon(R.drawable.ic_close, AromaTheme.colors.ink, size = Glyph.meta)
        }
    }
}

@Composable
private fun AddPhotoTile(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .widthIn(max = PhotoTileSize)
            .aspectRatio(1f)
            .clip(AromaTheme.shapes.thumbnail)
            .background(AromaTheme.tonalFill)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        DecorativeIcon(icon, AromaTheme.colors.inkSecondary, size = Glyph.nav)
    }
}

private val PhotoTileSize = 72.dp
private val RemoveMark = 24.dp
private val RemoveReach = (TouchTarget - RemoveMark) / 2 - Space.s4
