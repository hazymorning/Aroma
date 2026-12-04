package app.aroma.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * [read] at once, and again each time one of [tables] changes: one read at a time, which sees every
 * table at one moment, however many changes came while it ran. What reads the same is not told again.
 */
fun <T> AromaDatabase.observe(vararg tables: String, read: suspend () -> T): Flow<T> =
    invalidationTracker
        .createFlow(*tables)
        .conflate()
        .map { read() }
        .distinctUntilChanged()
