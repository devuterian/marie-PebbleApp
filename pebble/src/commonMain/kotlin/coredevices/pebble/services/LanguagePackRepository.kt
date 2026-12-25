package coredevices.pebble.services

import localization.localized

import androidx.compose.ui.text.intl.Locale
import co.touchlab.kermit.Logger
import com.russhwolf.settings.Settings
import coredevices.pebble.firmware.isCoreDevice
import coredevices.util.sha256
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import io.rebble.libpebblecommon.connection.AppContext
import io.rebble.libpebblecommon.connection.ConnectedPebbleDevice
import io.rebble.libpebblecommon.connection.PebbleDevice
import io.rebble.libpebblecommon.connection.PebbleIdentifier
import io.rebble.libpebblecommon.connection.endpointmanager.FirmwareUpdater.FirmwareUpdateStatus
import io.rebble.libpebblecommon.connection.endpointmanager.InstalledLanguagePack
import io.rebble.libpebblecommon.locker.getLockerPBWCacheDirectory
import io.rebble.libpebblecommon.metadata.WatchHardwarePlatform
import io.rebble.libpebblecommon.packets.MAX_LANGUAGE_PACKS
import io.rebble.libpebblecommon.packets.ProtocolCapsFlag
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.langpack_group_community
import coreapp.pebble.generated.resources.langpack_group_font_packs
import coreapp.pebble.generated.resources.langpack_group_translations
import org.jetbrains.compose.resources.StringResource

class LanguagePackRepository(
    private val json: Json,
    private val httpClient: HttpClient,
    private val settings: Settings,
    private val appContext: AppContext,
) {
    private val logger = Logger.withTag("LanguagePackRepository")

    private val manifestJson = Json(json) { ignoreUnknownKeys = true }
    private val _manifest = MutableStateFlow<LanguageManifest?>(null)
    /** Null until [init] has loaded a persisted manifest, or one has been fetched. */
    internal val manifest: StateFlow<LanguageManifest?> = _manifest.asStateFlow()
    private val publishedPacks get() = manifest.value?.languages.orEmpty()
    private val legacyPacks get() = manifest.value?.legacyLanguages.orEmpty().map { it.asLanguagePack() }

    /** Loads the persisted manifest, fetching one if none has been persisted yet. */
    suspend fun init() {
        val persisted = withContext(Dispatchers.IO) {
            settings.getStringOrNull(MANIFEST_CACHE_KEY)?.let {
                runCatching { decodeLanguageManifest(manifestJson, it) }.getOrNull()
            }
        }
        _manifest.compareAndSet(null, persisted)
        if (manifest.value == null) syncManifest()
    }

    /** Returns false if the manifest couldn't be fetched; the persisted one is kept. */
    suspend fun syncManifest(): Boolean = withContext(Dispatchers.IO) {
        try {
            val text = withTimeoutOrNull(10.seconds) {
                downloadBytes(LANGUAGE_MANIFEST_URL, 1_048_576).decodeToString()
            }
            if (text == null) {
                logger.w { "Timed out fetching language manifest" }
                return@withContext false
            }
            val fetched = decodeLanguageManifest(manifestJson, text)
            settings.putString(MANIFEST_CACHE_KEY, text)
            _manifest.value = fetched
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Failed to fetch language manifest" }
            false
        }
    }

    internal fun languagePacksForWatch(manifest: LanguageManifest, watch: ConnectedPebbleDevice) =
        selectLanguagePacks(manifest.legacyLanguages.map { it.asLanguagePack() }, manifest.languages,
            watch.watchInfo.platform, Locale.current.toLanguageTag())

    private val autoUpdateLock = Mutex()
    private val autoUpdateAttempts = mutableSetOf<String>()

    /** Checks each watch once per connection. */
    suspend fun autoUpdate(watches: Flow<List<PebbleDevice>>): Unit = coroutineScope {
        val jobs = mutableMapOf<PebbleIdentifier, Job>()
        watches.collect { devices ->
            val connected = devices.filterIsInstance<ConnectedPebbleDevice>().associateBy { it.identifier }
            (jobs.keys - connected.keys).forEach { jobs.remove(it)?.cancel() }
            connected.values.filter { it.identifier !in jobs }.forEach { watch ->
                jobs[watch.identifier] = launch {
                    // Lets a firmware update start first: they can't share PutBytes.
                    delay(3.minutes)
                    val current = watches.first().firstOrNull { it.identifier == watch.identifier }
                    if (current is ConnectedPebbleDevice) autoUpdate(current)
                }
            }
        }
    }

    private suspend fun autoUpdate(watch: ConnectedPebbleDevice) {
        if (watch.firmwareUpdateState !is FirmwareUpdateStatus.NotInProgress) return
        val manifest = manifest.filterNotNull().first()
        val available = languagePacksForWatch(manifest, watch)
        // Once per pack per process, so a version mismatch between manifest and pack can't reinstall on every connection.
        fun updateFor(locale: String, version: Int) = languagePackUpdate(available, locale, version)
            ?.takeIf { autoUpdateAttempts.add("${watch.identifier.asString}:${it.id}") }
        try {
            autoUpdateLock.withLock {
                if (ProtocolCapsFlag.SupportsMultipleLanguagePacks !in watch.watchInfo.capabilities) {
                    val installed = watch.installedLanguagePack ?: return
                    val update = updateFor(installed.isoLocal, installed.version) ?: return
                    logger.i { "Auto-updating ${installed.isoLocal} v${installed.version} to v${update.version}" }
                    install(watch, update, activate = true)
                    return
                }
                var installed = watch.listLanguagePacks()
                for (pack in installed.filter { it.hasTranslation }) {
                    if (installed.size >= MAX_LANGUAGE_PACKS) return
                    val update = updateFor(pack.locale, pack.version) ?: continue
                    logger.i { "Auto-updating ${pack.locale} v${pack.version} to v${update.version}" }
                    val transfer = install(watch, update, activate = pack.isActive) ?: return
                    withTimeoutOrNull(5.minutes) { transfer.join() } ?: return
                    if (transfer.isCancelled) return
                    val after = watch.listLanguagePacks()
                    val added = after.singleOrNull { candidate -> installed.none { it.slot == candidate.slot } } ?: return
                    if (!added.readable || !added.hasTranslation) return
                    if (!update.matchesReplacement(added.locale, added.version, added.isActive, pack.isActive)) return
                    val old = after.singleOrNull {
                        it.slot == pack.slot && it.locale == pack.locale && it.version == pack.version && !it.isActive
                    } ?: return
                    if (!watch.removeLanguagePack(old)) return
                    installed = after - old
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Language pack auto-update failed" }
        }
    }

    suspend fun install(watch: ConnectedPebbleDevice, pack: LanguagePack, activate: Boolean): Job? = withContext(Dispatchers.IO) {
        val bytes = withTimeout(30.seconds) { downloadBytes(pack.file, pack.size) }
        pack.verify(bytes)
        val directory = getLockerPBWCacheDirectory(appContext)
        SystemFileSystem.createDirectories(directory)
        startLanguagePackTransfer(Path(directory, languagePackFileName())) { path ->
            SystemFileSystem.sink(path).buffered().use { it.write(bytes) }
            watch.installLanguagePack(path, pack.displayName(), activate)
        }
    }

    private suspend fun downloadBytes(url: String, maxSize: Long): ByteArray =
        httpClient.prepareGet(url).execute { response ->
            check(response.status.isSuccess()) { "Language download failed" }
            val bytes = response.bodyAsChannel().readRemaining(maxSize + 1).readByteArray()
            require(bytes.size.toLong() <= maxSize) { "Language download exceeds expected size" }
            bytes
        }

    /**
     * Friendly display name for a language pack read back from the watch, which only reports the
     * raw ISO locale + version.
     */
    fun displayNameForInstalled(installed: InstalledLanguagePack): String {
        // The watch reports no source identifier, so never infer update status from its version.
        val locale = canonicalLocale(installed.isoLocal)
        val legacy = legacyPacks.filter { canonicalLocale(it.isoLocal) == locale }
        val pack = publishedPacks.firstOrNull { canonicalLocale(it.locale) == locale }?.asLanguagePack()
            ?: legacy.firstOrNull { it.version == installed.version }
            ?: legacy.firstOrNull()
        return pack?.let { "${it.localName} (${it.name}) v${installed.version}" }
            ?: "${installed.isoLocal} (v${installed.version})"
    }
}

internal fun languagePackFileName(): String = "language-${Uuid.random()}.pbl"

internal suspend fun startLanguagePackTransfer(path: Path, start: suspend (Path) -> Job?): Job? {
    var transfer: Job? = null
    try {
        transfer = start(path)
        return transfer
    } finally {
        val cleanup = {
            runCatching { SystemFileSystem.delete(path, mustExist = false) }
                .onFailure { Logger.w(it) { "Could not delete temporary language pack" } }
        }
        if (transfer == null) cleanup() else transfer.invokeOnCompletion { cleanup() }
    }
}

internal fun LanguagePack.matchesReplacement(locale: String, version: Int, active: Boolean, wasActive: Boolean): Boolean =
    canonicalLocale(isoLocal) == canonicalLocale(locale) && this.version == version && active == wasActive

/** Only to a published pack, which replaces any legacy pack even with a lower version. */
internal fun languagePackUpdate(available: List<LanguagePack>, locale: String, version: Int): LanguagePack? =
    available.firstOrNull { canonicalLocale(it.isoLocal) == canonicalLocale(locale) }
        ?.takeIf { it.published != null && it.version != version }

internal fun WatchHardwarePlatform.languagePackPlatform(): WatchHardwarePlatform = when {
    isCoreDevice() -> WatchHardwarePlatform.PEBBLE_SILK
    else -> this
}

data class LanguagePack(
    val isoLocal: String,
    val file: String,
    val hardware: String?,
    val localName: String,
    val name: String,
    val version: Int,
    val id: String,
    val sha256: String,
    val size: Long,
    val published: PublishedLanguagePack? = null,
) {
    internal fun verify(bytes: ByteArray) {
        require(bytes.size.toLong() == size && sha256(bytes).toHexString() == sha256) {
            localized("Language pack verification failed. Please try again.", "언어팩을 확인할 수 없어요. 다시 시도하세요.")
        }
    }
}

fun LanguagePack.description(): String = when {
    isEnglishFontPack(isoLocal) -> "English with additional fonts"
    published != null -> published.completionLabel()
    else -> "From the Rebble archive"
}

enum class LanguagePackGroup(val title: StringResource) {
    Translations(Res.string.langpack_group_translations),
    FontPacks(Res.string.langpack_group_font_packs),
    Community(Res.string.langpack_group_community),
}

/** Built-in English makes the archived en_US pack redundant. */
internal fun groupLanguagePacks(packs: List<LanguagePack>): List<Pair<LanguagePackGroup, List<LanguagePack>>> {
    val grouped = packs.filter { canonicalLocale(it.isoLocal) != "en_us" }.groupBy {
        when {
            isEnglishFontPack(it.isoLocal) -> LanguagePackGroup.FontPacks
            it.published != null -> LanguagePackGroup.Translations
            else -> LanguagePackGroup.Community
        }
    }
    return LanguagePackGroup.entries.mapNotNull { group -> grouped[group]?.let { group to it } }
}

fun LanguagePack.canContribute() = published != null && !isEnglishFontPack(isoLocal)

fun LanguagePack.displayName() = published?.let {
    "$localName ($name) · ${it.updatedAt.take(10)}"
} ?: "$localName ($name) v$version"
