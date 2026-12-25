package io.rebble.libpebblecommon.js

import androidx.room.Room
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.database.Database
import org.junit.Test

private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

@MediumTest
internal class PKJSRunnerTestsAndroid : PKJSRunnerTests(
    AppContext(context), Room.inMemoryDatabaseBuilder<Database>(context),
) {
    @Test
    override fun testJSExecution() {
        super.testJSExecution()
    }

    @Test
    override fun testJSReady() {
        super.testJSReady()
    }

    @Test
    override fun testLocalStoragePersistence() {
        super.testLocalStoragePersistence()
    }

    @Test
    override fun testLocalStorageSandbox() {
        super.testLocalStorageSandbox()
    }

    @Test
    override fun testLocalStorageEarlyExecution() {
        super.testLocalStorageEarlyExecution()
    }

    @Test
    override fun testLocalStorageSharedLive() {
        super.testLocalStorageSharedLive()
    }
}