package com.mochyy.mochymusic.utils

/** Keep headroom for database writes and downloads. A missing disk estimate leaves the configured cap intact. */
internal fun coverDiskBytes(configuredMb: Int, usableBytes: Long): Long {
    val requested = configuredMb.coerceAtLeast(0) * 1_048_576L
    if (usableBytes <= 0) return requested
    val budget = minOf(requested, usableBytes / 8)
    return if (budget < 1_048_576L) 0 else budget
}
