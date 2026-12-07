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

/** Emits on each later change to [tables], not on collection. */
fun AromaDatabase.changes(vararg tables: String): Flow<Unit> = invalidationTracker.createFlow(*tables, emitInitialState = false).map { }
