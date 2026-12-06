package app.aroma.ui.components

import androidx.annotation.StringRes
import app.aroma.R
import app.aroma.data.AromaError

@StringRes
fun AromaError.titleRes(): Int =
    when (this) {
        is AromaError.Offline -> R.string.error_offline_title
        is AromaError.HostNotFound -> R.string.error_host_title
        is AromaError.Certificate -> R.string.error_certificate_title
        is AromaError.Unauthorized, is AromaError.InvalidCredentials -> R.string.error_auth_title
        is AromaError.Forbidden -> R.string.error_forbidden_title
        is AromaError.NotFound -> R.string.error_not_found_title
        is AromaError.NotMealie -> R.string.error_not_mealie_title
        is AromaError.UnsupportedVersion -> R.string.error_version_title
        is AromaError.ImportFailed -> R.string.error_import_title
        is AromaError.PhotoUnreadable -> R.string.error_photo_title
        is AromaError.AiFailed -> R.string.error_ai_title
        is AromaError.BackupUnreadable -> R.string.error_backup_title
        is AromaError.FileFailed -> R.string.error_file_title
        is AromaError.Server, is AromaError.Unknown -> R.string.error_generic_title
    }

@StringRes
fun AromaError.messageRes(): Int =
    when (this) {
        is AromaError.Offline -> {
            R.string.error_offline_message
        }

        is AromaError.HostNotFound -> {
            R.string.error_host_message
        }

        is AromaError.Certificate -> {
            R.string.error_certificate_message
        }

        is AromaError.Unauthorized -> {
            R.string.error_session_message
        }

        is AromaError.InvalidCredentials -> {
            R.string.error_credentials_message
        }

        is AromaError.Forbidden -> {
            R.string.error_forbidden_message
        }

        is AromaError.NotFound -> {
            R.string.error_not_found_message
        }

        is AromaError.NotMealie -> {
            R.string.error_not_mealie_message
        }

        is AromaError.UnsupportedVersion -> {
            R.string.error_version_message
        }

        is AromaError.ImportFailed -> {
            when (reason) {
                AromaError.ImportFailed.Reason.NoRecipe -> R.string.error_import_message
                AromaError.ImportFailed.Reason.NoRecipeInPhotos -> R.string.error_import_photos
                AromaError.ImportFailed.Reason.PageUnreachable -> R.string.error_import_unreachable
                AromaError.ImportFailed.Reason.PostUnreadable -> R.string.error_import_post_unreadable
                AromaError.ImportFailed.Reason.VideoUnavailable -> R.string.error_import_video
                AromaError.ImportFailed.Reason.NoAnswer -> R.string.error_import_no_answer
            }
        }

        is AromaError.AiFailed -> {
            when (reason) {
                AromaError.AiFailed.Reason.Off -> R.string.error_ai_off
                AromaError.AiFailed.Reason.KeyRejected -> R.string.error_ai_key
                AromaError.AiFailed.Reason.Limit -> R.string.error_ai_limit
                AromaError.AiFailed.Reason.Busy -> R.string.error_ai_busy
                AromaError.AiFailed.Reason.NoAnswer -> R.string.error_ai_no_answer
                AromaError.AiFailed.Reason.Refused -> R.string.error_ai_refused
                AromaError.AiFailed.Reason.BadRequest -> R.string.error_ai_request
                AromaError.AiFailed.Reason.Unreadable -> R.string.error_ai_unreadable
            }
        }

        is AromaError.PhotoUnreadable -> {
            R.string.error_photo_message
        }

        is AromaError.FileFailed -> {
            R.string.error_file_message
        }

        is AromaError.BackupUnreadable -> {
            when (reason) {
                AromaError.BackupUnreadable.Reason.NotABackup -> R.string.error_backup_not_aroma
                AromaError.BackupUnreadable.Reason.Newer -> R.string.error_backup_newer
                AromaError.BackupUnreadable.Reason.Damaged -> R.string.error_backup_damaged
            }
        }

        is AromaError.Server, is AromaError.Unknown -> {
            R.string.error_generic_message
        }
    }
