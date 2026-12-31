package net.sigmabeta.sage.library.screens

/**
 * The row id of the folder at [path], the same whenever it is shown.
 *
 * A 64-bit FNV-1a hash, because `hashCode` is equal for siblings as plain as `Aa` and `BB`, and two rows with one id
 * replace the whole screen with an error. At 64 bits even a million folders on a screen have no real chance of it.
 */
internal fun folderRowId(path: String): Long =
    path.fold(FNV_OFFSET_BASIS) { hash, char -> (hash xor char.code.toLong()) * FNV_PRIME }

private const val FNV_OFFSET_BASIS = -0x340d631b7bdddcdbL
private const val FNV_PRIME = 0x100000001b3L
