package com.mytube.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.mytube.app.data.auth.AuthRepository
import com.mytube.app.data.auth.AuthState
import com.mytube.app.data.library.ChangeListener
import com.mytube.app.data.library.LibraryRepository
import com.mytube.app.data.library.UserSession
import com.mytube.app.data.local.AccountDao
import com.mytube.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides when to sync: soon after every local change (debounced), when the app comes to
 * the foreground or goes to the background, every few hours, and right after signing in.
 * Work only runs with a network connection, so offline changes go out once back online.
 */
@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val auth: AuthRepository,
    private val library: LibraryRepository,
    private val accountDao: AccountDao,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val workManager by lazy { WorkManager.getInstance(context) }
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** True while a sync is running. */
    val isSyncing: Flow<Boolean> by lazy {
        workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME)
            .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING } }
            .distinctUntilChanged()
    }

    fun start() {
        if (!auth.isAvailable) return
        library.changeListener = ChangeListener { requestSync(delaySeconds = 5) }
        scope.launch {
            auth.state.map { (it as? AuthState.SignedIn)?.uid }.distinctUntilChanged().collect { uid ->
                if (uid != null) {
                    // Keep what was saved on this device before signing in.
                    accountDao.adopt(from = UserSession.LOCAL_OWNER, uid = uid)
                    requestSync()
                    schedulePeriodic()
                } else {
                    workManager.cancelUniqueWork(PERIODIC_NAME)
                    workManager.cancelUniqueWork(WORK_NAME)
                }
            }
        }
    }

    fun requestSync(delaySeconds: Long = 0) {
        if (auth.verifiedUid == null) return
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // REPLACE debounces bursts of changes; a sync interrupted midway is safe to rerun.
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    private fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(4, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private companion object {
        const val WORK_NAME = "library-sync"
        const val PERIODIC_NAME = "library-sync-periodic"
    }
}
