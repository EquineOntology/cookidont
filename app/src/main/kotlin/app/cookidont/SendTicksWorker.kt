package app.cookidont

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.cookidont.data.SignedOutException
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Sends ticks, additions, corrections and deletions made offline once there is a network, even if the app is closed. */
class SendTicksWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val shopping = (applicationContext as CookidontApp).shopping
        if (!shopping.saved.value.unsent) return Result.success()
        return try {
            shopping.sync()
            Result.success()
        } catch (_: IOException) {
            // What was not sent stays in the queue either way; opening the app tries again.
            if (runAttemptCount < 10) Result.retry() else Result.failure()
        } catch (_: SignedOutException) {
            Result.failure()
        } catch (_: SerializationException) {
            Result.failure()
        }
    }

    companion object {
        private const val NAME = "send-ticks"

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<SendTicksWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(10, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            // Replacing is safe: a tick sent twice ends in the same state, and an
            // addition cut off halfway is recognised by the next sync.
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
