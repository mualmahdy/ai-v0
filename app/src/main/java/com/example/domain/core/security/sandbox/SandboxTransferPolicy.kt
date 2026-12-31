package com.example.domain.core.security.sandbox

import java.security.MessageDigest
import java.text.Normalizer

/**
 * The rules deciding which bytes may leave the workspace for a sandbox runner
 * (contract AI-V0-SEC-SBX-02 §A2/§A3). Pure functions: the same rules guard the
 * outgoing manifest and the files a runner sends back.
 */
object SandboxTransferPolicy {

    const val MAX_FILES = 100
    const val MAX_FILE_BYTES = 1024 * 1024
    const val MAX_TOTAL_BYTES = 4 * 1024 * 1024
    private const val MAX_PATH_CHARS = 512

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

    /** Why [path] is not an unambiguous workspace-relative path, or null. */
    fun pathViolation(path: String): String? {
        if (path.isBlank() || path.length > MAX_PATH_CHARS) return "مسار فارغ أو أطول من اللازم"
        if (path.any { it.isISOControl() }) return "محارف تحكم في المسار"
        if (path.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(path)) return "مسار مطلق"
        if ('\\' in path) return "فاصل مسار ملتبس"
        if (path.split('/').any { it == "" || it == "." || it == ".." || it != it.trim() }) {
            return "مقاطع مسار غير مسموحة"
        }
        if (Normalizer.normalize(path, Normalizer.Form.NFC) != path) return "ترميز مسار ملتبس"
        return null
    }

    private val DENIED_DIRS = setOf(".git", ".ssh", ".aws", ".gnupg", ".azure", ".kube", ".docker", ".gradle")
    private val DENIED_NAMES = setOf(
        ".npmrc", ".pypirc", ".netrc", ".git-credentials", "gradle.properties", "local.properties",
        "google-services.json", "secrets.properties", "secrets.defaults.properties", "secrets.json",
        "secrets.yml", "secrets.yaml", "keystore.properties"
    )
    private val DENIED_EXTENSIONS = setOf(
        "pem", "key", "p12", "pfx", "jks", "keystore", "crt", "cer", "der", "kdbx",
        "db", "sqlite", "sqlite3", "db-wal", "db-shm"
    )

    /** Why [path] is a sensitive file that is never transferred, or null. */
    fun sensitiveViolation(path: String): String? {
        val segments = path.lowercase().split('/')
        val name = segments.last()
        return when {
            segments.any { it in DENIED_DIRS } -> "مجلد إعدادات حساس"
            name == ".env" || name.startsWith(".env.") || name.endsWith(".env") -> "ملف متغيرات بيئة"
            name in DENIED_NAMES -> "ملف إعدادات قد يحوي اعتمادات"
            Regex("^id_(rsa|dsa|ecdsa|ed25519).*").matches(name) -> "مفتاح SSH"
            name.substringAfterLast('.', "") in DENIED_EXTENSIONS -> "مفتاح أو شهادة أو قاعدة بيانات"
            name.endsWith(".json") && (name.contains("credential") || name.startsWith("service-account") ||
                name.startsWith("service_account")) -> "ملف اعتمادات سحابية"
            else -> null
        }
    }

    private val SECRET_PATTERNS = listOf(
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{40,}\\b"),
        Regex("\\bsk-[A-Za-z0-9_-]{32,}\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{35}\\b"),
        Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}\\b")
    )

    /** Known secret shapes. A second line of defence, not a guarantee. */
    fun containsKnownSecret(text: String): Boolean = SECRET_PATTERNS.any { it.containsMatchIn(text) }
}
