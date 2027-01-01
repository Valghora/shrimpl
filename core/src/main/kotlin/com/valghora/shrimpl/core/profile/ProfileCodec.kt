package com.valghora.shrimpl.core.profile

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A profile can't be read: not JSON, or values that fail validation ([errors]). */
class ProfileException(message: String, val errors: List<FieldError> = emptyList()) : Exception(message)

/** Reads and writes profiles as JSON (docs/SHRIMPL_SPEC.md R7.1, R11.1). */
object ProfileCodec {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = true
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    /** For what a person wrote: a typo must not silently fall back to a default. */
    private val strict = Json(json) {
        ignoreUnknownKeys = false
        coerceInputValues = false
    }

    /**
     * Parses and validates; throws [ProfileException] describing every problem. Another version of Shrimpl can have written it, so a
     * setting this one doesn't know is left out, and a choice it doesn't know becomes the default.
     */
    fun decode(text: String): Profile = decode(json, text)

    /** [decode], for which an unknown setting or choice is a problem too. */
    fun decodeStrict(text: String): Profile = decode(strict, text)

    private fun decode(json: Json, text: String): Profile {
        val profile = try {
            json.decodeFromJsonElement(Profile.serializer(), upgrade(json.parseToJsonElement(text)))
        } catch (e: SerializationException) {
            throw ProfileException("invalid profile JSON: ${e.message}")
        } catch (e: IllegalArgumentException) {
            throw ProfileException("invalid profile JSON: ${e.message}")
        }
        val errors = ProfileValidator.validate(profile)
        if (errors.isNotEmpty()) {
            throw ProfileException(
                "invalid profile:\n" + errors.joinToString("\n") { "  - ${it.field}: ${it.message}" },
                errors,
            )
        }
        return profile
    }

    /** [profile] as JSON, every field written out. */
    fun encode(profile: Profile): String = json.encodeToString(Profile.serializer(), profile)

    /**
     * Upgrades fields older profiles wrote; anything else is returned unchanged. Before header modes
     * there was only `headerColor`: `"system"`, or a color that was always used; those get the matching
     * `headerMode`. Before Stay connected there was `keepAliveWhenHidden`, which is dropped: those apps
     * pause when hidden (T8.5). `nativeContextMenu` is dropped too: the app's menu is always on (T5.5).
     */
    fun upgrade(element: JsonElement): JsonElement {
        if (element !is JsonObject) return element
        return upgradeHeader(JsonObject(element - DROPPED))
    }

    /** Fields that no longer exist. */
    private val DROPPED = setOf("keepAliveWhenHidden", "nativeContextMenu")

    private fun upgradeHeader(element: JsonObject): JsonObject {
        if ("headerMode" in element) return element
        val header = (element["headerColor"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return element
        val upgraded = element.toMutableMap()
        if (header == Profile.SYSTEM) {
            upgraded["headerMode"] = JsonPrimitive("system")
            upgraded["headerColor"] = JsonPrimitive(Profile.DEFAULT_HEADER_COLOR)
        } else {
            upgraded["headerMode"] = JsonPrimitive("custom")
        }
        return JsonObject(upgraded)
    }
}
