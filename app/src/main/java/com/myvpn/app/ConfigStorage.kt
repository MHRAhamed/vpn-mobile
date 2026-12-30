package com.myvpn.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.File
import java.io.StringReader

/**
 * Handles private storage of the imported WireGuard .conf file and per-app VPN preferences.
 *
 * Security:
 * - The imported .conf file is stored ONLY in Context.filesDir (private internal storage).
 * - Private keys and config contents are NEVER printed, logged, or stored in SharedPreferences.
 */
object ConfigStorage {

    private const val PREFS_NAME = "myvpn_prefs"
    private const val KEY_DISPLAY_NAME = "conf_display_name"
    private const val KEY_SELECTED_APPS_ONLY = "selected_apps_only"
    private const val KEY_SELECTED_PACKAGES = "selected_packages"
    private const val PRIVATE_CONF_FILENAME = "vpn.conf"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun configFile(context: Context): File =
        File(context.filesDir, PRIVATE_CONF_FILENAME)

    fun hasConfig(context: Context): Boolean {
        val file = configFile(context)
        return file.exists() && file.length() > 0L
    }

    fun getDisplayName(context: Context): String? =
        prefs(context).getString(KEY_DISPLAY_NAME, null)

    fun isSelectedAppsOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SELECTED_APPS_ONLY, false)

    fun getSelectedPackages(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SELECTED_PACKAGES, emptySet())?.toSet() ?: emptySet()

    fun saveAppSelection(context: Context, selectedAppsOnly: Boolean, packages: Set<String>) {
        prefs(context).edit()
            .putBoolean(KEY_SELECTED_APPS_ONLY, selectedAppsOnly)
            .putStringSet(KEY_SELECTED_PACKAGES, packages.toSet())
            .apply()
    }

    /**
     * Imports a WireGuard .conf file from a document picker URI into private storage.
     * Validates the config structure without logging any lines or keys.
     *
     * @return Pair(success, userFriendlyErrorMessage)
     */
    fun importFromUri(context: Context, uri: Uri): Pair<Boolean, String?> {
        val displayName = queryDisplayName(context, uri) ?: "tunnel.conf"
        if (!displayName.endsWith(".conf", ignoreCase = true)) {
            return false to "Please choose a file ending with .conf."
        }

        val rawBytes = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                // Guard against accidentally importing a huge non-config file
                val buffer = ByteArray(128 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > 256 * 1024) {
                        return false to "That file is too large to be a WireGuard config."
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: return false to "Could not open the selected file."
        } catch (_: Exception) {
            return false to "Could not read the selected file."
        }

        val text = rawBytes.toString(Charsets.UTF_8)

        // Check section headers and validate using WireGuard's official parser (no logging)
        var hasInterface = false
        var hasPeer = false
        for (line in text.lineSequence()) {
            val trimmed = line.trim().lowercase()
            if (trimmed == "[interface]") hasInterface = true
            if (trimmed == "[peer]") hasPeer = true
        }
        if (!hasInterface || !hasPeer) {
            return false to "This file is missing [Interface] or [Peer] sections."
        }

        try {
            Config.parse(BufferedReader(StringReader(text)))
        } catch (_: Exception) {
            return false to "This does not look like a valid WireGuard .conf file."
        }

        return try {
            val destination = configFile(context)
            destination.writeBytes(rawBytes)
            prefs(context).edit()
                .putString(KEY_DISPLAY_NAME, displayName)
                .apply()
            true to null
        } catch (_: Exception) {
            false to "Failed to save the config in private app storage."
        }
    }

    /**
     * Reads the private .conf file and applies per-app split tunneling in memory.
     * Throws IllegalStateException with a friendly message if invalid or missing.
     */
    fun loadEffectiveConfig(context: Context): Config {
        val file = configFile(context)
        if (!file.exists()) {
            throw IllegalStateException("Please import a .conf file first.")
        }

        val rawText = file.readText(Charsets.UTF_8)
        val selectedOnly = isSelectedAppsOnly(context)
        val selectedPackages = getSelectedPackages(context)

        val effectiveText = if (selectedOnly) {
            if (selectedPackages.isEmpty()) {
                throw IllegalStateException(
                    "No apps are selected. Tap 'Choose apps' or switch back to 'All apps'."
                )
            }
            applyIncludedApplications(rawText, selectedPackages)
        } else {
            rawText
        }

        return try {
            Config.parse(BufferedReader(StringReader(effectiveText)))
        } catch (_: Exception) {
            throw IllegalStateException("Could not parse the saved WireGuard config.")
        }
    }

    /**
     * Replaces any IncludedApplications/ExcludedApplications entries in [Interface]
     * with the user's selected package list, purely in memory.
     */
    private fun applyIncludedApplications(rawConfig: String, packages: Set<String>): String {
        val sortedPkgs = packages.sorted().joinToString(", ")
        val lines = rawConfig.replace("\r\n", "\n").split("\n")
        val result = ArrayList<String>(lines.size + 1)

        var inInterface = false
        var inserted = false

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                inInterface = trimmed.equals("[Interface]", ignoreCase = true)
                result.add(line)
                if (inInterface && !inserted) {
                    result.add("IncludedApplications = $sortedPkgs")
                    inserted = true
                }
                continue
            }

            if (inInterface) {
                val key = trimmed.substringBefore('=').trim().lowercase()
                if (key == "includedapplications" || key == "excludedapplications") {
                    continue
                }
            }

            result.add(line)
        }

        return result.joinToString("\n")
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
