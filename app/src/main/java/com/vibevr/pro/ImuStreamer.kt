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

/**
 * Ultra-lightweight Game Rotation Vector UDP streamer for PCVR / SteamVR mode.
 * Only active when connected to PC so the phone stays completely cool.
 */
class ImuStreamer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val executor = Executors.newSingleThreadExecutor()
    private var socket: DatagramSocket? = null
    private var targetAddress: InetAddress? = null
    private var targetPort: Int = 9944
    private val quat = FloatArray(4)
    private var running = false

    fun start(hostIp: String, port: Int = 9944) {
        stop()
        running = true
        targetPort = port
        executor.execute {
            try {
                socket = DatagramSocket()
                targetAddress = InetAddress.getByName(hostIp)
            } catch (_: Exception) {
                running = false
            }
        }
        rotSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        running = false
        sensorManager.unregisterListener(this)
        executor.execute {
            try {
                socket?.close()
            } catch (_: Exception) {}
            socket = null
            targetAddress = null
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running) return
        SensorManager.getQuaternionFromVector(quat, event.values)
        val buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("VHMD".toByteArray())
        buf.putFloat(quat[0])
        buf.putFloat(quat[1])
        buf.putFloat(quat[2])
        buf.putFloat(quat[3])
        buf.putFloat(0f)
        buf.putFloat(1.65f)
        buf.putFloat(0f)
        val data = buf.array()

        executor.execute {
            try {
                val addr = targetAddress ?: return@execute
                socket?.send(DatagramPacket(data, data.size, addr, targetPort))
            } catch (_: Exception) {}
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
