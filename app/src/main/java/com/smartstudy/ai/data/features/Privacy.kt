package com.smartstudy.ai.data.features

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import com.smartstudy.ai.MainActivity
import com.smartstudy.ai.data.local.SmartStudyDatabase
import com.smartstudy.ai.data.prefs.AppSettings
import com.smartstudy.ai.data.security.SecureStore
import com.smartstudy.ai.work.Scheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** The student's own controls: export everything, or delete everything. */
@Singleton
class PrivacyService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SmartStudyDatabase,
    private val settings: AppSettings,
    private val secure: SecureStore,
    private val account: AccountService,
) {
    /** Writes a zip with one JSON file per table and the original uploaded files. */
    suspend fun export(target: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var rows = 0
            val sql = db.openHelper.readableDatabase
            val tables = sql.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('room_master_table','android_metadata')")
                .use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }
            context.contentResolver.openOutputStream(target)!!.use { out ->
                ZipOutputStream(out).use { zip ->
                    for (table in tables) {
                        val array = JSONArray()
                        sql.query("SELECT * FROM $table").use { c ->
                            while (c.moveToNext()) {
                                val o = JSONObject()
                                for (i in 0 until c.columnCount) {
                                    o.put(c.getColumnName(i), when (c.getType(i)) {
                                        Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                                        Cursor.FIELD_TYPE_BLOB -> JSONObject.NULL
                                        else -> c.getString(i)
                                    })
                                }
                                array.put(o); rows++
                            }
                        }
                        zip.putNextEntry(ZipEntry("data/$table.json")); zip.write(array.toString(2).toByteArray()); zip.closeEntry()
                    }
                    File(context.filesDir, "documents").listFiles()?.forEach { f ->
                        zip.putNextEntry(ZipEntry("files/${f.name}")); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                    }
                    zip.putNextEntry(ZipEntry("README.txt"))
                    zip.write("SmartStudy AI export. data/ holds every table as JSON; files/ holds your uploaded documents.\n".toByteArray())
                    zip.closeEntry()
                }
            }
            rows
        }
    }

    /**
     * Deletes the database (and its key), uploaded files, settings and tokens on this phone, plus
     * the online account if [alsoServer]. The app then restarts at onboarding.
     */
    suspend fun deleteEverything(alsoServer: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (alsoServer) account.deleteServerAccount().getOrThrow()
            Scheduler.cancelAll(context)
            db.close()
            context.deleteDatabase(SmartStudyDatabase.NAME)
            File(context.filesDir, "documents").deleteRecursively()
            context.getSharedPreferences("sync_state", Context.MODE_PRIVATE).edit().clear().commit()
            settings.clearAll()
            secure.wipe()
        }.onSuccess {
            val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(intent)
            Runtime.getRuntime().exit(0) // fresh process: nothing keeps a handle to the deleted data
        }
    }
}
