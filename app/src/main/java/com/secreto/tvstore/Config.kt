package com.secreto.tvstore

/**
 * Secreto TV Store identity and trust configuration.
 * Modified by SecretoTools, 2026 — based on Open Shelf (GPL-3.0), see NOTICE.md.
 */
object Config {
    const val USER_AGENT = "SecretoTVStore/" + BuildConfig.VERSION_NAME

    /** Base URL of the signed catalog (catalog.json + catalog.sig + version.json). Empty = bundled catalog only. */
    const val CATALOG_URL: String = BuildConfig.CATALOG_URL

    /**
     * Trusted catalog public keys, "keyId=hexDerX509SubjectPublicKeyInfo" entries separated by ';'.
     * Debug builds trust only the development test key; release builds trust only the keys passed with
     * -Psecreto.catalogKeys (the build fails without them). See docs/CATALOG.md for rotation.
     */
    const val CATALOG_KEYS: String = BuildConfig.CATALOG_KEYS

    /** Public project page. Empty until the SecretoTools repository is published. */
    const val PROJECT_URL: String = BuildConfig.PROJECT_URL

    const val UPSTREAM_URL = "https://github.com/wingedpanther/openshelf"
}
