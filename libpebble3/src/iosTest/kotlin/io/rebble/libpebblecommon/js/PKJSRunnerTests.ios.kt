package io.rebble.libpebblecommon.js

import androidx.room.Room
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.database.Database
import kotlin.test.Test

internal class PKJSRunnerTestsIos : PKJSRunnerTests(AppContext(), Room.inMemoryDatabaseBuilder<Database>()) {
    @Test override fun testJSExecution() = super.testJSExecution()
    @Test override fun testJSReady() = super.testJSReady()
    @Test override fun testLocalStoragePersistence() = super.testLocalStoragePersistence()
    @Test override fun testLocalStorageSandbox() = super.testLocalStorageSandbox()
    @Test override fun testLocalStorageEarlyExecution() = super.testLocalStorageEarlyExecution()
    @Test override fun testLocalStorageSharedLive() = super.testLocalStorageSharedLive()
}
