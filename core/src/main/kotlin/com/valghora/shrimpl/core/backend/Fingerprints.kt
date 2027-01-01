package com.valghora.shrimpl.core.backend

/** A certificate's SHA-256, given as hexadecimal digits, as records and pages have it: two upper-case digits and a colon. */
fun fingerprintOf(certificate: String): String = certificate.chunked(2).joinToString(":") { it.uppercase() }

/** [fingerprint] for a page (docs/SHRIMPL_SPEC.md R5.4): its start and its end, which is enough to compare two by eye. */
fun shortFingerprint(fingerprint: String): String {
    val pairs = fingerprint.split(":")
    if (pairs.size <= STARTS + ENDS) return fingerprint
    return pairs.take(STARTS).joinToString(":") + " … " + pairs.takeLast(ENDS).joinToString(":")
}

private const val STARTS = 8
private const val ENDS = 2
