// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

/** What Claude may never touch or see, and the clean-up of text before it leaves the phone. */
object Guard {
    // The user cannot unlock these: through them Claude could approve its own requests or install apps.
    private val ALWAYS = setOf("it.vale.screencontroller", "it.vale.timone", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller")
    private val WORDS = listOf("bank", "banca", "banco", "credem", "unicredit", "intesasanpaolo", "bper", "mediolanum", "fineco", "bnl",
        "postepay", "bancoposta", "poste.", "paypal", "satispay", "revolut", "n26", "it.hype", "nexi", "isybank", "bunq", "wise.", "transferwise",
        "tinaba", "mooney", "scalapay", "klarna", "wallet", "coinbase", "binance", "metamask", "ledger", "trading", "etoro", "degiro",
        "authenticator", "authy", "bitwarden", "1password", "onepassword", "lastpass", "dashlane", "keepass", "nordpass", "protonpass", "spid.", "posteid", "cieid", "it.pagopa")

    fun isAlways(pkg: String) = pkg in ALWAYS
    fun isSensitive(pkg: String) = pkg.lowercase().let { p -> WORDS.any { it in p } }
    fun isBlocked(pkg: String?, blocked: Set<String> = Store.blocked.value, allowed: Set<String> = Store.allowed.value): Boolean {
        if (pkg == null) return false
        return isAlways(pkg) || pkg in blocked || (isSensitive(pkg) && pkg !in allowed)
    }

    private val CODE_HINT = Regex("(?i)codice|code|otp|verific|verify|password|passcode|\\bpin\\b|accesso|login|2fa|token")
    private val CODE = Regex("(?<![\\d.,€$/:])(?:[A-Z]{1,2}-)?\\d(?:[ -]?\\d){3,7}(?![\\d€%/:])")
    fun hideCodes(s: String) = if (CODE_HINT.containsMatchIn(s)) CODE.replace(s, "[codice nascosto]") else s
}
