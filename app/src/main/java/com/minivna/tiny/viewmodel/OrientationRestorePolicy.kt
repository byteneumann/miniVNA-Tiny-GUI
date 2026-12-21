package com.minivna.tiny.viewmodel

enum class LandscapeSide {
    STANDARD,
    REVERSE,
}

/**
 * Pure-Kotlin state machine that remembers if the app was in landscape before screen lock,
 * restores that landscape orientation on unlock, and releases back to sensor/unspecified
 * once the user intentionally holds the device in portrait after a short grace period.
 */
class OrientationRestoreTracker {

    private var lastWasLandscape: Boolean = false
    private var lastLandscapeSide: LandscapeSide = LandscapeSide.STANDARD
    private var pendingRestoreLandscape: Boolean = false

    var holdingRestoredLandscape: Boolean = false
        private set

    private var restoredAtMs: Long = 0L
    private var portraitHoldStartMs: Long? = null

    fun onInteractiveOrientation(isLandscape: Boolean, isReverseLandscape: Boolean) {
        if (holdingRestoredLandscape) {
            if (isLandscape) {
                lastWasLandscape = true
                lastLandscapeSide = if (isReverseLandscape) LandscapeSide.REVERSE else LandscapeSide.STANDARD
            }
            return
        }
        lastWasLandscape = isLandscape
        if (isLandscape) {
            lastLandscapeSide = if (isReverseLandscape) LandscapeSide.REVERSE else LandscapeSide.STANDARD
        }
    }

    fun onScreenLocked() {
        if (lastWasLandscape) {
            pendingRestoreLandscape = true
        }
    }

    fun onUnlocked(nowMs: Long): LandscapeSide? {
        if (!pendingRestoreLandscape) return null
        pendingRestoreLandscape = false
        holdingRestoredLandscape = true
        restoredAtMs = nowMs
        portraitHoldStartMs = null
        return lastLandscapeSide
    }

    fun isPastGracePeriod(nowMs: Long): Boolean =
        holdingRestoredLandscape && (nowMs - restoredAtMs) >= RESTORE_GRACE_MS

    /**
     * Returns `true` when sustained portrait tilt after the unlock grace period means the
     * caller should release the orientation lock back to `SCREEN_ORIENTATION_UNSPECIFIED`.
     */
    fun onSensorAngle(angleDeg: Int, nowMs: Long): Boolean {
        if (!holdingRestoredLandscape) return false
        if ((nowMs - restoredAtMs) < RESTORE_GRACE_MS) {
            portraitHoldStartMs = null
            return false
        }
        if (angleDeg == -1 || isLandscapeSensorAngle(angleDeg)) {
            portraitHoldStartMs = null
            return false
        }
        if (isPortraitSensorAngle(angleDeg)) {
            val start = portraitHoldStartMs
            if (start == null) {
                portraitHoldStartMs = nowMs
            } else if ((nowMs - start) >= PORTRAIT_HOLD_TO_RELEASE_MS) {
                holdingRestoredLandscape = false
                portraitHoldStartMs = null
                lastWasLandscape = false
                return true
            }
        }
        return false
    }

    companion object {
        const val RESTORE_GRACE_MS = 1_500L
        const val PORTRAIT_HOLD_TO_RELEASE_MS = 450L
        const val PORTRAIT_ANGLE_TOLERANCE_DEG = 30

        fun isPortraitSensorAngle(angleDeg: Int): Boolean =
            angleDeg in 0..359 &&
                (angleDeg <= PORTRAIT_ANGLE_TOLERANCE_DEG || angleDeg >= 360 - PORTRAIT_ANGLE_TOLERANCE_DEG)

        fun isLandscapeSensorAngle(angleDeg: Int): Boolean =
            angleDeg in 60..120 || angleDeg in 240..300
    }
}
