package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.WindowSize
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The changes App options holds until the app is rebuilt (docs/TEMPLATE_SPEC.md T5.13): the settings that
 * live in the APK; a null is unchanged. Shrimpl applies them to the app's record when it rebuilds the app
 * (docs/SHRIMPL_SPEC.md R11.11).
 */
@Serializable
data class RebuildChanges(
    val name: String? = null,
    val startUrl: String? = null,
    val internalDomains: List<String>? = null,
    val allowMicrophone: Boolean? = null,
    val allowCamera: Boolean? = null,
    val allowNotifications: Boolean? = null,
    val allowLocation: Boolean? = null,
    val stayConnected: Boolean? = null,
    val enableMultiWindow: Boolean? = null,
    val defaultWindowDp: WindowSize? = null,
    val minWindowDp: WindowSize? = null,
) {
    /** The settings these change, in the order App options shows them. */
    val options: Set<AppOption>
        get() = setOfNotNull(
            AppOption.NAME.takeIf { name != null },
            AppOption.ADDRESS.takeIf { startUrl != null },
            AppOption.DOMAINS.takeIf { internalDomains != null },
            AppOption.MICROPHONE.takeIf { allowMicrophone != null },
            AppOption.CAMERA.takeIf { allowCamera != null },
            AppOption.NOTIFICATIONS.takeIf { allowNotifications != null },
            AppOption.LOCATION.takeIf { allowLocation != null },
            AppOption.STAY_CONNECTED.takeIf { stayConnected != null },
            AppOption.MULTI_WINDOW.takeIf { enableMultiWindow != null },
            AppOption.DEFAULT_WINDOW.takeIf { defaultWindowDp != null },
            AppOption.MIN_WINDOW.takeIf { minWindowDp != null },
        )

    /** [profile] with these changes. */
    fun applyTo(profile: Profile): Profile = profile.copy(
        name = name ?: profile.name,
        startUrl = startUrl ?: profile.startUrl,
        internalDomains = internalDomains ?: profile.internalDomains,
        allowMicrophone = allowMicrophone ?: profile.allowMicrophone,
        allowCamera = allowCamera ?: profile.allowCamera,
        allowNotifications = allowNotifications ?: profile.allowNotifications,
        allowLocation = allowLocation ?: profile.allowLocation,
        stayConnected = stayConnected ?: profile.stayConnected,
        enableMultiWindow = enableMultiWindow ?: profile.enableMultiWindow,
        defaultWindowDp = defaultWindowDp ?: profile.defaultWindowDp,
        minWindowDp = minWindowDp ?: profile.minWindowDp,
    )

    /** These changes without the ones [built] already has, such as after the rebuild that made them. */
    fun against(built: Profile): RebuildChanges = between(built, applyTo(built))

    /**
     * These changes brought back by an Undo, which found [now] in place of the [replaced] ones that took their place:
     * a setting changed since keeps its newer value. [built] is the profile of the build.
     */
    fun undoing(replaced: RebuildChanges, now: RebuildChanges, built: Profile): RebuildChanges {
        val since = between(replaced.applyTo(built), now.applyTo(built))
        return between(built, since.applyTo(applyTo(built)))
    }

    /** These changes as the app stores and sends them; [decode] reads them back. */
    fun encode(): String = CHANGES_JSON.encodeToString(serializer(), this)

    companion object {
        /** What a rebuild has to change to take an app from the [built] profile to the [wanted] one. */
        fun between(built: Profile, wanted: Profile) = RebuildChanges(
            name = wanted.name.takeIf { it != built.name },
            startUrl = wanted.startUrl.takeIf { it != built.startUrl },
            internalDomains = wanted.internalDomains.takeIf { it != built.internalDomains },
            allowMicrophone = wanted.allowMicrophone.takeIf { it != built.allowMicrophone },
            allowCamera = wanted.allowCamera.takeIf { it != built.allowCamera },
            allowNotifications = wanted.allowNotifications.takeIf { it != built.allowNotifications },
            allowLocation = wanted.allowLocation.takeIf { it != built.allowLocation },
            stayConnected = wanted.stayConnected.takeIf { it != built.stayConnected },
            enableMultiWindow = wanted.enableMultiWindow.takeIf { it != built.enableMultiWindow },
            defaultWindowDp = wanted.defaultWindowDp.takeIf { it != built.defaultWindowDp },
            minWindowDp = wanted.minWindowDp.takeIf { it != built.minWindowDp },
        )

        /** Every setting that needs a rebuild as [profile] has it. */
        fun of(profile: Profile) = RebuildChanges(
            name = profile.name,
            startUrl = profile.startUrl,
            internalDomains = profile.internalDomains,
            allowMicrophone = profile.allowMicrophone,
            allowCamera = profile.allowCamera,
            allowNotifications = profile.allowNotifications,
            allowLocation = profile.allowLocation,
            stayConnected = profile.stayConnected,
            enableMultiWindow = profile.enableMultiWindow,
            defaultWindowDp = profile.defaultWindowDp,
            minWindowDp = profile.minWindowDp,
        )

        /** What [encode] wrote, or null when [text] is null or isn't that. */
        fun decode(text: String?): RebuildChanges? = decodeChanges(text, serializer())
    }
}

/** How changes are written: only the ones made, and a field a newer build added is skipped. */
internal val CHANGES_JSON = Json { ignoreUnknownKeys = true }

/** [text] read as [serializer]'s changes; null when it is null or something else. */
internal fun <T> decodeChanges(text: String?, serializer: KSerializer<T>): T? = try {
    text?.let { CHANGES_JSON.decodeFromString(serializer, it) }
} catch (_: SerializationException) {
    null
}
