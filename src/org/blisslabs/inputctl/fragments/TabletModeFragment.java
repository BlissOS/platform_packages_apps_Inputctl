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

package org.blisslabs.inputctl.fragments;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.preference.SwitchPreference;

import org.blisslabs.inputctl.R;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper.PhysicalDeviceGroup;
import org.blisslabs.inputctl.services.InputctlService;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TabletModeFragment extends PreferenceFragmentCompat {

    private InputDeviceManagerHelper mHelper;
    private PreferenceCategory mDeviceCategory;
    private SharedPreferences mPrefs;
    private Handler mHandler;

    public static final String PREF_AUTO_DISABLE_DEVICES = "auto_disable_devices";

    // Receive tablet mode transitions from InputctlService
    private final BroadcastReceiver mTabletModeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (InputctlService.ACTION_TABLET_MODE_CHANGED.equals(intent.getAction())) {
                boolean isTabletMode = intent.getBooleanExtra(
                        InputctlService.EXTRA_IS_TABLET_MODE, false);

                Preference statusPref = findPreference("pref_tablet_status");
                if (statusPref != null) {
                    statusPref.setSummary(isTabletMode
                            ? getString(R.string.tablet_mode_folded)
                            : getString(R.string.laptop_mode_open));
                }
            }
        }
    };

    private final InputManager.InputDeviceListener mInputDeviceListener =
            new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int deviceId) {
            updateStatusUI();
            loadDeviceList();
        }

        @Override
        public void onInputDeviceRemoved(int deviceId) {
            updateStatusUI();
            loadDeviceList();
        }

        @Override
        public void onInputDeviceChanged(int deviceId) {
            // Avoid rebuilding preferences mid-toggle when enable/disable fires.
        }
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.tablet_mode, rootKey);

        mHelper = new InputDeviceManagerHelper(getContext());
        mPrefs = PreferenceManager.getDefaultSharedPreferences(getContext());
        mHandler = new Handler(Looper.getMainLooper());
        mDeviceCategory = findPreference("tablet_mode_disable_list");
    }

    @Override
    public void onResume() {
        super.onResume();

        IntentFilter filter = new IntentFilter(InputctlService.ACTION_TABLET_MODE_CHANGED);
        getContext().registerReceiver(
                mTabletModeReceiver, filter, android.Manifest.permission.TABLET_MODE, null);
        mHelper.registerInputDeviceListener(mInputDeviceListener, mHandler);
        updateStatusUI();
        loadDeviceList();
    }

    @Override
    public void onPause() {
        super.onPause();
        getContext().unregisterReceiver(mTabletModeReceiver);
        mHelper.unregisterInputDeviceListener(mInputDeviceListener);
    }

    private void updateStatusUI() {
        if (!isAdded()) return;
        Preference statusPref = findPreference("pref_tablet_status");
        if (statusPref != null) {
            int state = mHelper.getTabletModeState();
            if (state == InputManager.SWITCH_STATE_ON) {
                statusPref.setSummary(R.string.tablet_mode_folded);
            } else if (state == InputManager.SWITCH_STATE_OFF) {
                statusPref.setSummary(R.string.laptop_mode_open);
            } else {
                statusPref.setSummary(R.string.tablet_mode_not_detected);
            }
        }
    }

    private void loadDeviceList() {
        if (!isAdded() || mDeviceCategory == null) return;
        mDeviceCategory.removeAll();

        List<PhysicalDeviceGroup> groups = mHelper.getPhysicalDeviceGroups();
        Set<String> autoDisableSet = new HashSet<>(
                mPrefs.getStringSet(PREF_AUTO_DISABLE_DEVICES, new HashSet<>()));

        for (PhysicalDeviceGroup group : groups) {
            String deviceName = group.name;
            SwitchPreference devicePref = new SwitchPreference(getPreferenceManager().getContext());
            devicePref.setKey("auto_" + deviceName);
            devicePref.setPersistent(false);
            devicePref.setTitle(deviceName);

            if (group.hasTabletModeSwitch) {
                devicePref.setEnabled(false);
                devicePref.setSummary(getString(R.string.tablet_mode_input_blocked));
            } else {
                devicePref.setChecked(autoDisableSet.contains(deviceName));

                devicePref.setOnPreferenceChangeListener((preference, newValue) -> {
                    boolean isChecked = (Boolean) newValue;
                    Set<String> currentSet = new HashSet<>(
                            mPrefs.getStringSet(PREF_AUTO_DISABLE_DEVICES, new HashSet<>()));

                    if (isChecked) {
                        currentSet.add(deviceName);
                    } else {
                        currentSet.remove(deviceName);
                    }

                    mPrefs.edit().putStringSet(PREF_AUTO_DISABLE_DEVICES, currentSet).apply();

                    // Apply immediately if the device is currently folded into Tablet Mode.
                    if (mHelper.isCurrentlyInTabletMode()) {
                        if (isChecked) {
                            mHelper.disableDevices(group.deviceIds);
                        } else {
                            boolean isSoftMode = !"mode_hard".equals(
                                    mPrefs.getString("pref_blacklist_mode", "mode_soft"));
                            Set<String> softBlocked = isSoftMode
                                    ? mPrefs.getStringSet(
                                            ManualBlacklistFragment.PREF_SOFT_BLACKLIST,
                                            new HashSet<>())
                                    : new HashSet<>();
                            if (!softBlocked.contains(deviceName)) {
                                mHelper.enableDevices(group.deviceIds);
                            }
                        }
                    }
                    return true;
                });
            }

            mDeviceCategory.addPreference(devicePref);
        }
    }
}
