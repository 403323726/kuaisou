package com.meadow.tools.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Database v2. Keeps the v1 tables (banks/courseware data are preserved) and adds
 * transaction-safe imports, a file hash column and a content version used by search snapshots.
 */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "mtools.db", null, DB_VERSION) {
    companion object {
        const val DB_VERSION = 2
        @Volatile private var inst: Db? = null

        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        createBaseSchema(db, version2 = true)
        db.execSQL("INSERT OR REPLACE INTO meta(key, value) VALUES('contentVersion', '1')")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createBaseSchema(db, version2 = false)
            if (!hasColumn(db, "libraries", "fileHash")) {
                db.execSQL("ALTER TABLE libraries ADD COLUMN fileHash TEXT DEFAULT ''")
            }
            val current = readMeta(db, "contentVersion")?.toLongOrNull() ?: 1L
            db.execSQL("INSERT OR REPLACE INTO meta(key, value) VALUES('contentVersion', '$current')")
        }
    }

    private fun createBaseSchema(db: SQLiteDatabase, version2: Boolean) {
        db.execSQL("CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY, value TEXT)")
        if (version2) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS libraries(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, kind TEXT, fileName TEXT, enabled INTEGER DEFAULT 1, importedAt INTEGER, statText TEXT, fileHash TEXT DEFAULT '')"
            )
        } else {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS libraries(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, kind TEXT, fileName TEXT, enabled INTEGER DEFAULT 1, importedAt INTEGER, statText TEXT)"
            )
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS questions(id INTEGER PRIMARY KEY AUTOINCREMENT, libId INTEGER, qtype TEXT, stem TEXT, options TEXT, answer TEXT, row INTEGER)")
        db.execSQL("CREATE TABLE IF NOT EXISTS chunks(id INTEGER PRIMARY KEY AUTOINCREMENT, libId INTEGER, idx INTEGER, heading TEXT, text TEXT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_q_lib ON questions(libId)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_c_lib ON chunks(libId)")
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean {
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0 && c.getString(nameIdx) == column) return true
            }
        }
        return false
    }

    private fun readMeta(db: SQLiteDatabase, key: String): String? {
        db.rawQuery("SELECT value FROM meta WHERE key=?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    fun contentVersion(): Long {
        val db = readableDatabase
        return readMeta(db, "contentVersion")?.toLongOrNull() ?: 0L
    }

    private fun bumpVersion(db: SQLiteDatabase) {
        val next = (readMeta(db, "contentVersion")?.toLongOrNull() ?: 0L) + 1L
        db.execSQL("INSERT OR REPLACE INTO meta(key, value) VALUES('contentVersion', '$next')")
    }

    private fun newLibrary(db: SQLiteDatabase, name: String, kind: String, fileName: String, fileHash: String): Long {
        val cv = ContentValues().apply {
            put("name", name)
            put("kind", kind)
            put("fileName", fileName)
            put("enabled", 1)
            put("importedAt", System.currentTimeMillis())
            put("fileHash", fileHash)
        }
        return db.insertOrThrow("libraries", null, cv)
    }

    fun importBank(name: String, fileName: String, fileHash: String, questions: List<Question>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val libId = newLibrary(db, name, "bank", fileName, fileHash)
            for (q in questions) {
                val cv = ContentValues().apply {
                    put("libId", libId)
                    put("qtype", q.qtype)
                    put("stem", q.stem)
                    put("options", q.options.joinToString("\n") { "${it.letter}-${it.text}" })
                    put("answer", q.answerNorm.ifBlank { q.rawAnswer })
                    put("row", q.row)
                }
                db.insertOrThrow("questions", null, cv)
            }
            val types = questions.groupBy { it.qtype.ifBlank { "未知" } }.map { (k, v) -> k + "x" + v.size }.joinToString(" ")
            val stat = "共${questions.size}题；$types"
            val update = ContentValues().apply { put("statText", stat) }
            db.update("libraries", update, "id=?", arrayOf(libId.toString()))
            bumpVersion(db)
            db.setTransactionSuccessful()
            return libId
        } finally {
            db.endTransaction()
        }
    }

    fun importCourseware(name: String, fileName: String, fileHash: String, chunks: List<Chunk>): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val libId = newLibrary(db, name, "book", fileName, fileHash)
            for (ch in chunks) {
                val cv = ContentValues().apply {
                    put("libId", libId)
                    put("idx", ch.idx)
                    put("heading", ch.heading)
                    put("text", ch.text)
                }
                db.insertOrThrow("chunks", null, cv)
            }
            val stat = "共${chunks.size}段；${chunks.sumOf { it.text.length }}字"
            val update = ContentValues().apply { put("statText", stat) }
            db.update("libraries", update, "id=?", arrayOf(libId.toString()))
            bumpVersion(db)
            db.setTransactionSuccessful()
            return libId
        } finally {
            db.endTransaction()
        }
    }

    fun listLibs(kind: String?): List<Lib> {
        val out = ArrayList<Lib>()
        val selection = if (kind == null) null else "kind=?"
        val args = if (kind == null) null else arrayOf(kind)
        readableDatabase.query("libraries", null, selection, args, null, null, "importedAt DESC").use { c ->
            while (c.moveToNext()) {
                out.add(
                    Lib(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")) ?: "",
                        kind = c.getString(c.getColumnIndexOrThrow("kind")) ?: "",
                        fileName = c.getString(c.getColumnIndexOrThrow("fileName")) ?: "",
                        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
                        importedAt = c.getLong(c.getColumnIndexOrThrow("importedAt")),
                        statText = c.getString(c.getColumnIndexOrThrow("statText")) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun fileHashExists(kind: String, fileHash: String): Boolean {
        if (fileHash.isBlank()) return false
        readableDatabase.rawQuery(
            "SELECT 1 FROM libraries WHERE kind=? AND fileHash=? LIMIT 1",
            arrayOf(kind, fileHash)
        ).use { c -> return c.moveToFirst() }
    }

    fun setEnabled(id: Long, on: Boolean) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { put("enabled", if (on) 1 else 0) }
            db.update("libraries", cv, "id=?", arrayOf(id.toString()))
            bumpVersion(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteLibrary(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("questions", "libId=?", arrayOf(id.toString()))
            db.delete("chunks", "libId=?", arrayOf(id.toString()))
            db.delete("libraries", "id=?", arrayOf(id.toString()))
            bumpVersion(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadQuestions(libIds: List<Long>): List<Question> {
        if (libIds.isEmpty()) return emptyList()
        val out = ArrayList<Question>()
        val placeholders = libIds.joinToString(",") { "?" }
        val args = libIds.map { it.toString() }.toTypedArray()
        readableDatabase.query("questions", null, "libId IN ($placeholders)", args, null, null, null).use { c ->
            while (c.moveToNext()) {
                val rawOptions = c.getString(c.getColumnIndexOrThrow("options")) ?: ""
                out.add(
                    Question(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        libId = c.getLong(c.getColumnIndexOrThrow("libId")),
                        qtype = c.getString(c.getColumnIndexOrThrow("qtype")) ?: "",
                        stem = c.getString(c.getColumnIndexOrThrow("stem")) ?: "",
                        options = QParse.parseOptions(rawOptions),
                        answerNorm = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        rawAnswer = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        row = c.getInt(c.getColumnIndexOrThrow("row"))
                    )
                )
            }
        }
        return out
    }

    fun preview(libId: Long, limit: Int): List<Question> {
        val out = ArrayList<Question>()
        readableDatabase.query(
            "questions", null, "libId=?", arrayOf(libId.toString()), null, null, "row ASC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                val rawOptions = c.getString(c.getColumnIndexOrThrow("options")) ?: ""
                out.add(
                    Question(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        libId = c.getLong(c.getColumnIndexOrThrow("libId")),
                        qtype = c.getString(c.getColumnIndexOrThrow("qtype")) ?: "",
                        stem = c.getString(c.getColumnIndexOrThrow("stem")) ?: "",
                        options = QParse.parseOptions(rawOptions),
                        answerNorm = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        rawAnswer = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        row = c.getInt(c.getColumnIndexOrThrow("row"))
                    )
                )
            }
        }
        return out
    }

    fun questionsForExport(libId: Long): List<Question> {
        val out = ArrayList<Question>()
        readableDatabase.query(
            "questions", null, "libId=?", arrayOf(libId.toString()), null, null, "row ASC, id ASC"
        ).use { c ->
            while (c.moveToNext()) {
                val rawOptions = c.getString(c.getColumnIndexOrThrow("options")) ?: ""
                out.add(
                    Question(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        libId = c.getLong(c.getColumnIndexOrThrow("libId")),
                        qtype = c.getString(c.getColumnIndexOrThrow("qtype")) ?: "",
                        stem = c.getString(c.getColumnIndexOrThrow("stem")) ?: "",
                        options = QParse.parseOptions(rawOptions),
                        answerNorm = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        rawAnswer = c.getString(c.getColumnIndexOrThrow("answer")) ?: "",
                        row = c.getInt(c.getColumnIndexOrThrow("row"))
                    )
                )
            }
        }
        return out
    }

    fun loadChunks(libIds: List<Long>): List<Chunk> {
        if (libIds.isEmpty()) return emptyList()
        val out = ArrayList<Chunk>()
        val placeholders = libIds.joinToString(",") { "?" }
        val args = libIds.map { it.toString() }.toTypedArray()
        readableDatabase.query("chunks", null, "libId IN ($placeholders)", args, null, null, "libId, idx").use { c ->
            while (c.moveToNext()) {
                out.add(
                    Chunk(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        libId = c.getLong(c.getColumnIndexOrThrow("libId")),
                        idx = c.getInt(c.getColumnIndexOrThrow("idx")),
                        heading = c.getString(c.getColumnIndexOrThrow("heading")) ?: "",
                        text = c.getString(c.getColumnIndexOrThrow("text")) ?: ""
                    )
                )
            }
        }
        return out
    }
}
