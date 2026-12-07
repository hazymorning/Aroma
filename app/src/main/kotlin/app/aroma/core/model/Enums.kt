package app.aroma.core.model

import kotlin.enums.enumEntries

/** The entry of [E] called [name]; null for no name or one this version does not know. */
inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = enumEntries<E>().firstOrNull { it.name == name }
