package com.btgamepad.controller

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket

/**
 * Listens on 127.0.0.1:PORT for plain-text commands relayed from the PC over
 * `adb forward tcp:PORT tcp:PORT`. One command per line:
 *
 *   BTN:<index 0-15>:<0 or 1>     button up/down
 *   STICK:<x -127..127>:<y -127..127>   absolute stick position
 *
 * Deliberately bound to loopback only - adb forward is the only way in, so this
 * is never exposed on the phone's Wi-Fi/mobile network interface.
 */
class ControlSocketServer(
    private val port: Int,
    private val gamepad: GamepadHidServer,
    private val onLog: (String) -> Unit
) : Thread() {

    @Volatile private var running = true
    private var serverSocket: ServerSocket? = null

    override fun run() {
        try {
            val socket = ServerSocket(port, 50, java.net.InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            onLog("Listening on 127.0.0.1:$port for PC input...")
            while (running) {
                val client = socket.accept()
                onLog("PC relay connected.")
                handleClient(client)
            }
        } catch (e: Exception) {
            if (running) onLog("Socket server error: ${e.message}")
        }
    }

    private fun handleClient(client: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(client.getInputStream()))
            var line: String?
            while (running) {
                line = reader.readLine() ?: break
                handleLine(line.trim())
            }
        } catch (e: Exception) {
            onLog("Client error: ${e.message}")
        } finally {
            client.close()
            onLog("PC relay disconnected.")
        }
    }

    private fun handleLine(line: String) {
        if (line.isEmpty()) return
        val parts = line.split(":")
        when (parts.getOrNull(0)) {
            "BTN" -> {
                val idx = parts.getOrNull(1)?.toIntOrNull() ?: return
                val down = parts.getOrNull(2)?.toIntOrNull() ?: return
                if (idx !in 0..15) return
                gamepad.buttonMask = if (down == 1) {
                    gamepad.buttonMask or (1 shl idx)
                } else {
                    gamepad.buttonMask and (1 shl idx).inv()
                }
                val sent = gamepad.pushReport()
                onLog("BTN $idx=$down -> notified $sent device(s)")
            }
            "STICK" -> {
                val x = parts.getOrNull(1)?.toIntOrNull() ?: return
                val y = parts.getOrNull(2)?.toIntOrNull() ?: return
                gamepad.stickX = x.coerceIn(-127, 127)
                gamepad.stickY = y.coerceIn(-127, 127)
                gamepad.pushReport()
                // Stick updates fire ~50x/sec - deliberately not logged to avoid flooding.
            }
        }
    }

    fun shutdown() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
    }
}
