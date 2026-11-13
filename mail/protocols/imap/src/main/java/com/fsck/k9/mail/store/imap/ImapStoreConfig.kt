package com.fsck.k9.mail.store.imap

interface ImapStoreConfig {
    val logLabel: String
    fun isSubscribedFoldersOnly(): Boolean
    fun isExpungeImmediately(): Boolean
    fun clientInfo(): ImapClientInfo

    /**
     * Server ids of folders the app never lists: they are left out of [ImapStore.getFolders], so they are not
     * synced, pushed or shown, and a local copy is removed on the next folder list refresh. Empty in Thunderbird
     * and K-9 Mail; Imagina Mail puts its mail filter's hold folder here (IMAGINA.md).
     */
    fun hiddenFolderServerIds(): Set<String> = emptySet()
}
