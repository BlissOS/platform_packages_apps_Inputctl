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

package org.blisslabs.inputctl.services;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.InputDevice;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

import org.blisslabs.inputctl.R;
import org.blisslabs.inputctl.fragments.ManualBlacklistFragment;
import org.blisslabs.inputctl.fragments.TabletModeFragment;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper.PhysicalDeviceGroup;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class InputctlService extends Service {
    public static final String ACTION_TABLET_MODE_CHANGED = "org.blisslabs.inputctl.action.TABLET_MODE_CHANGED";
    public static final String EXTRA_IS_TABLET_MODE = "is_tablet_mode";

    private static final String TAG = "Inputctl_Service";

    private InputManager mInputManager;
    private InputDeviceManagerHelper mHelper;
    private SharedPreferences mPrefs;
    private Handler mHandler;

    private final InputManager.OnTabletModeChangedListener mTabletModeListener =
            new InputManager.OnTabletModeChangedListener() {
        @Override
        public void onTabletModeChanged(long whenNanos, boolean inTabletMode) {
            Log.d(TAG, "Detect Tablet Mode changed: " + inTabletMode);
            handleTabletModeChange(inTabletMode, /* allowToast= */ true);
        }
    };

    private final InputManager.InputDeviceListener mInputDeviceListener =
            new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int deviceId) {
            enforceBlockStateForDevice(deviceId);
        }

        @Override
        public void onInputDeviceChanged(int deviceId) {
            enforceBlockStateForDevice(deviceId);
        }

        @Override
        public void onInputDeviceRemoved(int deviceId) {
            // Nothing to do when a device is removed.
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "InputctlService is starting...");

        mHelper = new InputDeviceManagerHelper(this);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(this);
        mHandler = new Handler(Looper.getMainLooper());
        mInputManager = getSystemService(InputManager.class);

        // Trigger soft block if currently in soft mode
        applySoftBlacklist();

        // Register listeners for tablet mode changes and USB/hotplug devices
        if (mInputManager != null) {
            mInputManager.registerOnTabletModeChangedListener(mTabletModeListener, mHandler);
            mInputManager.registerInputDeviceListener(mInputDeviceListener, mHandler);
            Log.d(TAG, "Registered OnTabletModeChangedListener and InputDeviceListener.");
        }

        // Sync initial tablet mode state at boot only if currently folded into Tablet Mode.
        boolean currentTabletMode = mHelper.isCurrentlyInTabletMode();
        Log.d(TAG, "Initial Tablet Mode state at boot: " + currentTabletMode);
        if (currentTabletMode) {
            handleTabletModeChange(true, /* allowToast= */ false);
        }
    }

    private void enforceBlockStateForDevice(int deviceId) {
        InputDevice device = mHelper.getPhysicalInputDevice(deviceId);
        if (device == null) return;

        String name = device.getName();
        if (name == null || name.isEmpty()) return;

        if (isSoftModeEnabled()) {
            Set<String> softBlocked = mPrefs.getStringSet(
                    ManualBlacklistFragment.PREF_SOFT_BLACKLIST, new HashSet<>());
            if (softBlocked.contains(name)) {
                if (mHelper.isDeviceEnabled(deviceId)) {
                    mHelper.disableDevice(deviceId);
                    Log.d(TAG, "Hotplug Soft Blocked: " + name + " (id=" + deviceId + ")");
                }
                return;
            }
        }

        if (mHelper.isCurrentlyInTabletMode()) {
            Set<String> targetDevices = mPrefs.getStringSet(
                    TabletModeFragment.PREF_AUTO_DISABLE_DEVICES, new HashSet<>());
            if (targetDevices.contains(name) && mHelper.isDeviceEnabled(deviceId)) {
                mHelper.disableDevice(deviceId);
                Log.d(TAG, "Hotplug Tablet Mode disabled: " + name + " (id=" + deviceId + ")");
            }
        }
    }

    private void handleTabletModeChange(boolean isTabletMode, boolean allowToast) {
        Intent broadcastIntent = new Intent(ACTION_TABLET_MODE_CHANGED);
        broadcastIntent.setPackage(getPackageName());
        broadcastIntent.putExtra(EXTRA_IS_TABLET_MODE, isTabletMode);
        sendBroadcast(broadcastIntent, android.Manifest.permission.TABLET_MODE);

        Set<String> targetDevices = mPrefs.getStringSet(
                TabletModeFragment.PREF_AUTO_DISABLE_DEVICES, new HashSet<>());
        if (targetDevices.isEmpty()) return;

        Set<String> softBlocked = isSoftModeEnabled()
                ? mPrefs.getStringSet(ManualBlacklistFragment.PREF_SOFT_BLACKLIST, new HashSet<>())
                : new HashSet<>();
        List<PhysicalDeviceGroup> groups = mHelper.getPhysicalDeviceGroups();
        int affectedCount = 0;

        for (PhysicalDeviceGroup group : groups) {
            if (targetDevices.contains(group.name)) {
                if (isTabletMode) {
                    if (mHelper.disableDevices(group.deviceIds)) {
                        affectedCount++;
                    }
                } else {
                    if (!softBlocked.contains(group.name)) {
                        if (mHelper.enableDevices(group.deviceIds)) {
                            affectedCount++;
                        }
                    }
                }
            }
        }

        boolean showToast = allowToast && mPrefs.getBoolean("pref_tablet_mode_show_toast", true);
        if (showToast && affectedCount > 0) {
            String message = isTabletMode ?
                    getString(R.string.toast_tablet_mode_disabled, affectedCount) :
                    getString(R.string.toast_laptop_mode_enabled, affectedCount);
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        }
    }

    private void applySoftBlacklist() {
        if (!isSoftModeEnabled()) return;

        Set<String> softBlocked = mPrefs.getStringSet(
                ManualBlacklistFragment.PREF_SOFT_BLACKLIST, new HashSet<>());
        if (softBlocked.isEmpty()) return;

        Log.d(TAG, "Applying soft block for " + softBlocked.size() + " inputs...");
        List<PhysicalDeviceGroup> groups = mHelper.getPhysicalDeviceGroups();

        for (PhysicalDeviceGroup group : groups) {
            if (softBlocked.contains(group.name)) {
                mHelper.disableDevices(group.deviceIds);
                Log.d(TAG, "Soft Blocked: " + group.name);
            }
        }
    }

    private boolean isSoftModeEnabled() {
        return !"mode_hard".equals(mPrefs.getString("pref_blacklist_mode", "mode_soft"));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (mInputManager != null) {
            mInputManager.unregisterOnTabletModeChangedListener(mTabletModeListener);
            mInputManager.unregisterInputDeviceListener(mInputDeviceListener);
            Log.d(TAG, "Unregistered TabletModeListener and InputDeviceListener.");
        }
        super.onDestroy();
    }
}
