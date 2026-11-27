package io.github.adrianss31.apphub.sdk

object AppHubBackupProtocol {
    const val PROTOCOL_VERSION = 1
    const val AUTHORITY_SUFFIX = ".apphub.backup"
    const val PATH_EXPORT = "export"
    const val PATH_IMPORT = "import"

    const val METHOD_PING = "ping"
    const val METHOD_COMMIT_RESTORE = "commit_restore"

    const val KEY_PROTOCOL_VERSION = "protocolVersion"
    const val KEY_PACKAGE_NAME = "packageName"
    const val KEY_VERSION_NAME = "versionName"
    const val KEY_VERSION_CODE = "versionCode"
    const val KEY_ESTIMATED_BYTES = "estimatedBytes"
    const val KEY_OK = "ok"
    const val KEY_ERROR = "error"
    const val KEY_FILES_RESTORED = "filesRestored"

    const val APPHUB_RELEASE_CERT_SHA256 =
        "f23b8a1655c118054bae73beb0a6aad36b82370c4febdc063d4f720a05e447a4"
}
