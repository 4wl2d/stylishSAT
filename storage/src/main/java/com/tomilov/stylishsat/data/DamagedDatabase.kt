package com.tomilov.stylishsat.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import java.io.IOException

/**
 * When SQLite reports damage, the platform deletes the database and starts an empty one. The files are moved aside first, and
 * [found] stays true until the learner has been told.
 */
class DamagedDatabase(private val directory: File) {
    private fun copies() = directory.listFiles { file -> file.isDirectory && file.name.startsWith(PREFIX) }.orEmpty().sortedBy { it.name }
    private val untold get() = File(directory, "$PREFIX.new")

    val found: Boolean get() = untold.exists()
    fun told() { untold.delete() }

    /** Keeps [database] and its journal files as the only copy; older copies go once the new one is complete. */
    fun keep(database: File, now: Long) {
        val parts = listOf("", "-wal", "-shm", "-journal").map { File(database.path + it) }.filter { it.isFile }
        if (parts.isEmpty()) return
        val earlier = copies()
        val copy = File(directory, "$PREFIX-$now")
        if (!copy.mkdirs()) throw IOException("No folder for the damaged database")
        parts.forEach { part ->
            val target = File(copy, part.name)
            // Both folders are on one volume, so moving needs no free space.
            if (!part.renameTo(target)) part.copyTo(target)
        }
        earlier.forEach { it.deleteRecursively() }
        untold.writeText("")
    }

    companion object {
        private const val PREFIX = "damaged"
        fun of(context: Context) = DamagedDatabase(context.noBackupFilesDir)

        /** The framework helper with one difference: [keep] runs before the damaged files are deleted. */
        fun keeping(context: Context, damaged: DamagedDatabase = of(context)) = SupportSQLiteOpenHelper.Factory { configuration ->
            val callback = configuration.callback
            FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration(configuration.context, configuration.name,
                object : SupportSQLiteOpenHelper.Callback(callback.version) {
                    override fun onConfigure(db: SupportSQLiteDatabase) = callback.onConfigure(db)
                    override fun onCreate(db: SupportSQLiteDatabase) = callback.onCreate(db)
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = callback.onUpgrade(db, oldVersion, newVersion)
                    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = callback.onDowngrade(db, oldVersion, newVersion)
                    override fun onOpen(db: SupportSQLiteDatabase) = callback.onOpen(db)
                    override fun onCorruption(db: SupportSQLiteDatabase) {
                        val path = db.path
                        // Closing first lets SQLite finish with its journal files before they move.
                        runCatching { if (db.isOpen) db.close() }
                        if (path != null) runCatching { damaged.keep(File(path), System.currentTimeMillis()) }
                        callback.onCorruption(db)
                    }
                }, configuration.useNoBackupDirectory, configuration.allowDataLossOnRecovery))
        }
    }
}
