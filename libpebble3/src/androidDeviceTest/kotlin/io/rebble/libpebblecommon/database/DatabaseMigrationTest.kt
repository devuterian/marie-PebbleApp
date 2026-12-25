package io.rebble.libpebblecommon.database

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlin.test.Test
import kotlin.test.assertTrue

class DatabaseMigrationTest {
    @Test
    fun fork56PreservesSentNotification() = checkMigration(upstream = false)

    @Test
    fun upstream56PreservesHiddenApp() = checkMigration(upstream = true)

    private fun checkMigration(upstream: Boolean) {
        BundledSQLiteDriver().open(":memory:").use { db ->
            db.execSQL("CREATE TABLE ContactEntity(id TEXT PRIMARY KEY)")
            db.execSQL("INSERT INTO ContactEntity VALUES ('contact')")
            if (upstream) {
                db.execSQL("CREATE TABLE NotificationEntity(id INTEGER PRIMARY KEY, `key` TEXT)")
                db.execSQL("INSERT INTO NotificationEntity VALUES (1, 'key')")
                db.execSQL("CREATE TABLE LockerEntryEntity(id TEXT PRIMARY KEY, hiddenInLauncher INTEGER NOT NULL DEFAULT 0)")
                db.execSQL("INSERT INTO LockerEntryEntity VALUES ('app', 1)")
            } else {
                db.execSQL("CREATE TABLE NotificationEntity(id INTEGER PRIMARY KEY, itemId TEXT, messageKey TEXT, imageAspect INTEGER)")
                db.execSQL("INSERT INTO NotificationEntity VALUES (1, 'item', 'message', 42)")
                db.execSQL("CREATE TABLE LockerEntryEntity(id TEXT PRIMARY KEY)")
                db.execSQL("INSERT INTO LockerEntryEntity VALUES ('app')")
            }

            MIGRATION_56_58.migrate(db)

            if (upstream) {
                assertTrue(db.prepare("SELECT 1 FROM pragma_index_info('index_NotificationEntity_key') WHERE name = 'key'").use { it.step() })
            }
            val expected = if (upstream) "itemId IS NULL AND messageKey IS NULL AND imageAspect IS NULL"
                else "itemId = 'item' AND messageKey = 'message' AND imageAspect = 42"
            assertTrue(db.prepare("SELECT 1 FROM NotificationEntity WHERE id = 1 AND $expected").use { it.step() })
            val hidden = if (upstream) 1 else 0
            assertTrue(db.prepare("SELECT 1 FROM LockerEntryEntity WHERE id = 'app' AND hiddenInLauncher = $hidden").use { it.step() })
            assertTrue(db.prepare("SELECT 1 FROM ContactEntity WHERE id = 'contact' AND hasPhoneNumber = 0").use { it.step() })
        }
    }
}
