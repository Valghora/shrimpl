package com.valghora.shrimpl

import com.valghora.shrimpl.apkbuilder.ApkBuilder
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The APK builder that this Shrimpl includes. */
internal val AppContainer.builder: ApkBuilder get() = (backends.included as ApkBackend).builder

/** Builds and installs an app as Shrimpl's pages do, with the method in Settings, and returns how it ended. */
internal fun AppContainer.build(order: BuildOrder): BuildState? = runBlocking {
    val scope = CoroutineScope(Dispatchers.Default + Job())
    try {
        val build = BuildController(this@build, scope)
        build.start(order)
        withTimeout(150_000) { build.state.first { it != null && it !is BuildState.Running } }
    } finally {
        scope.cancel()
    }
}
