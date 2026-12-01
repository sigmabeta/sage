package net.sigmabeta.sage.storage.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/*
 * Typed settings over the string half of [Storage]. Both kinds are stored as text, so the stored
 * data is the same on every backend and readable by hand:
 *
 *  - a boolean is exactly `true` or `false`, in lowercase;
 *  - an enum is its exact `name` (case-sensitive; never its ordinal).
 *
 * Anything else, and a missing value, reads as the default the caller gives. The key is always the
 * caller's: this code never builds or alters one.
 */

/** Saves [value] under [key] as `true` or `false`. */
fun Storage.saveBoolean(key: String, value: Boolean) = saveString(key, value.toString())

/**
 * The boolean saved under [key], now and after each save. A missing value, or text other than
 * exactly `true` or `false`, reads as [default].
 */
fun Storage.booleanFlow(key: String, default: Boolean): Flow<Boolean> =
    savedStringFlow(key).map { it?.toBooleanStrictOrNull() ?: default }

/** Saves [value] under [key] as its [Enum.name]. */
fun <E : Enum<E>> Storage.saveEnum(key: String, value: E) = saveString(key, value.name)

/**
 * The [E] saved under [key], now and after each save. A missing value, or text that is not exactly
 * the name of an entry, reads as [default].
 */
inline fun <reified E : Enum<E>> Storage.enumFlow(key: String, default: E): Flow<E> =
    savedStringFlow(key).map { stored -> enumValues<E>().firstOrNull { it.name == stored } ?: default }
