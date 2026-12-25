package io.rebble.libpebblecommon.js

import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.russhwolf.settings.MapSettings
import io.rebble.libpebblecommon.LibPebbleConfig
import io.rebble.libpebblecommon.LibPebbleStrings
import io.rebble.libpebblecommon.LibPebbleStringsFlow
import io.rebble.libpebblecommon.NotificationConfigFlow
import io.rebble.libpebblecommon.RealLibPebbleAnalytics
import io.rebble.libpebblecommon.WatchConfigFlow
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.FakeAppMessages
import io.rebble.libpebblecommon.connection.FakeLibPebble
import io.rebble.libpebblecommon.connection.LibPebble
import io.rebble.libpebblecommon.connection.TokenProvider
import io.rebble.libpebblecommon.connection.fakeWatch
import io.rebble.libpebblecommon.database.Database
import io.rebble.libpebblecommon.database.dao.FakeLockerEntryDao
import io.rebble.libpebblecommon.database.entity.LockerEntry
import io.rebble.libpebblecommon.di.pkjsPlatformModule
import io.rebble.libpebblecommon.metadata.pbw.appinfo.PbwAppInfo
import io.rebble.libpebblecommon.metadata.pbw.appinfo.Resources
import io.rebble.libpebblecommon.permissions.DataUsageRecorder
import io.rebble.libpebblecommon.permissions.FakePermissionDao
import io.rebble.libpebblecommon.permissions.NoWatches
import io.rebble.libpebblecommon.permissions.RunningApps
import io.rebble.libpebblecommon.permissions.permissions
import io.rebble.libpebblecommon.plugin.PluginClient
import io.rebble.libpebblecommon.plugin.PluginLogs
import io.rebble.libpebblecommon.plugin.PluginRegistry
import kotlin.test.AfterTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonPrimitive
import org.koin.core.parameter.parameterArrayOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module

internal abstract class PKJSRunnerTests(
    appContext: AppContext,
    builder: RoomDatabase.Builder<Database>,
) {
    private val db = builder.setDriver(BundledSQLiteDriver()).build()
    private val httpClient = createHttpClient()
    private val app = koinApplication {
        modules(pkjsPlatformModule, module {
            val config = MutableStateFlow(LibPebbleConfig())
            val running = RunningApps(NoWatches)
            single { appContext }
            single<LibPebble> { FakeLibPebble() }
            single { WatchConfigFlow(config) }
            single { NotificationConfigFlow(config) }
            single { permissions(FakePermissionDao(), running = running) }
            single { JsTokenUtil(object : TokenProvider {
                override suspend fun getDevToken(): String? = null
            }, FakeLockerEntryDao(), get(), get()) }
            single { RemoteTimelineEmulator(get(), Json, db.timelinePinDao(), db.timelineReminderDao(),
                db.timelineNotificationDao(), get(), LibPebbleStringsFlow(MutableStateFlow(LibPebbleStrings()))) }
            single { DataUsageRecorder { _, _, _, _, _ -> } }
            single { HttpInterceptorManager(emptyList(), get()) }
            single { PluginRegistry(emptySet(), MapSettings()) }
            single { PluginClient(get(), get(), running, RealLibPebbleAnalytics(), PluginLogs()) { _, _, _, _, _ -> } }
            single { httpClient }
        })
    }

    @AfterTest
    fun close() {
        app.close()
        httpClient.close()
        db.close()
    }

    companion object {
        private val APPINFO = PbwAppInfo(
            uuid = Uuid.NIL.toString(),
            shortName = "Test App",
            versionLabel = "1.0",
            resources = Resources(emptyList()),
        )

        private val LOCKERENTRY = LockerEntry(
            id = Uuid.NIL,
            version = "1.0",
            title = "Test App",
            type = "watchapp",
            developerName = "Test Developer",
            configurable = false,
            pbwVersionCode = "1",
            platforms = emptyList(),
        )
    }

    private fun writeJS(js: String): Path {
        val tempDir = Path(SystemTemporaryDirectory, "pkjs-test")
        val jsPath = Path(tempDir, "${Uuid.random()}.js")
        SystemFileSystem.createDirectories(tempDir)
        SystemFileSystem.sink(jsPath).buffered().use {
            it.writeString(js)
        }
        return jsPath
    }

    private fun makeRunner(
        js: String,
        uuid: Uuid,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Default),
        appMessages: FakeAppMessages = FakeAppMessages()
    ): JsRunner {
        val watch = fakeWatch(connected = true) as ConnectedPebbleDevice
        return app.koin.get {
            parameterArrayOf(
                CompanionAppDevice(watch.identifier, watch.watchInfo, appMessages),
                scope,
                APPINFO.copy(uuid = uuid.toString()),
                LOCKERENTRY.copy(id = uuid),
                writeJS(js),
                Channel<String>(Channel.UNLIMITED),
                Channel<String>(Channel.CONFLATED),
            )
        }
    }

    open fun testJSExecution() {
        val scope = CoroutineScope(Dispatchers.Default)
        val runner = makeRunner("", Uuid.random(), scope = scope)
        runBlocking {
            runner.start()
            runner.eval("window.test = true;")
            val result = runner.evalWithResult("window.test;")
            when (result) {
                is Boolean -> {
                    assertTrue(result)
                }
                is String -> {
                    assertEquals("true", result)
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }
        }
        assertTrue(scope.isActive)
    }

    open fun testJSReady() {
        val runner = makeRunner("""
            Pebble.addEventListener('ready', function() {
              window.readyConfirmed = true;
            });
        """.trimIndent(), Uuid.random())

        runBlocking {
            runner.start()
            // Wait a bit for the event to be processed
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)
            val result = runner.evalWithResult("window.readyConfirmed;")
            when (result) {
                is Boolean -> {
                    assertTrue(result, "ready event handler should set window.readyConfirmed to true")
                }
                is String -> {
                    assertEquals("true", result, "ready event handler should set window.readyConfirmed to true")
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }
        }
    }

    open fun testLocalStoragePersistence() {
        val js = """
            Pebble.addEventListener('ready', function() {
                localStorage.setItem('testKey', 'testValue');
                window.localStorage.testPropKey = 'testPropValue';
            });
        """.trimIndent()
        val uuid = Uuid.random()
        var runner = makeRunner(js, uuid)

        runBlocking {
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)
            runner.stop()

            runner = makeRunner("", uuid)
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)

            when (val result = runner.evalWithResult("localStorage.getItem('testKey');")) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(result)
                    assertEquals("testValue", result.jsonPrimitive.content)
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }

            when (val result = runner.evalWithResult("localStorage.testPropKey;")) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(result)
                    assertEquals("testPropValue", result.jsonPrimitive.content)
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }
        }
    }

    open fun testLocalStorageSandbox() {
        val js = """
            Pebble.addEventListener('ready', function() {
                localStorage.setItem('testKey', 'testValue');
                window.localStorage.testPropKey = 'testPropValue';
            });
        """.trimIndent()

        var runner = makeRunner(js, Uuid.random())

        runBlocking {
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)
            runner.stop()

            runner = makeRunner("", Uuid.random())
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)

            when (val result = runner.evalWithResult("localStorage.getItem('testKey');")) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(result)
                    assertEquals(JsonNull, result.jsonPrimitive)
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }
            when (val result = runner.evalWithResult("window.localStorage.testPropKey;")) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(result)
                    assertEquals(JsonNull, result.jsonPrimitive)
                }
                else -> {
                    error("Unexpected result type: ${result?.let { it::class }}")
                }
            }
        }
    }

    /**
     * Testing for reproduction of undefined behaviour from the old app where localStorage is accessible
     * before the 'ready' event is fired.
     * see MOB-2364
     */
    open fun testLocalStorageEarlyExecution() {
        val uuid = Uuid.random()
        var runner = makeRunner("""
            console.log(window.__localStorageShimmed);
            window.overrideAtScriptTime = window.__localStorageShimmed;
            localStorage.setItem('testKey', 'testValue');
        """.trimIndent(), uuid)

        runBlocking {
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)
            val resultEarlySet = runner.evalWithResult("localStorage.getItem('testKey');")
            when (resultEarlySet) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(resultEarlySet)
                    assertEquals(
                        "testValue",
                        result.jsonPrimitive.content,
                        "Early localStorage.setItem should save data to shimmed persistent storage"
                    )
                }
                else -> {
                    error("Unexpected result type: ${resultEarlySet?.let { it::class }}")
                }
            }
            val overrideAtScriptTime = runner.evalWithResult("window.overrideAtScriptTime;")
            when (overrideAtScriptTime) {
                is Boolean -> {
                    assertTrue(overrideAtScriptTime, "window.__localStorageShimmed should be true at script execution time, indicating shim is in place")
                }
                is String -> {
                    assertEquals("true", overrideAtScriptTime, "window.__localStorageShimmed should be true at script execution time, indicating shim is in place")
                }
                else -> {
                    error("Unexpected result type: ${overrideAtScriptTime?.let { it::class }}")
                }
            }

            runner.stop()

            runner = makeRunner("window.result = localStorage.getItem('testKey');", uuid)
            runner.start()
            withTimeout(1.seconds) {
                runner.readyState.first { it }
            }
            delay(5)
            val resultEarlyGet = runner.evalWithResult("window.result;")
            when (resultEarlyGet) {
                is String -> {
                    val result = Json.decodeFromString<JsonElement>(resultEarlyGet)
                    assertEquals(
                        "testValue",
                        result.jsonPrimitive.content,
                        "Early localStorage.getItem should return persisted data from shimmed persistent storage"
                    )
                }
                else -> {
                    error("Unexpected result type: ${resultEarlyGet?.let { it::class }}")
                }
            }
        }
    }

    /**
     * Another session on the same store (as the pbw's plugin is) is seen while this one runs, and
     * isn't undone when it stops.
     */
    open fun testLocalStorageSharedLive() {
        val uuid = Uuid.random()
        val app = makeRunner("", uuid)
        val other = makeRunner("", uuid)

        runBlocking {
            app.start()
            other.start()
            withTimeout(1.seconds) {
                app.readyState.first { it }
                other.readyState.first { it }
            }
            other.evalWithResult("localStorage.setItem('shared', 'fromOther');")
            assertEquals("\"fromOther\"", app.evalWithResult("localStorage.getItem('shared');"))
            assertEquals("\"fromOther\"", app.evalWithResult("localStorage.shared;"))

            app.evalWithResult("localStorage.prop = 'fromApp';")
            app.stop()
            assertEquals("\"fromOther\"", other.evalWithResult("localStorage.getItem('shared');"))
            assertEquals("\"fromApp\"", other.evalWithResult("localStorage.getItem('prop');"))
            assertEquals("2", other.evalWithResult("localStorage.length;"))
            assertEquals("\"prop,shared\"", other.evalWithResult("Object.keys(localStorage).sort().join(',');"))
            other.stop()
        }
    }

    fun testConsoleLogFromCallbacks() {

    }
}