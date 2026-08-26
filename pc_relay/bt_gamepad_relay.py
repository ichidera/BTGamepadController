#!/usr/bin/env python3
"""
PC-side relay for the BLE Gamepad Controller Android app.
=============================================================
Captures keyboard (buttons) and mouse movement (analog stick) on this Linux
machine, same as the original bt_hid_gamepad.py, but instead of talking to
BlueZ/D-Bus directly, it sends plain-text commands over a TCP socket to
Phone2's ControlSocketServer - reachable via `adb forward`.

Setup (run once per session, or add to your adb device selection):
    adb -s <PHONE2_SERIAL> forward tcp:9000 tcp:9000

Then launch the "BT Gamepad Controller" app on Phone2 (starts advertising +
its local socket server), and run this script:
    sudo python3 bt_gamepad_relay.py

(sudo/root is needed to read raw input devices via evdev, same as before.)

Protocol (newline-delimited, matches ControlSocketServer.kt):
    BTN:<button index 0-15>:<0 or 1>
    STICK:<x -127..127>:<y -127..127>
"""

import socket
import time
from evdev import InputDevice, list_devices, ecodes

# ----------------------------------------------------------------------------
# CUSTOMIZE THIS: same mapping style as the original script - edit freely.
# ----------------------------------------------------------------------------
KEY_BUTTON_MAP = {
    ecodes.KEY_W: 0,
    ecodes.KEY_A: 1,
    ecodes.KEY_S: 2,
    ecodes.KEY_D: 3,
    ecodes.KEY_E: 4,
    ecodes.KEY_C: 5,
    ecodes.KEY_LEFTSHIFT: 6,
    ecodes.KEY_LEFTCTRL: 7,
    ecodes.KEY_F: 8,
    ecodes.KEY_G: 9,
    ecodes.KEY_H: 10,
    ecodes.KEY_1: 11,
    ecodes.KEY_2: 12,
    ecodes.KEY_3: 13,
    ecodes.KEY_4: 14,
}

HOST = "127.0.0.1"   # goes through `adb forward`, never leaves this machine
PORT = 9000
MOUSE_SENSITIVITY = 6.0
STICK_DECAY = 0.80
TICK_SECONDS = 0.02


def find_device(want_keys, want_rel):
    for path in list_devices():
        dev = InputDevice(path)
        caps = dev.capabilities()
        if want_keys and ecodes.EV_KEY in caps and ecodes.KEY_A in caps[ecodes.EV_KEY]:
            return dev
        if want_rel and ecodes.EV_REL in caps:
            return dev
    return None


class Relay:
    def __init__(self):
        self.sock = None
        self.stick_x = 0.0
        self.stick_y = 0.0

    def connect(self):
        print(f"Connecting to {HOST}:{PORT} (via adb forward)...")
        self.sock = socket.create_connection((HOST, PORT))
        print("Connected to phone.")

    def send(self, line: str):
        try:
            self.sock.sendall((line + "\n").encode())
        except (BrokenPipeError, OSError) as e:
            print(f"Send failed ({e}); is the phone app still running?")

    def keyboard_loop(self):
        dev = find_device(want_keys=True, want_rel=False)
        if dev is None:
            print("No keyboard device found.")
            return
        print(f"Reading keyboard from: {dev.path} ({dev.name})")
        for event in dev.read_loop():
            if event.type != ecodes.EV_KEY:
                continue
            idx = KEY_BUTTON_MAP.get(event.code)
            if idx is None:
                continue
            if event.value == 1:
                self.send(f"BTN:{idx}:1")
            elif event.value == 0:
                self.send(f"BTN:{idx}:0")

    def mouse_and_stick_loop(self):
        dev = find_device(want_keys=False, want_rel=True)
        if dev is None:
            print("No mouse device found.")
            return
        print(f"Reading mouse from: {dev.path} ({dev.name})")

        import threading

        def read_mouse():
            for event in dev.read_loop():
                if event.type != ecodes.EV_REL:
                    continue
                if event.code == ecodes.REL_X:
                    self.stick_x += event.value * MOUSE_SENSITIVITY / 10.0
                elif event.code == ecodes.REL_Y:
                    self.stick_y += event.value * MOUSE_SENSITIVITY / 10.0

        threading.Thread(target=read_mouse, daemon=True).start()

        while True:
            self.stick_x *= STICK_DECAY
            self.stick_y *= STICK_DECAY
            if abs(self.stick_x) < 1:
                self.stick_x = 0.0
            if abs(self.stick_y) < 1:
                self.stick_y = 0.0
            x = max(-127, min(127, int(self.stick_x)))
            y = max(-127, min(127, int(self.stick_y)))
            self.send(f"STICK:{x}:{y}")
            time.sleep(TICK_SECONDS)


def main():
    relay = Relay()
    relay.connect()

    import threading
    threading.Thread(target=relay.keyboard_loop, daemon=True).start()
    relay.mouse_and_stick_loop()  # blocks forever


if __name__ == "__main__":
    main()
