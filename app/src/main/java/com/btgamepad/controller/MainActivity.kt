package com.btgamepad.controller

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var logView: TextView
    private lateinit var gamepad: GamepadHidServer
    private var socketServer: ControlSocketServer? = null

    private val CONTROL_PORT = 9000
    private val REQUEST_CODE_PERMS = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        logView = TextView(this).apply { textSize = 13f; setPadding(24, 24, 24, 24) }
        val scroll = ScrollView(this).apply { addView(logView) }
        setContentView(scroll)

        gamepad = GamepadHidServer(this) { msg -> appendLog(msg) }

        if (hasAllPermissions()) {
            startEverything()
        } else {
            requestPermissions()
        }
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun hasAllPermissions(): Boolean =
        requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(this, requiredPermissions(), REQUEST_CODE_PERMS)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMS) {
            if (hasAllPermissions()) startEverything()
            else appendLog("Bluetooth permissions denied - cannot start.")
        }
    }

    private fun startEverything() {
        appendLog("Starting HID gamepad service...")
        gamepad.start()

        socketServer = ControlSocketServer(CONTROL_PORT, gamepad) { msg -> appendLog(msg) }
        socketServer?.start()

        appendLog("")
        appendLog("On your PC, run:")
        appendLog("  adb -s <this-phone-serial> forward tcp:$CONTROL_PORT tcp:$CONTROL_PORT")
        appendLog("then point the relay script at 127.0.0.1:$CONTROL_PORT")
    }

    private fun appendLog(msg: String) {
        runOnUiThread {
            logView.append(msg + "\n")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        socketServer?.shutdown()
        gamepad.stop()
    }
}
