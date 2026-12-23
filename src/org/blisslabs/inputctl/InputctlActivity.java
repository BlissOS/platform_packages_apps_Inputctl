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

package org.blisslabs.inputctl;

import android.app.ActionBar;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import org.blisslabs.inputctl.fragments.InputctlMainFragment;
import org.blisslabs.inputctl.fragments.KbdSensorConfigFragment;
import org.blisslabs.inputctl.fragments.ManualBlacklistFragment;
import org.blisslabs.inputctl.fragments.SettingsFragment;
import org.blisslabs.inputctl.fragments.TabletModeFragment;
import org.blisslabs.inputctl.services.InputctlService;

public class InputctlActivity extends FragmentActivity
        implements PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Ensure background service is running even if opened before/without a reboot.
        startService(new Intent(this, InputctlService.class));

        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        getSupportFragmentManager().addOnBackStackChangedListener(this::updateActionBarTitle);

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(android.R.id.content, new InputctlMainFragment())
                    .commit();
        }
        updateActionBarTitle();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                getSupportFragmentManager().popBackStack();
            } else {
                finish();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onPreferenceStartFragment(PreferenceFragmentCompat caller, Preference pref) {
        final Bundle args = pref.getExtras();
        final Fragment fragment = getSupportFragmentManager().getFragmentFactory().instantiate(
                getClassLoader(),
                pref.getFragment());
        fragment.setArguments(args);

        getSupportFragmentManager().beginTransaction()
                .replace(android.R.id.content, fragment)
                .addToBackStack(null)
                .commit();
        return true;
    }

    private void updateActionBarTitle() {
        Fragment current = getSupportFragmentManager().findFragmentById(android.R.id.content);
        if (current instanceof ManualBlacklistFragment) {
            setTitle(R.string.menu_manual_blacklist_title);
        } else if (current instanceof TabletModeFragment) {
            setTitle(R.string.menu_tablet_mode_title);
        } else if (current instanceof KbdSensorConfigFragment) {
            setTitle(R.string.menu_kbd_sensor_title);
        } else if (current instanceof SettingsFragment) {
            setTitle(R.string.menu_settings_title);
        } else {
            setTitle(R.string.app_name);
        }
    }
}
