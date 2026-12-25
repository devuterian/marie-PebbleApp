package io.rebble.libpebblecommon.database

import androidx.room.util.TableInfo
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatabaseMigrationHostTest {
    @Test fun from55() = checkMigration(55)
    @Test fun fromFork56() = checkMigration(56)
    @Test fun fromUpstream56() = checkMigration(56, upstream56 = true)
    @Test fun fromUpstream57() = checkMigration(57)

    private fun SQLiteConnection.createSchema(version: Int): List<String> {
        val file = File("schema/io.rebble.libpebblecommon.database.Database/$version.json")
        val database = Json.parseToJsonElement(file.readText()).jsonObject.getValue("database").jsonObject
        return database.getValue("entities").jsonArray.map { entity ->
            val table = entity.jsonObject.getValue("tableName").jsonPrimitive.content
            for (entry in listOf(entity) + entity.jsonObject["indices"]?.jsonArray.orEmpty()) {
                execSQL(entry.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
            table
        }
    }

    private fun checkMigration(version: Int, upstream56: Boolean = false) {
        val driver = BundledSQLiteDriver()
        val expected = driver.open(":memory:").use { db ->
            db.createSchema(58).associateWith { TableInfo.read(db, it) }
        }
        driver.open(":memory:").use { db ->
            db.execSQL("PRAGMA foreign_keys = ON")
            db.createSchema(if (upstream56) 55 else version)
            if (upstream56) {
                db.execSQL("ALTER TABLE LockerEntryEntity ADD COLUMN hiddenInLauncher INTEGER NOT NULL DEFAULT 0")
            }
            db.execSQL("INSERT INTO NotificationEntity(pkg, `key`, timestamp, decision) VALUES ('pkg', 'key', 1, 'test')")
            val fork = version == 56 && !upstream56
            if (fork) db.execSQL("UPDATE NotificationEntity SET itemId='item', messageKey='message', imageAspect=42")

            db.execSQL("BEGIN IMMEDIATE")
            if (version == 55) Database_AutoMigration_55_56_Impl().migrate(db)
            if (version == 57) Database_AutoMigration_57_58_Impl().migrate(db) else MIGRATION_56_58.migrate(db)
            db.execSQL("COMMIT")

            for ((table, info) in expected) assertEquals(info, TableInfo.read(db, table), table)
            assertFalse(db.prepare("PRAGMA foreign_key_check").use { it.step() })
            val fields = if (fork) "itemId='item' AND messageKey='message' AND imageAspect=42"
                else "itemId IS NULL AND messageKey IS NULL AND imageAspect IS NULL"
            assertTrue(db.prepare("SELECT 1 FROM NotificationEntity WHERE `key`='key' AND $fields").use { it.step() })
        }
    }
}
