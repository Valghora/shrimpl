package com.valghora.shrimpl.core

/** What a web app does with a site whose certificate WebView can't confirm (docs/TEMPLATE_SPEC.md T6.25). */
enum class CertificateAnswer {
    /** The user chose to continue with this very certificate before. */
    CONTINUE,

    ASK,

    /** The user continued with another one before, so the question says that it changed. */
    ASK_AGAIN,

    /** Never a question for a site on the internet: a user can't tell its certificate from an attacker's. */
    BLOCK,
    ;

    companion object {
        /** The answer for the certificate with [fingerprint], null for one that can't be read, at [host], where the user [accepted] one before. */
        fun of(host: String, fingerprint: String?, accepted: String?): CertificateAnswer = when {
            fingerprint == null || !PublicAddress.isPrivateHost(host) -> BLOCK
            accepted == null -> ASK
            accepted == fingerprint -> CONTINUE
            else -> ASK_AGAIN
        }
    }
}
