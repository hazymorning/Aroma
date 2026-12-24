package app.aroma.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

fun <T> AromaDatabase.observe(vararg tables: String, read: suspend () -> T): Flow<T> =
    invalidationTracker
        .createFlow(*tables)
        .map { read() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .conflate()

fun AromaDatabase.changes(vararg tables: String): Flow<Unit> = invalidationTracker.createFlow(*tables, emitInitialState = false).map { }
