package net.thunderbird.android.imagina

import app.k9mail.legacy.mailstore.FolderRepository
import com.fsck.k9.Preferences
import com.fsck.k9.controller.MessagingController
import net.thunderbird.core.logging.Logger

/**
 * The folder where Imagina's mail filter holds new mail until it has read it (docs/PLAN_FILTRO_CORREO.md in Imagina,
 * FM-D1): `Z Quarantine`, and `im-espera` from the pilot. Nothing may show or announce a message before the filter
 * moves it to the inbox or to spam, so the app never lists it: the IMAP store leaves these folders out
 * (`HiddenImapFolders` in [imaginaModule]), and they are never synced, pushed, notified, shown or searched.
 *
 * The names come from `IMAGINA_HOLD_FOLDERS` in `imagina/imagina.properties`, separated by commas.
 */
object ImaginaHoldFolders {
    fun parse(names: String): Set<String> = names.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
}

/** What [ImaginaHoldFolderCleanup] needs of Thunderbird's accounts and folders. */
interface ImaginaHoldFolderAccounts {
    fun accountUuids(): List<String>

    /** The local folder of the account with [serverId], or `null` when the account does not have it. */
    fun folderId(accountUuid: String, serverId: String): Long?

    /** Stops the folder from being synced, pushed, notified, shown or in the unified inbox until it is removed. */
    suspend fun disable(accountUuid: String, folderId: Long)

    /** Lists the account's folders again, which removes the local folders the server list leaves out. */
    fun refreshFolderList(accountUuid: String)
}

/**
 * An account that synced the hold folder before the app hid it (Imagina Mail up to 24.0-imagina revision 0) keeps a
 * local copy until its folder list is refreshed, which Thunderbird does at most every 30 minutes. On every start, an
 * account that still has one gets it switched off at once and its folder list refreshed, which removes it; with no
 * connection, it stays switched off until the next refresh. Accounts without it are not touched.
 */
class ImaginaHoldFolderCleanup(
    private val accounts: ImaginaHoldFolderAccounts,
    private val holdFolders: Set<String>,
    private val logger: Logger,
) {
    suspend fun removeSyncedHoldFolders() {
        for (accountUuid in accounts.accountUuids()) {
            val folderIds = holdFolders.mapNotNull { accounts.folderId(accountUuid, it) }
            if (folderIds.isEmpty()) continue

            folderIds.forEach { accounts.disable(accountUuid, it) }
            accounts.refreshFolderList(accountUuid)
            logger.info(TAG) { "Removing the mail filter's hold folder from an account" }
        }
    }

    private companion object {
        const val TAG = "ImaginaHoldFolders"
    }
}

class ThunderbirdImaginaHoldFolderAccounts(
    private val preferences: Preferences,
    private val folderRepository: FolderRepository,
    private val messagingController: MessagingController,
) : ImaginaHoldFolderAccounts {

    override fun accountUuids(): List<String> = preferences.getAccounts().map { it.uuid }

    override fun folderId(accountUuid: String, serverId: String): Long? {
        val account = preferences.getAccount(accountUuid) ?: return null
        return folderRepository.getFolderId(account.id, serverId)
    }

    override suspend fun disable(accountUuid: String, folderId: Long) {
        val account = preferences.getAccount(accountUuid) ?: return
        val details = folderRepository.getFolderDetails(account.id, folderId) ?: return

        folderRepository.updateFolderDetails(
            account.id,
            details.copy(
                isInTopGroup = false,
                isIntegrate = false,
                isSyncEnabled = false,
                isVisible = false,
                isNotificationsEnabled = false,
                isPushEnabled = false,
            ),
        )
    }

    override fun refreshFolderList(accountUuid: String) {
        val account = preferences.getAccount(accountUuid) ?: return
        messagingController.refreshFolderList(account)
    }
}
