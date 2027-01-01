package com.example.domain.core.security.sandbox

import java.security.MessageDigest
import java.text.Normalizer

/**
 * The rules deciding which bytes may leave the workspace for a sandbox runner
 * (contract AI-V0-SEC-SBX-02 §A2/§A3). Pure functions: the same rules guard the
 * outgoing manifest and the files a runner sends back.
 *
 * Default deny: a path is transferred only when it is an unambiguous relative
 * path, is not sensitive by name or folder, and its content holds no known
 * secret shape. The rules are matched on the raw path AND on a case-folded,
 * compatibility-normalised copy, so full-width dots, dot-less i's and other
 * confusables cannot hide a `.env` or an `id_rsa`.
 */
object SandboxTransferPolicy {

    const val MAX_FILES = 100
    const val MAX_FILE_BYTES = 1024 * 1024
    const val MAX_TOTAL_BYTES = 4 * 1024 * 1024
    private const val MAX_PATH_CHARS = 512

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256(text: String): String = sha256(text.toByteArray(Charsets.UTF_8))

    /** Digest over a sorted (path, sha256) manifest: identifies exactly one set of file contents. */
    fun manifestDigest(entries: List<Pair<String, String>>): String = sha256(
        entries.sortedBy { it.first }.joinToString("\n") { "${it.first.length}:${it.first}=${it.second}" }
    )

    /** Characters that change how a path reads without changing its bytes visibly. */
    private val INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u206F\\uFEFF]")

    /** Path separators and dot look-alikes outside ASCII. */
    private val CONFUSABLE_SEPARATORS = setOf(
        '∕' /* U+2215 */, '／' /* U+FF0F */, '⁄' /* U+2044 */, '＼' /* U+FF3C */, '﹨' /* U+FE68 */,
        '․' /* U+2024 */, '‧' /* U+2027 */, '．' /* U+FF0E */, '。' /* U+3002 */, '｡' /* U+FF61 */, '︰' /* U+FE30 */
    )

    /** Why [path] is not an unambiguous workspace-relative path, or null. */
    fun pathViolation(path: String): String? {
        if (path.isBlank() || path.length > MAX_PATH_CHARS) return "مسار فارغ أو أطول من اللازم"
        if (path.any { it.isISOControl() }) return "محارف تحكم في المسار"
        if (INVISIBLE.containsMatchIn(path)) return "محارف غير مرئية في المسار"
        if (path.any { it in CONFUSABLE_SEPARATORS }) return "فاصل مسار ملتبس"
        if (path.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(path)) return "مسار مطلق"
        if ('\\' in path) return "فاصل مسار ملتبس"
        if (path.split('/').any { it == "" || it == "." || it == ".." || it != it.trim() }) {
            return "مقاطع مسار غير مسموحة"
        }
        if (Normalizer.normalize(path, Normalizer.Form.NFC) != path) return "ترميز مسار ملتبس"
        return null
    }

    private val DENIED_DIRS = setOf(
        ".git", ".ssh", ".aws", ".gnupg", ".gpg", ".azure", ".kube", ".docker", ".gradle", ".m2", ".npm", ".yarn",
        ".config", ".cache", ".local", ".terraform", ".vagrant", ".idea", ".vscode", ".bundle", ".netrc.d",
        "secrets", ".secrets", "credentials", "certs", "certificates", "keys", "keystores", "vault", ".vault"
    )
    private val DENIED_NAMES = setOf(
        ".npmrc", ".pypirc", ".netrc", "_netrc", ".git-credentials", ".gitconfig", ".git-credentials-store",
        ".env", ".envrc", ".htpasswd", "gradle.properties", "local.properties", "keystore.properties",
        "key.properties", "signing.properties", "secrets.properties", "secrets.defaults.properties",
        "google-services.json", "googleservices.json", "googleservice-info.plist", "secrets.json", "secrets.yml",
        "secrets.yaml", "secret.json", "secret.yaml", "credentials.json", "credentials.yml", "credentials.yaml",
        "credentials", "service-account.json", "terraform.tfvars", ".pgpass", "pgpass.conf", "my.cnf", ".my.cnf",
        ".mylogin.cnf", "known_hosts", "authorized_keys", ".vault-token", ".terraformrc", ".npmrc.js",
        "wallet.dat", "id_rsa", "id_rsa.pub", "id_dsa", "id_ecdsa", "id_ed25519", "id_ed25519.pub"
    )
    private val DENIED_EXTENSIONS = setOf(
        "pem", "key", "p12", "pfx", "jks", "keystore", "crt", "cer", "der", "kdbx", "ppk", "psafe3", "gpg", "pgp",
        "asc", "asc-key", "keychain", "keychain-db", "agilekeychain", "mobileprovision", "provisionprofile",
        "p7b", "p7c", "p7s", "srl", "db", "sqlite", "sqlite3", "db-wal", "db-shm", "mdb", "accdb", "realm",
        "tfstate", "tfstate.backup", "keystore", "jks", "snk", "pemkey"
    )
    private val SSH_KEY_NAME = Regex("""^id_(rsa|dsa|ecdsa|ed25519|x509|xmss|sk)([._-][A-Za-z0-9_-]+)*$""")
    private val CREDENTIAL_NAME = Regex("""(credential|service[-_]?account|client[-_]?secret|api[-_]?key|access[-_]?key|private[-_]?key|secret)""")
    private val SENSITIVE_NAME_PREFIXES = listOf(".env", ".envrc", ".env-", ".env.")

    /** Why [path] is a sensitive file that is never transferred, or null. */
    fun sensitiveViolation(path: String): String? {
        val raw = path.lowercase()
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return sensitiveViolationFolded(raw) ?: if (folded != raw) sensitiveViolationFolded(folded) else null
    }

    private fun sensitiveViolationFolded(path: String): String? {
        val segments = path.split('/')
        val name = segments.last()
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        return when {
            segments.any { it in DENIED_DIRS } -> "مجلد إعدادات حساس"
            SENSITIVE_NAME_PREFIXES.any { name.startsWith(it) } -> "ملف متغيرات بيئة"
            name.endsWith(".env") -> "ملف متغيرات بيئة"
            name in DENIED_NAMES -> "ملف إعدادات قد يحوي اعتمادات"
            SSH_KEY_NAME.matches(name) -> "مفتاح SSH"
            ext in DENIED_EXTENSIONS -> "مفتاح أو شهادة أو قاعدة بيانات"
            ext == "json" && CREDENTIAL_NAME.containsMatchIn(base) -> "ملف اعتمادات سحابية"
            base.startsWith("service-account") || base.startsWith("service_account") -> "ملف اعتمادات سحابة"
            else -> null
        }
    }

    private val SECRET_PATTERNS = listOf(
        Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY( BLOCK)?-----"),
        Regex("-----BEGIN PGP PRIVATE KEY BLOCK-----"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\bASIA[0-9A-Z]{16}\\b"),
        Regex("\\bgh[pousr]_[A-Za-z0-9]{36,}\\b"),
        Regex("\\bgithub_pat_[A-Za-z0-9_]{40,}\\b"),
        Regex("\\bglpat-[A-Za-z0-9_-]{20,}\\b"),
        Regex("\\bsk-(ant-|proj-)?[A-Za-z0-9_-]{24,}\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{35}\\b"),
        Regex("\\bxox[baprs]-[A-Za-z0-9-]{10,}\\b"),
        Regex("\\bya29\\.[0-9A-Za-z_-]{20,}\\b"),
        Regex("\\bhf_[A-Za-z0-9]{30,}\\b"),
        Regex("\\bnpm_[A-Za-z0-9]{36}\\b"),
        Regex("\\bdop_v1_[0-9a-f]{64}\\b"),
        Regex("\\bshp(?:at|ca|ss)_[0-9a-fA-F]{32}\\b"),
        Regex("\\b(?:rk|sk)_live_[0-9a-zA-Z]{24,}\\b"),
        Regex("\\bSG\\.[A-Za-z0-9_-]{22}\\.[A-Za-z0-9_-]{43}\\b"),
        Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\b"),
        Regex("""(?i)\b(?:api[_-]?key|secret[_-]?key|client[_-]?secret|access[_-]?token|auth[_-]?token|private[_-]?key|password|passwd)\s*[:=]\s*["'][^"'\n]{8,}["']""")
    )

    /** Known secret shapes. A second line of defence, not a guarantee. */
    fun containsKnownSecret(text: String): Boolean = SECRET_PATTERNS.any { it.containsMatchIn(text) }
}
