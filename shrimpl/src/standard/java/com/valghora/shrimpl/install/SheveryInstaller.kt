package com.valghora.shrimpl.install

import com.valghora.shrimpl.apkbuilder.Availability
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.Installer
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.hamondev.shevery.api.SheveryPrivilege

/**
 * Installs through Shevery (docs/SHRIMPL_SPEC.md R6.1): binds [ShellService], which Shevery runs as the
 * shell user, and streams the APK into `pm install`. No prompt per install.
 */
class SheveryInstaller(private val context: Context) : Installer {
    // Live availability: Shevery's binder arrives after app start, and permission can change.
    private val state = MutableStateFlow(currentAvailability())

    // The answers to Shevery's permission dialog: true when granted.
    private val permissionResults = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)

    init {
        SheveryPrivilege.addBinderReceivedListenerSticky { state.value = currentAvailability() }
        SheveryPrivilege.addBinderDeadListener { state.value = currentAvailability() }
        SheveryPrivilege.addPermissionResultListener { _, result ->
            state.value = currentAvailability()
            permissionResults.tryEmit(result == PackageManager.PERMISSION_GRANTED)
        }
    }

    override suspend fun availability(): Availability = currentAvailability().also { state.value = it }

    override fun grantedWithoutAsking() = state.value == Availability.AVAILABLE

    /** Shows Shevery's permission dialog when it is running and hasn't granted Shrimpl access yet. */
    override suspend fun requestAccess(): Boolean = when (availability()) {
        Availability.AVAILABLE -> true
        Availability.UNAVAILABLE -> false
        // Listens before asking, so an answer that comes at once isn't missed.
        Availability.NEEDS_PERMISSION -> coroutineScope {
            val answer = async(start = CoroutineStart.UNDISPATCHED) { permissionResults.first() }
            SheveryPrivilege.requestPermission(PERMISSION_REQUEST)
            answer.await()
        }
    }

    override suspend fun install(apk: File, work: String?, onSession: suspend (Int) -> Unit): InstallResult = withService { service ->
        val (read, write) = ParcelFileDescriptor.createPipe()
        // Write the APK into the pipe while the service reads it into `pm install`. When pm stops
        // reading early the write fails; pm's own result says why, so the write error is dropped.
        val writer = thread(isDaemon = true, name = "shevery-apk") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out -> apk.inputStream().use { it.copyTo(out) } }
            } catch (_: IOException) {
                // The service closed its end of the pipe.
            }
        }
        try {
            PmShell.result(service.install(read, apk.length()))
        } finally {
            read.close()
            writer.join()
        }
    }

    override suspend fun uninstall(packageName: String, work: String?): InstallResult = withService { service ->
        PmShell.result(service.uninstall(packageName))
    }

    private suspend fun withService(block: (IShellService) -> InstallResult): InstallResult {
        if (availability() != Availability.AVAILABLE) {
            return InstallResult.Failure("Shevery is not running or has not granted Shrimpl permission", methodUnavailable = true)
        }
        val args = SheveryPrivilege.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .version(SERVICE_VERSION)
        var connection: ServiceConnection? = null
        val service = withTimeoutOrNull(BIND_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                        if (continuation.isActive) continuation.resume(IShellService.Stub.asInterface(binder))
                    }

                    override fun onServiceDisconnected(name: ComponentName) = Unit
                }.also { SheveryPrivilege.bindUserService(args, it) }
            }
        }
        return try {
            if (service == null) {
                InstallResult.Failure("Shevery did not start Shrimpl's shell service", methodUnavailable = true)
            } else {
                withContext(Dispatchers.IO) { block(service) }
            }
        } catch (e: RemoteException) {
            InstallResult.Failure("Shevery stopped during the install: ${e.message}", methodUnavailable = true)
        } finally {
            connection?.let {
                try {
                    SheveryPrivilege.unbindUserService(args, it, true)
                } catch (_: RuntimeException) {
                    // Shevery throws when it is already gone, and its shell service went with it.
                }
            }
        }
    }

    // pingBinder first: Shevery's permission check throws while it isn't connected.
    private fun currentAvailability(): Availability = when {
        !SheveryPrivilege.pingBinder() -> Availability.UNAVAILABLE
        SheveryPrivilege.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Availability.AVAILABLE
        else -> Availability.NEEDS_PERMISSION
    }

    private companion object {
        const val PERMISSION_REQUEST = 4242
        /** Shevery replaces a running shell service whose version differs; raise it whenever ShellService changes. */
        const val SERVICE_VERSION = 2
        const val BIND_TIMEOUT_MS = 15_000L
    }
}
