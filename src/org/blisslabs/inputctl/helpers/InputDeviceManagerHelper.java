/*
 * Copyright (C) 2026 BlissLabs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.blisslabs.inputctl.helpers;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InputDeviceManagerHelper {
    private static final String TAG = "Inputctl_Helper";
    private static final int SW_TABLET_MODE = 1;

    private final InputManager mInputManager;

    public static class PhysicalDeviceGroup {
        public final String name;
        public final List<Integer> deviceIds = new ArrayList<>();
        public boolean hasTabletModeSwitch;
        public boolean hasPowerButton;
        public boolean isKeyboard;

        public PhysicalDeviceGroup(String name) {
            this.name = name;
        }
    }

    public InputDeviceManagerHelper(Context context) {
        mInputManager = context.getSystemService(InputManager.class);
    }

    /**
     * Get a list of all physical input devices (ignore virtual devices).
     */
    public List<InputDevice> getPhysicalInputDevices() {
        List<InputDevice> devices = new ArrayList<>();
        if (mInputManager == null) return devices;

        int[] ids = mInputManager.getInputDeviceIds();
        for (int id : ids) {
            InputDevice device = mInputManager.getInputDevice(id);
            if (device != null && !device.isVirtual()) {
                devices.add(device);
            }
        }
        return devices;
    }

    /**
     * Group physical input devices by device name so multi-interface USB/HID
     * hardware sharing the same EVIOCGNAME is represented once in the UI and
     * toggled atomically across all matching device IDs.
     */
    public List<PhysicalDeviceGroup> getPhysicalDeviceGroups() {
        Map<String, PhysicalDeviceGroup> groups = new LinkedHashMap<>();
        for (InputDevice device : getPhysicalInputDevices()) {
            String name = device.getName();
            if (name == null || name.isEmpty()) continue;

            PhysicalDeviceGroup group = groups.get(name);
            if (group == null) {
                group = new PhysicalDeviceGroup(name);
                groups.put(name, group);
            }
            int id = device.getId();
            group.deviceIds.add(id);
            if (hasTabletModeSwitch(id)) {
                group.hasTabletModeSwitch = true;
            }
            if (hasPowerButton(id)) {
                group.hasPowerButton = true;
            }
            if (device.supportsSource(InputDevice.SOURCE_KEYBOARD)) {
                group.isKeyboard = true;
            }
        }
        return new ArrayList<>(groups.values());
    }

    public InputDevice getPhysicalInputDevice(int deviceId) {
        if (mInputManager == null) return null;
        InputDevice device = mInputManager.getInputDevice(deviceId);
        return (device != null && !device.isVirtual()) ? device : null;
    }

    /**
     * Disable the device immediately (Requires DISABLE_INPUT_DEVICE).
     */
    public void disableDevice(int deviceId) {
        if (mInputManager == null) return;
        try {
            Log.d(TAG, "Disabling device ID: " + deviceId);
            mInputManager.disableInputDevice(deviceId);
        } catch (SecurityException e) {
            Log.e(TAG, "Error! DISABLE_INPUT_DEVICE is not granted yet !", e);
        }
    }

    /**
     * Reactivate the device (Requires DISABLE_INPUT_DEVICE).
     */
    public void enableDevice(int deviceId) {
        if (mInputManager == null) return;
        try {
            Log.d(TAG, "Enabling device ID: " + deviceId);
            mInputManager.enableInputDevice(deviceId);
        } catch (SecurityException e) {
            Log.e(TAG, "Error! DISABLE_INPUT_DEVICE is not granted yet !", e);
        }
    }

    /**
     * Disable all specified device IDs that are currently enabled.
     *
     * @return true if at least one device changed state.
     */
    public boolean disableDevices(List<Integer> deviceIds) {
        boolean changed = false;
        for (int id : deviceIds) {
            if (isDeviceEnabled(id)) {
                disableDevice(id);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Enable all specified device IDs that are currently disabled.
     *
     * @return true if at least one device changed state.
     */
    public boolean enableDevices(List<Integer> deviceIds) {
        boolean changed = false;
        for (int id : deviceIds) {
            if (!isDeviceEnabled(id)) {
                enableDevice(id);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Check if this device is currently enabled by the system.
     */
    public boolean isDeviceEnabled(int deviceId) {
        if (mInputManager == null) return true;
        try {
            return mInputManager.isInputDeviceEnabled(deviceId);
        } catch (Exception e) {
            Log.e(TAG, "Error! Can't get device state !", e);
            return true;
        }
    }

    /**
     * Check if the device has a Tablet Mode recognition switch.
     */
    public boolean hasTabletModeSwitch(int deviceId) {
        if (mInputManager == null) return false;
        try {
            int state = mInputManager.getSwitchState(
                    deviceId, InputDevice.SOURCE_ANY, SW_TABLET_MODE);
            return state != -1; // -1 means KEY_STATE_UNKNOWN / SWITCH_STATE_UNKNOWN
        } catch (SecurityException e) {
            Log.e(TAG, "Error! TABLET_MODE is not granted yet !", e);
            return false;
        }
    }

    /**
     * Check if the device has a Power Button.
     */
    public boolean hasPowerButton(int deviceId) {
        if (mInputManager == null) return false;
        InputDevice device = mInputManager.getInputDevice(deviceId);
        if (device != null) {
            boolean[] hasKeys = device.hasKeys(new int[]{KeyEvent.KEYCODE_POWER});
            return hasKeys != null && hasKeys.length > 0 && hasKeys[0];
        }
        return false;
    }

    /**
     * Return raw tablet mode switch state: SWITCH_STATE_ON (1),
     * SWITCH_STATE_OFF (0), or SWITCH_STATE_UNKNOWN (-1).
     */
    public int getTabletModeState() {
        if (mInputManager == null) return InputManager.SWITCH_STATE_UNKNOWN;
        try {
            return mInputManager.isInTabletMode();
        } catch (SecurityException e) {
            Log.e(TAG, "Error! TABLET_MODE is not granted yet !", e);
            return InputManager.SWITCH_STATE_UNKNOWN;
        }
    }

    /**
     * Check if the device is currently folded into Tablet mode.
     */
    public boolean isCurrentlyInTabletMode() {
        return getTabletModeState() == InputManager.SWITCH_STATE_ON;
    }

    public void registerInputDeviceListener(
            InputManager.InputDeviceListener listener, Handler handler) {
        if (mInputManager != null) {
            mInputManager.registerInputDeviceListener(listener, handler);
        }
    }

    public void unregisterInputDeviceListener(InputManager.InputDeviceListener listener) {
        if (mInputManager != null) {
            mInputManager.unregisterInputDeviceListener(listener);
        }
    }
}
