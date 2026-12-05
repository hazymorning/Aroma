package app.aroma.data.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Runs [read] now and after changes to [tables], conflating bursts and skipping equal results. */
fun <T> AromaDatabase.observe(vararg tables: String, read: suspend () -> T): Flow<T> =
    invalidationTracker
        .createFlow(*tables)
        .conflate()
        .map { read() }
        .distinctUntilChanged()
