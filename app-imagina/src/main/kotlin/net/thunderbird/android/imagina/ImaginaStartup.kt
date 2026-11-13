package net.thunderbird.android.imagina

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.k9mail.feature.launcher.FeatureLauncherActivity
import app.k9mail.feature.launcher.FeatureLauncherTarget
import com.fsck.k9.Preferences
import com.fsck.k9.activity.MessageHomeActivity
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.thunderbird.core.android.account.AccountRemovedListener

/**
 * What Imagina Mail starts with the app (`ThunderbirdApp.onCreate`):
 *
 * - the sync with Imagina's devices API, now and every few hours (C7.3), which also tells Imagina the
 *   Firebase token of the phone when it does not have it,
 * - the offer to «Entrar con Imagina» again when the last sync lost its sign-in,
 * - «Entrar con Imagina» in place of an inbox left without accounts (Imagina revoked the phone),
 * - the disconnection of the phone when its last Imagina account is removed,
 * - the removal of the mail filter's hold folder from an account that synced it before the app hid it.
 */
class ImaginaStartup(
    private val application: Application,
    private val store: ImaginaDeviceStore,
    private val synchronizer: ImaginaDeviceSynchronizer,
    private val scheduler: ImaginaSyncScheduler,
    private val push: ImaginaPushRegistrar,
    private val preferences: Preferences,
    private val holdFolders: ImaginaHoldFolderCleanup,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    fun start() {
        val signInWithoutAccounts = SignInWithoutAccounts(preferences)
        preferences.addAccountRemovedListener(
            AccountRemovedListener { accountId ->
                scope.launch { synchronizer.onAccountRemoved(accountId.toString()) }
                signInWithoutAccounts.onAccountRemoved()
            },
        )
        application.registerActivityLifecycleCallbacks(ReconnectOffer(store))
        application.registerActivityLifecycleCallbacks(signInWithoutAccounts)
        scope.launch { holdFolders.removeSyncedHoldFolders() }

        if (store.isConnected) {
            scheduler.schedule()
            // The sync also gives Imagina the Firebase token: a phone that had no push yet (an update of the
            // app, a token Firebase changed while the app was closed) gets it now, not in six hours
            val syncIsDue = System.currentTimeMillis() - store.lastSyncAt > MIN_SYNC_AGE_ON_START_MILLIS
            if (syncIsDue || push.needsRegistration) {
                scheduler.syncSoon()
            }
        }
    }

    /**
     * When the sync can no longer renew the sign-in (the refresh token is gone or refused) mail keeps
     * working; the next time the app opens its inbox, once per run, «Entrar con Imagina» is offered
     * to resync. «Ahora no» leaves it for the next start.
     */
    private class ReconnectOffer(private val store: ImaginaDeviceStore) : Application.ActivityLifecycleCallbacks {
        private var offered = false

        override fun onActivityResumed(activity: Activity) {
            if (!offered && activity is MessageHomeActivity && store.needsSignIn) {
                offered = true
                FeatureLauncherActivity.launch(activity, FeatureLauncherTarget.AccountSetup)
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /**
     * The sync removes the accounts of a phone Imagina revoked in the background, so the inbox that is open, or the
     * one the person comes back to, would stay empty with no way in: «Entrar con Imagina» takes its place, as when
     * the app starts without accounts (Thunderbird does the same when the last account is removed in its settings).
     */
    private class SignInWithoutAccounts(private val preferences: Preferences) : Application.ActivityLifecycleCallbacks {
        private var resumedInbox: WeakReference<MessageHomeActivity>? = null

        /** Called on the thread that removed the account. */
        fun onAccountRemoved() {
            resumedInbox?.get()?.let { inbox -> inbox.runOnUiThread { showSignInWhenNoAccounts(inbox) } }
        }

        override fun onActivityResumed(activity: Activity) {
            if (activity is MessageHomeActivity) {
                resumedInbox = WeakReference(activity)
                showSignInWhenNoAccounts(activity)
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (resumedInbox?.get() === activity) {
                resumedInbox = null
            }
        }

        private fun showSignInWhenNoAccounts(inbox: MessageHomeActivity) {
            if (!inbox.isFinishing && preferences.getAccounts().isEmpty()) {
                FeatureLauncherActivity.launch(inbox, FeatureLauncherTarget.Onboarding)
                inbox.finish()
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val MIN_SYNC_AGE_ON_START_MILLIS = 15 * 60 * 1000L
    }
}
