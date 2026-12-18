package com.aitech.weartak_civ.service

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.aitech.weartak_civ.Utils
import com.aitech.weartak_civ.data.DataRepository
import com.aitech.weartak_civ.data.DataRepository.PassivityStatus
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PassivityMonitor(
    context: Context,
    private val repo: DataRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val vibrate: () -> Unit = {
        Utils.vibrateWatch(vibDurationMs = 200L, numberOfVibes = 5, timeBtwnVibesMs = 120L)
    },
) {
    private data class Gates(val enabled: Boolean, val physio: Boolean, val alerts: Boolean)

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val detector = PassivityDetector()
    private val alertMutex = Mutex()
    private var gates = Gates(false, false, false)
    private var configuration: Job? = null
    private var watchdog: Job? = null
    private var closed = false
    private var registered = false
    private var registrationMs = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private var renewLockAt = 0L
    private var alertUid: String? = null
    private var emergencyQueued = false
    private var appliedLevel = PassivityDetector.Level.NONE
    private var waitingForDispatcher = false
    private var preRegistrationSamples = 0L
    private var lastStatusLogAt: Long? = null

    private fun wanted() = !closed && gates.enabled && gates.physio && gates.alerts &&
        repo.latestDeviceWornObservation.value == true

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!registered || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            if (!wanted()) {
                updateTracking()
                return
            }
            val timestamp = event.timestamp / 1_000_000L
            if (timestamp < registrationMs) {
                preRegistrationSamples++
                return
            }
            val before = detector.level
            if (event.values.size < 3) {
                detector.resetInput()
                Log.w(TAG, "Incomplete passivity motion sample; inactivity interval reset")
            } else {
                detector.sample(timestamp, now(), event.values[0], event.values[1], event.values[2])
            }
            publishStatus()
            if (before != detector.level) reconcile()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        check(configuration == null && !closed)
        configuration = scope.launch {
            combine(repo.getEnablePassivityAlert, repo.getEnablePhysiologicalServices,
                repo.getEnablePhysiologicalAlerts, repo.latestDeviceWornObservation, repo.getPassivityTimeouts
            ) { enabled, physio, alerts, _, timeouts -> Gates(enabled, physio, alerts) to timeouts }
                .collect { (next, timeouts) ->
                    detector.setTimeouts(timeouts.warningMinutes, timeouts.alertMinutes)
                    gates = next
                    updateTracking()
                }
        }
        watchdog = scope.launch {
            while (isActive) {
                delay(if (registered || emergencyQueued) 1_000 else 5_000)
                if (registered) {
                    if (!wanted()) updateTracking()
                    else {
                        detector.expire(now())
                        wakeLock?.let { lock ->
                            if (now() >= renewLockAt) {
                                lock.acquire(LOCK_TIMEOUT_MS)
                                renewLockAt = now() + LOCK_TIMEOUT_MS / 2
                            }
                        }
                        publishStatus()
                    }
                }
                if (waitingForDispatcher || detector.level != appliedLevel) reconcile()
            }
        }
    }

    private fun updateTracking() {
        detector.setTracking(wanted(), repo.latestDeviceWornObservation.value)
        if (!wanted()) stopSampling()
        else if (!registered) {
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
                ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sensor == null) {
                Log.e(TAG, "Passivity accelerometer unavailable; monitoring not armed")
                repo.setPassivityStatus(PassivityStatus.SENSOR_UNAVAILABLE)
                return
            }
            registrationMs = now()
            try {
                registered = DiagnosticResources.acquire(DiagnosticResource.PASSIVITY_MOTION, listener,
                    periodUs = 100_000, successful = { it }
                ) {
                    sensors.registerListener(listener, sensor, 100_000, 1_000_000, Handler(Looper.getMainLooper()))
                }
                if (registered && !sensor.isWakeUpSensor) {
                    wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WearTAK:Passivity").apply {
                        setReferenceCounted(false)
                        DiagnosticResources.acquire(DiagnosticResource.PASSIVITY_CPU, this) { acquire(LOCK_TIMEOUT_MS) }
                    }
                    renewLockAt = now() + LOCK_TIMEOUT_MS / 2
                }
            } catch (error: SecurityException) {
                stopSampling()
                Log.e(TAG, "Passivity sensor or wake-lock permission denied", error)
            }
            if (!registered) {
                detector.setTracking(false, null)
                Log.e(TAG, "Passivity sensor registration failed; monitoring not armed")
            }
        }
        publishStatus()
        reconcile()
    }

    private fun publishStatus() {
        val status = when {
            !gates.enabled -> PassivityStatus.OFF
            closed || !gates.physio || !gates.alerts -> PassivityStatus.MONITORING_PAUSED
            repo.latestDeviceWornObservation.value != true -> PassivityStatus.OFF_BODY
            !registered -> PassivityStatus.SENSOR_UNAVAILABLE
            waitingForDispatcher -> PassivityStatus.WAITING_DISPATCH
            !detector.hasFreshSamples(now()) -> PassivityStatus.WAITING_SENSOR
            detector.level == PassivityDetector.Level.ALERT -> PassivityStatus.ALERT
            detector.level == PassivityDetector.Level.WARNING -> PassivityStatus.WARNING
            else -> PassivityStatus.MONITORING
        }
        repo.setPassivityStatus(status)
        val nowMs = now()
        val previousLog = lastStatusLogAt
        if (previousLog == null ||
            (gates.enabled && nowMs - previousLog >= 30_000L)
        ) {
            Log.i(TAG, "Passivity state=$status pre_registration=$preRegistrationSamples " +
                detector.diagnosticState(nowMs))
            lastStatusLogAt = nowMs
        }
    }

    private fun reconcile() {
        scope.launch { alertMutex.withLock { synchronizeAlerts() } }
    }

    private suspend fun synchronizeAlerts() {
        val desired = if (wanted() && registered) detector.level else PassivityDetector.Level.NONE
        if (emergencyQueued && desired != PassivityDetector.Level.ALERT) {
            val uid = requireNotNull(alertUid)
            repo.changePhysioAndAutoGenAlertToClearAndEnqueueStatusUid(uid, true)
            if (!dispatcherReady()) return
            repo.clearPhysioAndAutoGenAlertRequestUid(uid)
            Log.i(TAG, "Passivity emergency cancellation requested uid=$uid")
            emergencyQueued = false
            alertUid = null
            appliedLevel = PassivityDetector.Level.NONE
        }
        when (desired) {
            PassivityDetector.Level.NONE -> {
                alertUid?.let { repo.removePhysioAndAutoGenAlertByUid(it) }
                alertUid = null
                appliedLevel = desired
                waitingForDispatcher = false
            }
            PassivityDetector.Level.WARNING -> if (appliedLevel != desired) {
                val uid = UUID.randomUUID().toString()
                alertUid = uid
                repo.appendPhysioAndAutoGenAlert(DataRepository.CustomEmergencyAlert(
                    uuid = uid, alertState = DataRepository.AlertState.ALERT,
                    category = CATEGORY, description = "No movement detected for 1 minute",
                    priority = 2, sendSms = false, timeMillis = System.currentTimeMillis(),
                    enqueuedToBeSent = false,
                ))
                appliedLevel = desired
                vibrate()
                Log.i(TAG, "Passivity local warning activated uid=$uid")
            }
            PassivityDetector.Level.ALERT -> if (!emergencyQueued) {
                if (!dispatcherReady()) return
                val uid = alertUid ?: UUID.randomUUID().toString()
                alertUid = uid
                repo.removePhysioAndAutoGenAlertByUid(uid)
                repo.addPhysioAndAutoGenAlertRequest(
                    uid, CATEGORY, "No movement detected for 3 minutes", 1, false, System.currentTimeMillis()
                )
                emergencyQueued = true
                appliedLevel = desired
                vibrate()
                Log.i(TAG, "Passivity emergency requested through normal alert service uid=$uid")
            }
        }
        publishStatus()
    }

    private fun dispatcherReady(): Boolean {
        if (repo.isPhysioAlertDispatchReady) {
            waitingForDispatcher = false
            return true
        }
        if (!waitingForDispatcher) Log.w(TAG, "Passivity alert service unavailable; retaining pending transition")
        waitingForDispatcher = true
        publishStatus()
        return false
    }

    private fun stopSampling() {
        if (registered) {
            registered = false
            DiagnosticResources.release(DiagnosticResource.PASSIVITY_MOTION, listener) {
                sensors.unregisterListener(listener)
            }
        }
        wakeLock?.let { lock ->
            if (lock.isHeld) DiagnosticResources.release(DiagnosticResource.PASSIVITY_CPU, lock) { lock.release() }
            else DiagnosticResources.end(DiagnosticResource.PASSIVITY_CPU, lock, expired = true)
        }
        wakeLock = null
    }

    fun close() {
        if (closed) return
        closed = true
        configuration?.cancel()
        watchdog?.cancel()
        stopSampling()
        detector.setTracking(false, null)
        scope.launch {
            try {
                alertMutex.withLock { synchronizeAlerts() }
                if (emergencyQueued) Log.e(TAG, "Passivity stopped before alert service accepted cancellation uid=$alertUid")
                publishStatus()
            } finally { scope.cancel() }
        }
    }

    companion object {
        const val CATEGORY = "CAT_PASSIVITY"
        private const val TAG = "WearTAK-Passivity"
        private const val LOCK_TIMEOUT_MS = 600_000L
    }
}
