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

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.preference.SwitchPreference;

import org.blisslabs.inputctl.R;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper.PhysicalDeviceGroup;
import org.blisslabs.inputctl.helpers.XmlHelper;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class ManualBlacklistFragment extends PreferenceFragmentCompat {

    private InputDeviceManagerHelper mHelper;
    private PreferenceCategory mDeviceCategory;
    private PreferenceCategory mHardBlockedCategory;
    private SharedPreferences mPrefs;
    private Handler mHandler;

    public static final String PREF_SOFT_BLACKLIST = "soft_blacklist_devices";

    private final InputManager.InputDeviceListener mInputDeviceListener =
            new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int deviceId) {
            refreshDeviceList();
        }

        @Override
        public void onInputDeviceRemoved(int deviceId) {
            refreshDeviceList();
        }

        @Override
        public void onInputDeviceChanged(int deviceId) {
            // Avoid rebuilding preferences mid-toggle when enable/disable fires.
        }
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.manual_blacklist, rootKey);

        mHelper = new InputDeviceManagerHelper(getContext());
        mPrefs = PreferenceManager.getDefaultSharedPreferences(getContext());
        mHandler = new Handler(Looper.getMainLooper());

        mDeviceCategory = findPreference("manual_blacklist_list");
        mHardBlockedCategory = findPreference("manual_blacklist_hard_blocked_list");
    }

    @Override
    public void onResume() {
        super.onResume();
        mHelper.registerInputDeviceListener(mInputDeviceListener, mHandler);
        refreshDeviceList();
    }

    @Override
    public void onPause() {
        super.onPause();
        mHelper.unregisterInputDeviceListener(mInputDeviceListener);
    }

    private void refreshDeviceList() {
        if (!isAdded() || mDeviceCategory == null || mHardBlockedCategory == null) return;

        mDeviceCategory.removeAll();
        mHardBlockedCategory.removeAll();

        String mode = mPrefs.getString("pref_blacklist_mode", "mode_soft");
        boolean isHardMode = "mode_hard".equals(mode);

        List<PhysicalDeviceGroup> groups = mHelper.getPhysicalDeviceGroups();
        Set<String> hardBlacklist = XmlHelper.getBlacklistedDevices();
        Set<String> softBlacklist = new HashSet<>(
                mPrefs.getStringSet(PREF_SOFT_BLACKLIST, new HashSet<>()));

        for (PhysicalDeviceGroup group : groups) {
            String deviceName = group.name;
            SwitchPreference devicePref = new SwitchPreference(getPreferenceManager().getContext());
            boolean isEnabled = isHardMode
                    ? !hardBlacklist.contains(deviceName)
                    : !softBlacklist.contains(deviceName);
            boolean isTabletMode = group.hasTabletModeSwitch;
            boolean isPowerButton = group.hasPowerButton;

            devicePref.setKey("device_" + deviceName);
            devicePref.setPersistent(false);
            devicePref.setTitle(deviceName);
            devicePref.setChecked(isEnabled);
            devicePref.setSummaryOff(R.string.device_status_off);

            if (isTabletMode && isPowerButton) {
                devicePref.setSummaryOn(
                    getString(R.string.device_status_on) + "\n" +
                    getString(R.string.important_sensors_warning)
                );
            } else if (isTabletMode) {
                devicePref.setSummaryOn(
                    getString(R.string.device_status_on) + "\n" +
                    getString(R.string.tablet_mode_warning)
                );
            } else if (isPowerButton) {
                devicePref.setSummaryOn(
                    getString(R.string.device_status_on) + "\n" +
                    getString(R.string.power_button_warning)
                );
            } else {
                devicePref.setSummaryOn(R.string.device_status_on);
            }

            devicePref.setOnPreferenceChangeListener((preference, newValue) -> {
                boolean turnOn = (Boolean) newValue;
                boolean isSafeguardEnabled = mPrefs.getBoolean("pref_blacklist_safeguard", true);

                if (!turnOn && (isTabletMode || isPowerButton)) {
                    CharSequence dialogTitle;
                    CharSequence dialogMsg;

                    if (isTabletMode && isPowerButton) {
                        dialogTitle = getText(R.string.important_sensors_warning_title);
                        dialogMsg = getText(R.string.important_sensors_warning_msg);
                    } else if (isTabletMode) {
                        dialogTitle = getText(R.string.tablet_mode_warning_title);
                        dialogMsg = getText(R.string.tablet_mode_warning_msg);
                    } else {
                        dialogTitle = getText(R.string.power_button_warning_title);
                        dialogMsg = getText(R.string.power_button_warning_msg);
                    }

                    new AlertDialog.Builder(getContext())
                        .setTitle(dialogTitle)
                        .setMessage(dialogMsg)
                        .setPositiveButton(R.string.yes, (dialog, which) -> {
                            if (applyBlock(group, isHardMode, hardBlacklist, softBlacklist)) {
                                ((SwitchPreference) preference).setChecked(false);
                            }
                        })
                        .setNegativeButton(R.string.no, null)
                        .show();

                    return false;
                } else if (!turnOn && isSafeguardEnabled) {
                    new AlertDialog.Builder(getContext())
                        .setTitle(R.string.generic_blacklist_warning_title)
                        .setMessage(getString(R.string.generic_blacklist_warning_msg, deviceName))
                        .setPositiveButton(R.string.yes, (dialog, which) -> {
                            if (applyBlock(group, isHardMode, hardBlacklist, softBlacklist)) {
                                ((SwitchPreference) preference).setChecked(false);
                            }
                        })
                        .setNegativeButton(R.string.no, null)
                        .show();

                    return false;
                }

                if (!turnOn) {
                    return applyBlock(group, isHardMode, hardBlacklist, softBlacklist);
                } else {
                    return applyUnblock(group, isHardMode, hardBlacklist, softBlacklist);
                }
            });

            mDeviceCategory.addPreference(devicePref);
        }

        if (isHardMode) {
            mHardBlockedCategory.setVisible(true);

            for (String blockedName : hardBlacklist) {
                boolean isAlreadyInActiveList = false;
                for (PhysicalDeviceGroup g : groups) {
                    if (g.name.equals(blockedName)) {
                        isAlreadyInActiveList = true;
                        break;
                    }
                }
                if (isAlreadyInActiveList) continue;

                Preference blockedPref = new Preference(getPreferenceManager().getContext());
                blockedPref.setKey("hard_blocked_" + blockedName);
                blockedPref.setTitle(blockedName);
                blockedPref.setSummary(getString(R.string.hard_blocked_device_summary));
                blockedPref.setIcon(android.R.drawable.ic_delete);

                blockedPref.setOnPreferenceClickListener(preference -> {
                    new AlertDialog.Builder(getContext())
                        .setTitle(getString(R.string.hard_blocked_device_restore_title))
                        .setMessage(getString(R.string.hard_blocked_device_restore_summary))
                        .setPositiveButton(getString(R.string.restore), (dialog, which) -> {
                            hardBlacklist.remove(blockedName);
                            if (XmlHelper.saveBlacklistedDevices(hardBlacklist)) {
                                mHardBlockedCategory.removePreference(preference);
                                if (mHardBlockedCategory.getPreferenceCount() == 0) {
                                    addHardBlockedEmptyPlaceholder();
                                }
                            } else {
                                hardBlacklist.add(blockedName);
                                Toast.makeText(getContext(), R.string.error_save_config,
                                        Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton(getString(R.string.no), null)
                        .show();
                    return true;
                });

                mHardBlockedCategory.addPreference(blockedPref);
            }

            if (mHardBlockedCategory.getPreferenceCount() == 0) {
                addHardBlockedEmptyPlaceholder();
            }
        } else {
            mHardBlockedCategory.setVisible(false);
        }
    }

    private void addHardBlockedEmptyPlaceholder() {
        Preference emptyPref = new Preference(getPreferenceManager().getContext());
        emptyPref.setTitle(getString(R.string.empty));
        emptyPref.setSelectable(false);
        mHardBlockedCategory.addPreference(emptyPref);
    }

    private boolean applyBlock(PhysicalDeviceGroup group, boolean isHardMode,
            Set<String> hardList, Set<String> softList) {
        if (isHardMode) {
            hardList.add(group.name);
            if (!XmlHelper.saveBlacklistedDevices(hardList)) {
                hardList.remove(group.name);
                Toast.makeText(getContext(), R.string.error_save_config, Toast.LENGTH_SHORT).show();
                return false;
            }
            return true;
        } else {
            softList.add(group.name);
            mPrefs.edit().putStringSet(PREF_SOFT_BLACKLIST, new HashSet<>(softList)).apply();
            mHelper.disableDevices(group.deviceIds);
            return true;
        }
    }

    private boolean applyUnblock(PhysicalDeviceGroup group, boolean isHardMode,
            Set<String> hardList, Set<String> softList) {
        if (isHardMode) {
            hardList.remove(group.name);
            if (!XmlHelper.saveBlacklistedDevices(hardList)) {
                hardList.add(group.name);
                Toast.makeText(getContext(), R.string.error_save_config, Toast.LENGTH_SHORT).show();
                return false;
            }
            return true;
        } else {
            // Update prefs before re-enabling so InputctlService doesn't re-block on change.
            softList.remove(group.name);
            mPrefs.edit().putStringSet(PREF_SOFT_BLACKLIST, new HashSet<>(softList)).apply();
            mHelper.enableDevices(group.deviceIds);
            return true;
        }
    }
}
