package app.aroma

import android.content.Context

val Context.filesAuthority: String get() = "$packageName.files"
