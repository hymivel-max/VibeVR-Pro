package com.vibevr.pro

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.sqrt

enum class BodyPosture(val label: String) {
    STANDING("STANDING"),
    WALKING("WALKING"),
    JUMPING("JUMPING"),
    LYING_DOWN("LYING DOWN")
}

data class MotionState(
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val posture: BodyPosture = BodyPosture.STANDING,
    val stepCount: Int = 0
)

class MotionPostureTracker(
    context: Context,
    private val onUpdate: (MotionState) -> Unit
) : SensorEventListener {

    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val linAccelSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

    private val udpExec = Executors.newSingleThreadExecutor()
    private var udpSocket: DatagramSocket? = null
    private var pcAddress: InetAddress? = null
    private var pcPort: Int = 9944
    private var streamToPc = false

    private val rotMatrix = FloatArray(9)
    private val orient = FloatArray(3)
    private val quat = FloatArray(4)

    private var baseYaw: Float? = null
    private var basePitch: Float? = null
    private var yaw = 0f
    private var pitch = 0f
    private var roll = 0f

    private var gravityZ = 0f
    private var lastJumpMs = 0L
    private var lastWalkMs = 0L
    private var steps = 0
    private var lastEmitMs = 0L
    private var currentPosture = BodyPosture.STANDING

    fun start() {
        rotSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        linAccelSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        gravitySensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        stepSensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        sm.unregisterListener(this)
        stopPcStream()
    }

    fun recenter() {
        baseYaw = null
        basePitch = null
    }

    fun startPcStream(hostIp: String, port: Int = 9944) {
        stopPcStream()
        streamToPc = true
        pcPort = port
        udpExec.execute {
            try {
                udpSocket = DatagramSocket()
                pcAddress = InetAddress.getByName(hostIp)
            } catch (_: Exception) {
                streamToPc = false
            }
        }
    }

    fun stopPcStream() {
        streamToPc = false
        udpExec.execute {
            try { udpSocket?.close() } catch (_: Exception) {}
            udpSocket = null
            pcAddress = null
        }
    }

    fun sendHandToSteamVr(handId: Int, nx: Float, ny: Float, nz: Float, trigger: Float) {
        if (!streamToPc) return
        val buf = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("VHND".toByteArray())
        buf.putInt(handId)
        buf.putFloat((nx - 0.5f) * 1.2f)
        buf.putFloat((0.5f - ny) * 1.0f + 1.1f)
        buf.putFloat(-0.45f + nz * 0.5f)
        buf.putFloat(trigger)
        val data = buf.array()
        udpExec.execute {
            try {
                val addr = pcAddress ?: return@execute
                udpSocket?.send(DatagramPacket(data, data.size, addr, pcPort))
            } catch (_: Exception) {}
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orient)
                val rawYaw = Math.toDegrees(orient[0].toDouble()).toFloat()
                val rawPitch = Math.toDegrees(orient[1].toDouble()).toFloat()
                val rawRoll = Math.toDegrees(orient[2].toDouble()).toFloat()

                if (baseYaw == null) {
                    baseYaw = rawYaw
                    basePitch = rawPitch
                }
                var dy = rawYaw - (baseYaw ?: 0f)
                if (dy > 180f) dy -= 360f
                if (dy < -180f) dy += 360f

                yaw = dy
                pitch = rawPitch - (basePitch ?: 0f)
                roll = rawRoll

                if (streamToPc) {
                    SensorManager.getQuaternionFromVector(quat, event.values)
                    val heightY = when (currentPosture) {
                        BodyPosture.JUMPING -> 2.05f
                        BodyPosture.LYING_DOWN -> 0.55f
                        else -> 1.65f
                    }
                    val buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
                    buf.put("VHMD".toByteArray())
                    buf.putFloat(quat[0]); buf.putFloat(quat[1])
                    buf.putFloat(quat[2]); buf.putFloat(quat[3])
                    buf.putFloat(0f); buf.putFloat(heightY); buf.putFloat(0f)
                    val data = buf.array()
                    udpExec.execute {
                        try {
                            val addr = pcAddress ?: return@execute
                            udpSocket?.send(DatagramPacket(data, data.size, addr, pcPort))
                        } catch (_: Exception) {}
                    }
                }
            }

            Sensor.TYPE_GRAVITY -> {
                // In landscape VR headset: Z-axis gravity spikes near +/-9.8 when lying flat looking up/down
                gravityZ = event.values[2]
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val mag = sqrt(ax * ax + ay * ay + az * az)

                // Detect Jump (sharp vertical acceleration impulse > 7.5 m/s^2)
                if (mag > 7.5f && abs(ay) > 5.0f) {
                    lastJumpMs = now
                } else if (mag > 1.8f && mag <= 7.5f) {
                    // Walking cadence oscillation
                    lastWalkMs = now
                }
            }

            Sensor.TYPE_STEP_DETECTOR -> {
                steps += 1
                lastWalkMs = now
            }
        }

        currentPosture = when {
            now - lastJumpMs < 750L -> BodyPosture.JUMPING
            abs(gravityZ) > 7.6f -> BodyPosture.LYING_DOWN
            now - lastWalkMs < 1100L -> BodyPosture.WALKING
            else -> BodyPosture.STANDING
        }

        if (now - lastEmitMs >= 16L) { // ~60Hz UI updates
            lastEmitMs = now
            onUpdate(MotionState(yaw, pitch, roll, currentPosture, steps))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
