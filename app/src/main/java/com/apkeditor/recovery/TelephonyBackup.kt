package com.apkeditor.recovery

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.apkeditor.core.Elevation
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CallRow(val number: String, val type: Int, val date: Long, val duration: Long, val name: String)
data class SmsRow(val address: String, val body: String, val date: Long, val type: Int)
data class CarveNote(val source: String, val text: String)

object TelephonyBackup {
    fun canReadCalls(context: Context) = granted(context, Manifest.permission.READ_CALL_LOG)
    fun canWriteCalls(context: Context) = granted(context, Manifest.permission.WRITE_CALL_LOG)
    fun canReadSms(context: Context) = granted(context, Manifest.permission.READ_SMS)

    fun readCalls(context: Context): List<CallRow> {
        if (!canReadCalls(context)) return emptyList()
        return try {
            val rows = ArrayList<CallRow>()
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.CACHED_NAME),
                null, null, "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                val number = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val type = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val date = cursor.getColumnIndex(CallLog.Calls.DATE)
                val duration = cursor.getColumnIndex(CallLog.Calls.DURATION)
                val name = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                while (cursor.moveToNext() && rows.size < 2000) {
                    rows += CallRow(
                        cursor.stringAt(number),
                        cursor.intAt(type),
                        cursor.longAt(date),
                        cursor.longAt(duration),
                        cursor.stringAt(name),
                    )
                }
            }
            rows
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun readSms(context: Context): List<SmsRow> {
        if (!canReadSms(context)) return emptyList()
        return try {
            val rows = ArrayList<SmsRow>()
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                null, null, "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                val address = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val body = cursor.getColumnIndex(Telephony.Sms.BODY)
                val date = cursor.getColumnIndex(Telephony.Sms.DATE)
                val type = cursor.getColumnIndex(Telephony.Sms.TYPE)
                while (cursor.moveToNext() && rows.size < 2000) {
                    rows += SmsRow(cursor.stringAt(address), cursor.stringAt(body), cursor.longAt(date), cursor.intAt(type))
                }
            }
            rows
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun export(context: Context, calls: List<CallRow>, sms: List<SmsRow>): File {
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        val file = File(dir, "telephony-${System.currentTimeMillis()}.json")
        val json = JSONObject()
            .put("calls", JSONArray().apply { calls.forEach { put(JSONObject().put("number", it.number).put("type", it.type).put("date", it.date).put("duration", it.duration).put("name", it.name)) } })
            .put("sms", JSONArray().apply { sms.forEach { put(JSONObject().put("address", it.address).put("body", it.body).put("date", it.date).put("type", it.type)) } })
        file.writeText(json.toString(2))
        File(dir, "telephony-latest.txt").writeText(readable(calls, sms))
        return file
    }

    fun restoreCalls(context: Context, file: File): Int {
        if (!canWriteCalls(context)) error("Write call log permission is not granted")
        return try {
            restoreCallsUnsafe(context, file)
        } catch (t: Throwable) {
            error(t.message ?: "Could not restore the call log")
        }
    }

    private fun restoreCallsUnsafe(context: Context, file: File): Int {
        val array = JSONObject(file.readText()).optJSONArray("calls") ?: JSONArray()
        var count = 0
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, item.optString("number"))
                put(CallLog.Calls.TYPE, item.optInt("type"))
                put(CallLog.Calls.DATE, item.optLong("date"))
                put(CallLog.Calls.DURATION, item.optLong("duration"))
                put(CallLog.Calls.CACHED_NAME, item.optString("name"))
            }
            if (context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values) != null) count++
        }
        return count
    }

    fun restoreSms(context: Context, file: File): String {
        val array = JSONObject(file.readText()).optJSONArray("sms") ?: return "No messages in this backup."
        var count = 0
        var denied = false
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, item.optString("address"))
                put(Telephony.Sms.BODY, item.optString("body"))
                put(Telephony.Sms.DATE, item.optLong("date"))
                put(Telephony.Sms.TYPE, item.optInt("type", Telephony.Sms.MESSAGE_TYPE_INBOX))
                put(Telephony.Sms.READ, 1)
            }
            val uri = runCatching { context.contentResolver.insert(Telephony.Sms.CONTENT_URI, values) }.getOrElse {
                denied = true
                null
            }
            if (uri != null) count++
        }
        return if (denied && count == 0) {
            "Android only lets the default messaging app write SMS. The backup file is intact, but these messages were not inserted."
        } else "Restored $count messages."
    }

    suspend fun carve(context: Context, elevation: Elevation): List<CarveNote> {
        if (!elevation.shizukuGranted() && !elevation.rootCached()) return emptyList()
        val dest = File(context.cacheDir, "carve").apply { mkdirs() }
        elevation.exec(
            "mkdir -p ${dest.absolutePath} && " +
                "cp /data/data/com.android.providers.telephony/databases/mmssms.db ${dest.absolutePath}/mmssms.db 2>/dev/null; " +
                "cp /data/data/com.android.providers.telephony/databases/mmssms.db-wal ${dest.absolutePath}/mmssms.db-wal 2>/dev/null; " +
                "cp /data/user/0/com.android.providers.contacts/databases/calllog.db ${dest.absolutePath}/calllog.db 2>/dev/null; " +
                "chmod 666 ${dest.absolutePath}/* 2>/dev/null; true",
        )
        val live = readSms(context).map { it.body }.toSet()
        val notes = ArrayList<CarveNote>()
        dest.listFiles().orEmpty().forEach { file ->
            if (!file.isFile || file.length() == 0L) return@forEach
            notes += stringsIn(file).filter { it !in live }.take(40).map { CarveNote(file.name, it) }
        }
        return notes
    }

    fun latestBackup(context: Context): File? =
        File(context.filesDir, "backups").listFiles().orEmpty().filter { it.extension == "json" }.maxByOrNull { it.lastModified() }

    private fun stringsIn(file: File): List<String> {
        val found = ArrayList<String>()
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            val cur = StringBuilder()
            while (found.size < 80) {
                val n = input.read(buf)
                if (n < 0) break
                for (i in 0 until n) {
                    val c = buf[i].toInt() and 0xff
                    if (c in 32..126) cur.append(c.toChar()) else {
                        if (cur.length in 16..180 && cur.any { it.isLetter() }) found += cur.toString()
                        cur.clear()
                    }
                }
            }
        }
        return found.distinct()
    }

    private fun readable(calls: List<CallRow>, sms: List<SmsRow>): String = buildString {
        appendLine("Calls ${calls.size}")
        calls.take(200).forEach { appendLine("${it.date}  ${it.number}  ${it.duration}s  ${it.name}") }
        appendLine()
        appendLine("Messages ${sms.size}")
        sms.take(200).forEach { appendLine("${it.date}  ${it.address}  ${it.body.replace('\n', ' ')}") }
    }

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

private fun android.database.Cursor.stringAt(index: Int): String =
    if (index < 0) "" else getString(index).orEmpty()

private fun android.database.Cursor.intAt(index: Int): Int =
    if (index < 0) 0 else getInt(index)

private fun android.database.Cursor.longAt(index: Int): Long =
    if (index < 0) 0L else getLong(index)
