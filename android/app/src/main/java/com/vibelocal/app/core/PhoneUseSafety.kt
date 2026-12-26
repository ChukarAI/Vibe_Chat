package com.vibelocal.app.core

/** Pure Phone Use safety helpers, hostile-tested standalone. */

private val SENSITIVE_LABELS = listOf(
    "pay", "payment", "checkout", "confirm purchase",
    "place order", "buy now", "password", "passcode", "pin",
    "otp", "verification code", "card number", "cvv",
    "پرداخت", "خرید", "گذرواژه", "رمز عبور", "کد تأیید",
    "کد تایید",
)

/** A tap/type target whose label is a payment or credential
 * surface. Word-boundary-ish: "Pay" and "Pay now" match,
 * "Payment history" reading does not need a tap block, but
 * tapping it is harmless; we still block only action verbs
 * and credential fields. */
fun isSensitiveActionLabel(label: String?): Boolean {
    val text = label?.trim()?.lowercase().orEmpty()
    if (text.isEmpty()) return false
    return SENSITIVE_LABELS.any { needle ->
        text == needle ||
            text.startsWith("$needle ") ||
            text.startsWith("$needle:") ||
            " $needle " in " $text " && needle.contains(' ')
    }
}

/** Idempotency key: same action_id with different tool or
 * arguments is a different action, never a replay. Typed
 * text is hashed, never stored in the key. */
fun receiptKey(
    actionId: String,
    tool: String,
    arguments: Map<String, String>,
): String {
    val args = arguments.entries
        .filter { it.key != "action_id" }
        .sortedBy { it.key }
        .joinToString("&") { (k, v) ->
            "$k=${if (k == "text") v.hashCode() else v}"
        }
    return "$actionId|$tool|$args"
}

/** Allowlist entry matches package or app label exactly
 * (case-insensitive), never a substring. */
fun allowlistMatches(
    allowlist: Set<String>,
    packageName: String?,
    label: String?,
): Boolean {
    if (allowlist.isEmpty()) return false
    val pkg = packageName?.lowercase()
    val name = label?.trim()?.lowercase()
    return (pkg != null && pkg in allowlist) ||
        (name != null && name in allowlist)
}

private val IRREVERSIBLE_LABELS = listOf(
    "send", "delete", "remove", "submit", "post", "share",
    "transfer", "confirm", "discard", "erase",
    "بفرست", "ارسال", "حذف", "ثبت", "اشتراک", "انتقال",
    "تأیید", "تایید",
)

/** Actions that cannot be taken back once tapped. Phone Use
 * pauses for an explicit confirmation before these, even
 * inside a pre-approved scheduled job. Purchases stay fully
 * blocked by [isSensitiveActionLabel], which is stronger. */
fun isIrreversibleActionLabel(label: String?): Boolean {
    val text = label?.trim()?.lowercase().orEmpty()
    if (text.isEmpty()) return false
    return IRREVERSIBLE_LABELS.any { needle ->
        text == needle || text.startsWith("$needle ") ||
            text.startsWith("$needle:") || text.endsWith(" $needle")
    }
}

fun parseJobBoolean(raw: String?, default: Boolean): Boolean =
    when (raw?.trim()?.lowercase()) {
        "true", "1", "yes" -> true
        "false", "0", "no" -> false
        else -> default
    }
