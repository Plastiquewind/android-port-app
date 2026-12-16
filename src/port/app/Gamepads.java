package port.app;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** Which input devices are controllers, for the touch pad (TouchPad hides while one is in use). */
public final class Gamepads {
    private Gamepads() {}

    /** A physical gamepad or joystick; not a virtual device, nor a fingerprint sensor that reports a joystick. */
    public static boolean controllerDevice(InputDevice device) {
        if (device == null || device.isVirtual()) return false;
        String name = device.getName() == null ? "" : device.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.contains("fingerprint") || name.startsWith("uinput-fpc") || name.startsWith("uinput-goodix")) return false;
        int sources = device.getSources();
        return (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    /** A real gamepad, not a built-in device that merely reports a gamepad or joystick source: it has A and B
     *  buttons and a stick. Such a pad hides the touch controls from the start (a handheld's built-in pad);
     *  anything less counts only once it is used. */
    public static boolean fullGamepad(InputDevice device) {
        if (!controllerDevice(device) || (device.getSources() & InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD) return false;
        boolean[] keys = device.hasKeys(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B);
        return keys.length == 2 && keys[0] && keys[1]
            && device.getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK) != null
            && device.getMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_JOYSTICK) != null;
    }

    /** The id of an attached real gamepad, or -1. */
    public static int fullGamepadId() {
        for (int id : InputDevice.getDeviceIds()) if (fullGamepad(InputDevice.getDevice(id))) return id;
        return -1;
    }
}
