package com.valghora.shrimpl.backend

import com.valghora.shrimpl.data.InstallMethod

/** The install methods as Shrimpl's settings use them (docs/SHRIMPL_SPEC.md R6.2), which gives them no way to the builder (R4.6). */
interface InstallMethods {
    /** The methods Settings offers, in the order it lists them. */
    val methods: List<InstallMethod>

    /** Whether the user has let Shrimpl use [method] already, so Settings shows it without asking. */
    fun isGranted(method: InstallMethod): Boolean

    /** Asks for [method]'s access (the root manager's prompt, Shizuku's dialog); whether it was granted. */
    suspend fun requestAccess(method: InstallMethod): Boolean

    /** A build that installs nothing itself (R12.8). */
    object None : InstallMethods {
        override val methods = emptyList<InstallMethod>()

        override fun isGranted(method: InstallMethod) = false

        override suspend fun requestAccess(method: InstallMethod) = false
    }
}
