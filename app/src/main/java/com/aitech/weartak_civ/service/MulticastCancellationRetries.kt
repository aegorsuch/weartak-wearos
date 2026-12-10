package com.aitech.weartak_civ.service

import com.aitech.weartak_civ.cot.CotOutboundMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class MulticastCancellationRetries(
    private val scope: CoroutineScope,
    private val alertMutex: Mutex,
    private val send: suspend (CotOutboundMessage) -> Boolean,
) {
    private data class Pending(val activationId: String, val job: Job)
    private val jobs = mutableMapOf<String, Pending>()

    fun schedule(uid: String, activationId: String, message: CotOutboundMessage) {
        synchronized(jobs) {
            val previous = jobs[uid]
            if (previous?.activationId == activationId) return
            previous?.job?.cancel()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    for (waitMillis in listOf(1_000L, 2_000L)) {
                        delay(waitMillis)
                        val keepTrying = alertMutex.withLock {
                            currentCoroutineContext().ensureActive()
                            send(message)
                        }
                        if (!keepTrying) break
                    }
                } finally {
                    val current = currentCoroutineContext()[Job]
                    synchronized(jobs) {
                        if (jobs[uid]?.job === current) jobs.remove(uid)
                    }
                }
            }
            jobs[uid] = Pending(activationId, job)
            job.start()
        }
    }

    fun invalidate(uid: String) {
        synchronized(jobs) { jobs.remove(uid)?.job?.cancel() }
    }
}
