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
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;

import org.blisslabs.inputctl.R;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper;
import org.blisslabs.inputctl.helpers.InputDeviceManagerHelper.PhysicalDeviceGroup;
import org.blisslabs.inputctl.helpers.KbdConfigHelper;
import org.blisslabs.inputctl.helpers.KbdConfigHelper.KbdActionConfig;
import org.blisslabs.inputctl.helpers.KbdConfigHelper.KbdDeviceConfig;

import java.util.ArrayList;
import java.util.List;

public class KbdSensorConfigFragment extends PreferenceFragmentCompat {

    private InputDeviceManagerHelper mInputHelper;
    private PreferenceCategory mAddDeviceCategory;
    private PreferenceCategory mDeviceListCategory;
    private List<KbdDeviceConfig> mConfigs;
    private Handler mHandler;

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
            // Avoid rebuilding preferences on unrelated device state changes.
        }
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.kbd_sensor_config, rootKey);

        mInputHelper = new InputDeviceManagerHelper(getContext());
        mHandler = new Handler(Looper.getMainLooper());
        mAddDeviceCategory = findPreference("kbd_sensor_add_device");
        mDeviceListCategory = findPreference("kbd_sensor_device_list");

        mConfigs = KbdConfigHelper.loadConfig();

        getParentFragmentManager().setFragmentResultListener(
                KeyCaptureDialogFragment.REQUEST_KEY, this, (requestKey, result) -> {
                    String deviceName = result.getString(KeyCaptureDialogFragment.EXTRA_DEVICE_NAME);
                    String rotId = result.getString(KeyCaptureDialogFragment.EXTRA_ROT_ID);
                    if (deviceName == null || rotId == null) return;

                    KbdDeviceConfig config = findDeviceConfig(deviceName);
                    KbdActionConfig action = getActionForRot(config, rotId);
                    if (config == null || action == null) return;

                    int oldKey = action.key;
                    int oldMod1 = action.mod1;
                    int oldMod2 = action.mod2;

                    if (result.getBoolean(KeyCaptureDialogFragment.RESULT_CLEARED, false)) {
                        action.key = -1;
                        action.mod1 = -1;
                        action.mod2 = -1;
                    } else {
                        KbdActionConfig newAction = new KbdActionConfig();
                        newAction.key = result.getInt(KeyCaptureDialogFragment.EXTRA_KEY, -1);
                        newAction.mod1 = result.getInt(KeyCaptureDialogFragment.EXTRA_MOD1, -1);
                        newAction.mod2 = result.getInt(KeyCaptureDialogFragment.EXTRA_MOD2, -1);

                        if (newAction.key <= 0) return;

                        if (isDuplicateAction(newAction, config, rotId)) {
                            new AlertDialog.Builder(getContext())
                                .setTitle(R.string.kbd_sensor_config_capture_title)
                                .setMessage(R.string.kbd_sensor_config_duplicate_shortcut)
                                .setPositiveButton(R.string.yes, null)
                                .show();
                            return;
                        }

                        action.key = newAction.key;
                        action.mod1 = newAction.mod1;
                        action.mod2 = newAction.mod2;
                    }

                    if (!KbdConfigHelper.saveConfig(mConfigs)) {
                        action.key = oldKey;
                        action.mod1 = oldMod1;
                        action.mod2 = oldMod2;
                        Toast.makeText(getContext(), R.string.error_save_config,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }

                    Preference rotPref = findPreference(rotId + "_" + config.name);
                    if (rotPref != null) {
                        rotPref.setSummary(formatAction(action));
                    }
                });
    }

    @Override
    public void onResume() {
        super.onResume();
        mInputHelper.registerInputDeviceListener(mInputDeviceListener, mHandler);
        mConfigs = KbdConfigHelper.loadConfig();
        refreshDeviceList();
    }

    @Override
    public void onPause() {
        super.onPause();
        mInputHelper.unregisterInputDeviceListener(mInputDeviceListener);
    }

    private KbdDeviceConfig findDeviceConfig(String deviceName) {
        if (mConfigs == null) return null;
        for (KbdDeviceConfig cfg : mConfigs) {
            if (deviceName.equals(cfg.name)) return cfg;
        }
        return null;
    }

    private KbdActionConfig getActionForRot(KbdDeviceConfig config, String rotId) {
        if (config == null || rotId == null) return null;
        switch (rotId) {
            case "rot0": return config.rot0;
            case "rot90": return config.rot90;
            case "rot180": return config.rot180;
            case "rot270": return config.rot270;
            default: return null;
        }
    }

    private void refreshDeviceList() {
        if (!isAdded() || mAddDeviceCategory == null || mDeviceListCategory == null) return;

        mAddDeviceCategory.removeAll();
        mDeviceListCategory.removeAll();

        // --- Build the "Add Device" picker (keyboard/hotkey-capable devices only) ---
        List<PhysicalDeviceGroup> deviceGroups = mInputHelper.getPhysicalDeviceGroups();
        List<String> configuredNames = new ArrayList<>();
        for (KbdDeviceConfig cfg : mConfigs) {
            configuredNames.add(cfg.name);
        }

        for (PhysicalDeviceGroup group : deviceGroups) {
            if (!group.isKeyboard) continue;

            String deviceName = group.name;
            Preference addPref = new Preference(getPreferenceManager().getContext());
            addPref.setKey("add_" + deviceName);
            addPref.setTitle(deviceName);
            addPref.setIcon(R.drawable.ic_add);

            if (configuredNames.contains(deviceName)) {
                addPref.setEnabled(false);
                addPref.setSummary(R.string.kbd_sensor_config_already_added);
            } else {
                addPref.setSummary(R.string.kbd_sensor_config_tap_to_add);
                addPref.setOnPreferenceClickListener(preference -> {
                    KbdDeviceConfig newConfig = new KbdDeviceConfig();
                    newConfig.name = deviceName;
                    mConfigs.add(newConfig);
                    if (KbdConfigHelper.saveConfig(mConfigs)) {
                        refreshDeviceList();
                    } else {
                        mConfigs.remove(newConfig);
                        Toast.makeText(getContext(), R.string.error_save_config,
                                Toast.LENGTH_SHORT).show();
                    }
                    return true;
                });
            }
            mAddDeviceCategory.addPreference(addPref);
        }

        if (mAddDeviceCategory.getPreferenceCount() == 0) {
            Preference emptyAddPref = new Preference(getPreferenceManager().getContext());
            emptyAddPref.setTitle(R.string.empty);
            emptyAddPref.setSelectable(false);
            mAddDeviceCategory.addPreference(emptyAddPref);
        }

        // --- Build the configured device cards ---
        for (KbdDeviceConfig config : mConfigs) {
            Preference headerPref = new Preference(getPreferenceManager().getContext());
            headerPref.setKey("header_" + config.name);
            headerPref.setTitle(config.name);
            headerPref.setIcon(R.drawable.ic_close);
            headerPref.setSummary(R.string.kbd_sensor_config_tap_to_remove);
            headerPref.setOnPreferenceClickListener(preference -> {
                new AlertDialog.Builder(getContext())
                    .setTitle(R.string.kbd_sensor_config_remove_title)
                    .setMessage(getString(R.string.kbd_sensor_config_remove_msg, config.name))
                    .setPositiveButton(R.string.yes, (dialog, which) -> {
                        int idx = mConfigs.indexOf(config);
                        if (idx < 0) return;
                        mConfigs.remove(idx);
                        if (KbdConfigHelper.saveConfig(mConfigs)) {
                            refreshDeviceList();
                        } else {
                            mConfigs.add(idx, config);
                            Toast.makeText(getContext(), R.string.error_save_config,
                                    Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton(R.string.no, null)
                    .show();
                return true;
            });
            mDeviceListCategory.addPreference(headerPref);

            addRotationPreference(config, "rot0", R.string.kbd_sensor_config_rot0, config.rot0);
            addRotationPreference(config, "rot90", R.string.kbd_sensor_config_rot90, config.rot90);
            addRotationPreference(config, "rot180", R.string.kbd_sensor_config_rot180, config.rot180);
            addRotationPreference(config, "rot270", R.string.kbd_sensor_config_rot270, config.rot270);
        }

        if (mConfigs.isEmpty()) {
            Preference emptyPref = new Preference(getPreferenceManager().getContext());
            emptyPref.setTitle(R.string.empty);
            emptyPref.setSelectable(false);
            mDeviceListCategory.addPreference(emptyPref);
        }
    }

    private void addRotationPreference(KbdDeviceConfig config, String rotId, int titleRes, KbdActionConfig action) {
        Preference rotPref = new Preference(getPreferenceManager().getContext());
        rotPref.setKey(rotId + "_" + config.name);
        rotPref.setTitle(titleRes);
        rotPref.setSummary(formatAction(action));

        rotPref.setOnPreferenceClickListener(preference -> {
            KeyCaptureDialogFragment dialog =
                    KeyCaptureDialogFragment.newInstance(config.name, rotId);
            dialog.show(getParentFragmentManager(), "KeyCaptureDialog");
            return true;
        });

        mDeviceListCategory.addPreference(rotPref);
    }

    private String formatAction(KbdActionConfig action) {
        if (action.key <= 0) {
            return getString(R.string.kbd_sensor_config_not_mapped);
        }

        StringBuilder sb = new StringBuilder();
        if (action.mod1 > 0) sb.append(KbdConfigHelper.scanCodeToLabel(action.mod1)).append(" + ");
        if (action.mod2 > 0) sb.append(KbdConfigHelper.scanCodeToLabel(action.mod2)).append(" + ");
        sb.append(KbdConfigHelper.scanCodeToLabel(action.key));
        return sb.toString();
    }

    /**
     * Check whether the shortcut is already assigned to another rotation on the same device.
     */
    private boolean isDuplicateAction(KbdActionConfig newAction, KbdDeviceConfig currentConfig, String currentRotId) {
        if (newAction.key <= 0 || currentConfig == null) return false;

        if (!"rot0".equals(currentRotId) && isSameAction(newAction, currentConfig.rot0)) return true;
        if (!"rot90".equals(currentRotId) && isSameAction(newAction, currentConfig.rot90)) return true;
        if (!"rot180".equals(currentRotId) && isSameAction(newAction, currentConfig.rot180)) return true;
        if (!"rot270".equals(currentRotId) && isSameAction(newAction, currentConfig.rot270)) return true;
        return false;
    }

    private boolean isSameAction(KbdActionConfig a1, KbdActionConfig a2) {
        if (a1.key <= 0 || a2.key <= 0) return false;
        if (a1.key != a2.key) return false;

        List<Integer> mods1 = new ArrayList<>();
        if (a1.mod1 > 0) mods1.add(a1.mod1);
        if (a1.mod2 > 0) mods1.add(a1.mod2);

        List<Integer> mods2 = new ArrayList<>();
        if (a2.mod1 > 0) mods2.add(a2.mod1);
        if (a2.mod2 > 0) mods2.add(a2.mod2);

        if (mods1.size() != mods2.size()) return false;
        return mods1.containsAll(mods2) && mods2.containsAll(mods1);
    }
}
