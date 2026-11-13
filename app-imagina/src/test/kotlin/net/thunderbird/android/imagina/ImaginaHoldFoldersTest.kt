package net.thunderbird.android.imagina

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import java.util.Properties
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import net.thunderbird.core.logging.testing.TestLogger

/**
 * The mail filter's hold folder never shows nor announces a message (docs/PLAN_FILTRO_CORREO.md in Imagina, FM-D1):
 * the IMAP store leaves it out of the folder list, and a copy an older version synced is removed on start.
 */
class ImaginaHoldFoldersTest {
    private val accounts = FakeHoldFolderAccounts()
    private val testSubject = ImaginaHoldFolderCleanup(
        accounts = accounts,
        holdFolders = setOf("Z Quarantine", "im-espera"),
        logger = TestLogger(),
    )

    @Test
    fun `the hold folders are the ones Imagina's server uses`() {
        val properties = Properties().apply {
            ImaginaProjectFiles.root("imagina/imagina.properties").inputStream().use { load(it) }
        }

        val names = ImaginaHoldFolders.parse(properties.getProperty("IMAGINA_HOLD_FOLDERS"))

        assertThat(names).isEqualTo(setOf("Z Quarantine", "im-espera"))
    }

    @Test
    fun `names are split by commas, trimmed and never empty`() {
        val names = ImaginaHoldFolders.parse(" Z Quarantine , im-espera,, ")

        assertThat(names).isEqualTo(setOf("Z Quarantine", "im-espera"))
    }

    @Test
    fun `an account that synced the hold folder gets it switched off and its folder list refreshed`() = runTest {
        accounts.folders["a"] = mutableMapOf("INBOX" to 1L, "Z Quarantine" to 2L, "im-espera" to 3L, "Work" to 4L)

        testSubject.removeSyncedHoldFolders()

        assertThat(accounts.disabled).containsExactly("a" to 2L, "a" to 3L)
        assertThat(accounts.refreshed).containsExactly("a")
    }

    @Test
    fun `accounts without the hold folder are not touched`() = runTest {
        accounts.folders["a"] = mutableMapOf("INBOX" to 1L, "Work" to 4L)
        accounts.folders["b"] = mutableMapOf("INBOX" to 5L, "Z Quarantine" to 6L)

        testSubject.removeSyncedHoldFolders()

        assertThat(accounts.disabled).containsExactly("b" to 6L)
        assertThat(accounts.refreshed).containsExactly("b")
    }

    @Test
    fun `nothing happens when no account has it`() = runTest {
        accounts.folders["a"] = mutableMapOf("INBOX" to 1L, "z quarantine" to 2L, "Folder/Z Quarantine" to 3L)

        testSubject.removeSyncedHoldFolders()

        assertThat(accounts.disabled).isEmpty()
        assertThat(accounts.refreshed).isEmpty()
    }

    @Test
    fun `Imagina Mail gives the IMAP backend the hold folders to hide`() {
        val module = ImaginaProjectFiles
            .module("src/main/kotlin/net/thunderbird/android/imagina/ImaginaModule.kt")
            .readText()
        val startup = ImaginaProjectFiles
            .module("src/main/kotlin/net/thunderbird/android/imagina/ImaginaStartup.kt")
            .readText()

        assertThat(module).contains(
            "single(named(\"HiddenImapFolders\")) { ImaginaHoldFolders.parse(BuildConfig.IMAGINA_HOLD_FOLDERS) }",
        )
        assertThat(startup).contains("holdFolders.removeSyncedHoldFolders()")
    }

    @Test
    fun `Thunderbird's IMAP store leaves out the folders the backend factory is given`() {
        val koin = ImaginaProjectFiles.root("legacy/common/src/main/java/com/fsck/k9/backends/KoinModule.kt").readText()
        val factory = ImaginaProjectFiles
            .root("legacy/common/src/main/java/com/fsck/k9/backends/ImapBackendFactory.kt")
            .readText()
        val store = ImaginaProjectFiles
            .root("mail/protocols/imap/src/main/java/com/fsck/k9/mail/store/imap/RealImapStore.kt")
            .readText()

        assertThat(koin).contains("getOrNull(named(\"HiddenImapFolders\"))")
        assertThat(koin).contains("hiddenFolderServerIds = hiddenImapFolders()")
        assertThat(factory).contains("override fun hiddenFolderServerIds() = hiddenFolderServerIds")
        assertThat(store).contains("withoutHiddenFolders(listedFolders)")
    }
}

private class FakeHoldFolderAccounts : ImaginaHoldFolderAccounts {
    val folders = linkedMapOf<String, MutableMap<String, Long>>()
    val disabled = mutableListOf<Pair<String, Long>>()
    val refreshed = mutableListOf<String>()

    override fun accountUuids(): List<String> = folders.keys.toList()

    override fun folderId(accountUuid: String, serverId: String): Long? = folders[accountUuid]?.get(serverId)

    override suspend fun disable(accountUuid: String, folderId: Long) {
        disabled += accountUuid to folderId
    }

    override fun refreshFolderList(accountUuid: String) {
        refreshed += accountUuid
    }
}
