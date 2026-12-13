package com.apkeditor.core

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.apkeditor.BuildConfig
import com.apkeditor.engine.Keystores
import com.apkeditor.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private val Context.store by preferencesDataStore("apkeditor-settings")

data class SettingsSnapshot(
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val fontSize: Float = 14f,
    val wordWrap: Boolean = false,
    val lineNumbers: Boolean = true,
    val updateOwner: String = BuildConfig.UPDATE_OWNER,
    val updateRepo: String = BuildConfig.UPDATE_REPO,
    val periodicUpdates: Boolean = true,
    val outputTree: String = "",
    val crashReports: Boolean = true,
    val analytics: Boolean = false,
)

class SettingsStore(private val context: Context) {
    val flow: Flow<SettingsSnapshot> = context.store.data.map { read(it) }

    suspend fun update(block: (SettingsSnapshot) -> SettingsSnapshot) {
        context.store.edit { prefs ->
            val next = block(read(prefs))
            prefs[Keys.theme] = next.theme.name
            prefs[Keys.dynamic] = next.dynamicColor
            prefs[Keys.font] = next.fontSize
            prefs[Keys.wrap] = next.wordWrap
            prefs[Keys.lines] = next.lineNumbers
            prefs[Keys.owner] = next.updateOwner
            prefs[Keys.repo] = next.updateRepo
            prefs[Keys.periodic] = next.periodicUpdates
            prefs[Keys.tree] = next.outputTree
            prefs[Keys.crash] = next.crashReports
            prefs[Keys.analytics] = next.analytics
            FirebaseSupport.writeFlags(context, next.crashReports, next.analytics)
        }
    }

    private fun read(prefs: androidx.datastore.preferences.core.Preferences) = SettingsSnapshot(
        theme = runCatching { ThemeMode.valueOf(prefs[Keys.theme] ?: ThemeMode.System.name) }.getOrDefault(ThemeMode.System),
        dynamicColor = prefs[Keys.dynamic] ?: false,
        fontSize = prefs[Keys.font] ?: 14f,
        wordWrap = prefs[Keys.wrap] ?: false,
        lineNumbers = prefs[Keys.lines] ?: true,
        updateOwner = BuildConfig.UPDATE_OWNER,
        updateRepo = BuildConfig.UPDATE_REPO,
        periodicUpdates = prefs[Keys.periodic] ?: true,
        outputTree = prefs[Keys.tree] ?: "",
        crashReports = prefs[Keys.crash] ?: true,
        analytics = prefs[Keys.analytics] ?: false,
    )

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic")
        val font = floatPreferencesKey("font")
        val wrap = booleanPreferencesKey("wrap")
        val lines = booleanPreferencesKey("lines")
        val owner = stringPreferencesKey("owner")
        val repo = stringPreferencesKey("repo")
        val periodic = booleanPreferencesKey("periodic")
        val tree = stringPreferencesKey("tree")
        val crash = booleanPreferencesKey("crash")
        val analytics = booleanPreferencesKey("analytics")
    }
}

data class ProjectRecord(
    val id: String,
    val name: String,
    val packageName: String,
    val updatedAt: Long,
) {
    fun dir(context: Context) = File(context.filesDir, "projects/$id")
}

class ProjectIndex(private val context: Context) {
    private val file = File(context.filesDir, "projects.json")

    @Synchronized
    fun list(): List<ProjectRecord> {
        if (!file.isFile) return emptyList()
        val array = JSONArray(file.readText())
        return buildList {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                add(ProjectRecord(o.getString("id"), o.optString("name"), o.optString("packageName"), o.optLong("updatedAt")))
            }
        }.sortedByDescending { it.updatedAt }
    }

    @Synchronized
    fun upsert(record: ProjectRecord) {
        val items = list().filterNot { it.id == record.id }.toMutableList()
        items.add(0, record)
        val array = JSONArray()
        items.take(40).forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("packageName", it.packageName).put("updatedAt", it.updatedAt))
        }
        file.parentFile?.mkdirs()
        file.writeText(array.toString())
    }

    @Synchronized
    fun remove(id: String) {
        val dir = File(context.filesDir, "projects/$id")
        if (dir.exists()) com.apkeditor.recovery.Trash(context).archive(dir, "Project $id")
        val array = JSONArray()
        list().filterNot { it.id == id }.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name).put("packageName", it.packageName).put("updatedAt", it.updatedAt))
        }
        file.writeText(array.toString())
    }

    fun create(name: String, packageName: String): ProjectRecord {
        val record = ProjectRecord(UUID.randomUUID().toString().take(8), name, packageName, System.currentTimeMillis())
        record.dir(context).mkdirs()
        upsert(record)
        return record
    }
}

data class ActiveKey(val file: File, val password: String, val alias: String)

class KeystoreStore(private val context: Context) {
    private val dir = File(context.filesDir, "keys").apply { mkdirs() }
    private val props = File(dir, "active.properties")

    fun describe(): String {
        if (!props.isFile) return "No key"
        val alias = props.readLines().firstOrNull { it.startsWith("alias=") }?.substringAfter("=").orEmpty()
        return if (alias.isBlank()) "No key" else "Signing key: $alias"
    }

    fun active(): ActiveKey {
        if (!props.isFile) generate("apkeditor", "apkeditor", "CN=APK Editor")
        val map = props.readLines().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
        }.toMap()
        return ActiveKey(File(map.getValue("file")), map.getValue("password"), map.getValue("alias"))
    }

    fun generate(alias: String, password: String, dn: String) {
        val file = File(dir, "$alias.p12")
        Keystores.generate(file, password, alias, dn, 25)
        save(file, password, alias)
    }

    fun importCopy(source: File, password: String, alias: String) {
        val dest = File(dir, source.name)
        source.copyTo(dest, overwrite = true)
        save(dest, password, alias)
    }

    private fun save(file: File, password: String, alias: String) {
        props.writeText("file=${file.absolutePath}\npassword=$password\nalias=$alias\n")
    }
}
