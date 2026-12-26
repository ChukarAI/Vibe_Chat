package com.vibelocal.app.core

/**
 * Smart-home pure logic (Home Assistant first; Matter devices
 * arrive through Home Assistant, there is no direct Matter
 * stack in the app and none is claimed).
 */
data class SmartHomeEntity(
    val entityId: String,
    val state: String,
    val friendlyName: String,
    val deviceClass: String = "",
) {
    val domain: String get() = entityId.substringBefore('.')
    val displayName: String
        get() = friendlyName.ifBlank { entityId }
}

val SMART_HOME_CONTROLLABLE_DOMAINS = setOf(
    "switch", "light", "fan", "input_boolean", "humidifier",
    "siren", "media_player",
)

fun isControllableEntity(entityId: String): Boolean =
    entityId.substringBefore('.') in SMART_HOME_CONTROLLABLE_DOMAINS &&
        entityId.substringAfter('.', "").isNotBlank()

private val HEATING_WORDS = listOf(
    "kettle", "heater", "oven", "stove", "boiler", "toaster",
    "iron", "radiator", "furnace", "hot plate", "coffee maker",
    "کتری", "بخاری", "اجاق", "فر", "سماور", "اتو", "آبگرمکن",
    "شوفاژ", "هیتر",
)

/** Heating appliances need explicit confirmation and a
 * mandatory auto-off: unattended heat is the real risk. */
fun isHeatingAppliance(entity: SmartHomeEntity): Boolean {
    val hay = (entity.entityId + " " + entity.friendlyName +
        " " + entity.deviceClass).lowercase()
    return HEATING_WORDS.any { it in hay }
}

fun normalizeHomeAssistantUrl(raw: String): String? {
    val trimmed = raw.trim().trimEnd('/')
    if (trimmed.isBlank()) return null
    val withScheme = if (trimmed.startsWith("http://") ||
        trimmed.startsWith("https://")
    ) {
        trimmed
    } else {
        "http://$trimmed"
    }
    val host = withScheme.substringAfter("://")
        .substringBefore('/').substringBefore(':')
    if (host.isBlank() || ' ' in withScheme) return null
    // Strip a pasted /api suffix; endpoints add it back.
    return withScheme.removeSuffix("/api")
}

/** Auto-off minutes: required 1..120 for heating turn-on. */
fun validAutoOffMinutes(value: Int?): Boolean =
    value != null && value in 1..120
