#!/usr/bin/env python3
"""
PC-side relay for the BLE Gamepad Controller Android app -- WINDOWS VERSION.
=============================================================================
This is a Windows port of bt_gamepad_relay.py (the Linux/evdev version).

Windows has no evdev, and reading raw HID input normally requires either the
`keyboard`/`mouse` packages (which need to install a low-level hook) or the
Win32 Raw Input API. To keep this dependency-light and admin-rights-free in
the common case, this version uses `pynput` for both keyboard and mouse:

  pip install pynput

Mouse handling note:
    pynput's mouse listener reports ABSOLUTE cursor position, not raw
    relative deltas like evdev's REL_X/REL_Y. To emulate a self-centering
    analog stick (and to stop your cursor wandering off the edge of the
    screen while you "steer"), this script:
      1. Warps the cursor to the center of the primary screen on startup.
      2. On every mouse-move event, computes the delta from that center
         point, feeds it into the same spring-return stick math as the
         Linux version, then immediately re-centers the cursor.
    The net effect feels like FPS-style "mouselook": you can push the mouse
    in a direction and it behaves like a joystick, and your cursor never
    drifts away. It does mean your on-screen cursor will hop back to the
    center of the screen repeatedly while this script is running - that's
    expected, not a bug.

Setup (run once per session):
    adb -s <PHONE2_SERIAL> forward tcp:9000 tcp:9000

Then launch the "BT Gamepad Controller" app on Phone2 (starts advertising +
its local socket server), and run this script from a normal (non-admin)
Command Prompt or PowerShell:
    python bt_gamepad_relay_windows.py

Protocol (newline-delimited, matches ControlSocketServer.kt - identical to
the Linux version):
    BTN:<button index 0-15>:<0 or 1>
    STICK:<x -127..127>:<y -127..127>
"""

import socket
import threading
import time

from pynput import keyboard, mouse

# ----------------------------------------------------------------------------
# CUSTOMIZE THIS: same mapping style/indices as the Linux script - edit freely.
# Character keys are matched by lowercase char; non-character keys use the
# pynput Key enum. Keep indices identical across platforms if you want the
# same physical layout regardless of which relay script you run.
# ----------------------------------------------------------------------------
CHAR_BUTTON_MAP = {
    "w": 0,
    "a": 1,
    "s": 2,
    "d": 3,
    "e": 4,
    "c": 5,
    "f": 8,
    "g": 9,
    "h": 10,
    "1": 11,
    "2": 12,
    "3": 13,
    "4": 14,
}

SPECIAL_BUTTON_MAP = {
    keyboard.Key.shift_l: 6,
    keyboard.Key.shift: 6,   # fallback if OS doesn't distinguish l/r
    keyboard.Key.ctrl_l: 7,
    keyboard.Key.ctrl: 7,    # fallback if OS doesn't distinguish l/r
}

HOST = "127.0.0.1"   # goes through `adb forward`, never leaves this machine
PORT = 9000
MOUSE_SENSITIVITY = 6.0
STICK_DECAY = 0.80
TICK_SECONDS = 0.02
RECENTER_DEADZONE = 1  # pixels of drift to ignore per tick before recentering


class Relay:
    def __init__(self):
        self.sock = None
        self.stick_x = 0.0
        self.stick_y = 0.0

        self._mouse_ctl = mouse.Controller()
        self._center = (0, 0)
        self._lock = threading.Lock()

    def connect(self):
        print(f"Connecting to {HOST}:{PORT} (via adb forward)...")
        self.sock = socket.create_connection((HOST, PORT))
        print("Connected to phone.")

    def send(self, line: str):
        try:
            self.sock.sendall((line + "\n").encode())
        except (BrokenPipeError, OSError) as e:
            print(f"Send failed ({e}); is the phone app still running?")

    # ---------------------------------------------------------------- keys

    def _on_press(self, key):
        idx = self._lookup(key)
        if idx is not None:
            self.send(f"BTN:{idx}:1")

    def _on_release(self, key):
        idx = self._lookup(key)
        if idx is not None:
            self.send(f"BTN:{idx}:0")

    @staticmethod
    def _lookup(key):
        char = getattr(key, "char", None)
        if char is not None:
            return CHAR_BUTTON_MAP.get(char.lower())
        return SPECIAL_BUTTON_MAP.get(key)

    def keyboard_loop(self):
        print("Listening for keyboard input (global hook via pynput)...")
        with keyboard.Listener(
            on_press=self._on_press, on_release=self._on_release
        ) as listener:
            listener.join()

    # --------------------------------------------------------------- mouse

    def _screen_center(self):
        # Query display size via a throwaway Tk root to avoid extra deps;
        # falls back to a sane default if Tk isn't available.
        try:
            import tkinter as tk

            root = tk.Tk()
            root.withdraw()
            w, h = root.winfo_screenwidth(), root.winfo_screenheight()
            root.destroy()
            return w // 2, h // 2
        except Exception:
            return 960, 540

    def _on_move(self, x, y):
        with self._lock:
            cx, cy = self._center
            dx = x - cx
            dy = y - cy
            if abs(dx) > RECENTER_DEADZONE or abs(dy) > RECENTER_DEADZONE:
                self.stick_x += dx * MOUSE_SENSITIVITY / 10.0
                self.stick_y += dy * MOUSE_SENSITIVITY / 10.0
            # Recenter so the cursor never wanders off-screen and every
            # move event reports a fresh delta, mimicking evdev REL events.
            self._mouse_ctl.position = (cx, cy)

    def mouse_and_stick_loop(self):
        self._center = self._screen_center()
        self._mouse_ctl.position = self._center
        print(f"Mouse recenter point: {self._center}")
        print("Listening for mouse movement (global hook via pynput)...")

        listener = mouse.Listener(on_move=self._on_move)
        listener.start()

        while True:
            with self._lock:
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

    threading.Thread(target=relay.keyboard_loop, daemon=True).start()
    relay.mouse_and_stick_loop()  # blocks forever


if __name__ == "__main__":
    main()
