package app.aroma.core.model

import kotlin.enums.enumEntries

inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = enumEntries<E>().firstOrNull { it.name == name }
