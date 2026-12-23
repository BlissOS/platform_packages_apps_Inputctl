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
import android.app.Dialog;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import org.blisslabs.inputctl.R;
import org.blisslabs.inputctl.helpers.KbdConfigHelper;
import org.blisslabs.inputctl.helpers.KbdConfigHelper.KbdActionConfig;

import java.util.ArrayList;
import java.util.List;

public class KeyCaptureDialogFragment extends DialogFragment {

    public static final String REQUEST_KEY = "kbd_key_capture_request";
    public static final String RESULT_CLEARED = "cleared";
    public static final String EXTRA_DEVICE_NAME = "device_name";
    public static final String EXTRA_ROT_ID = "rot_id";
    public static final String EXTRA_KEY = "key";
    public static final String EXTRA_MOD1 = "mod1";
    public static final String EXTRA_MOD2 = "mod2";

    private static final String STATE_KEY = "state_key";
    private static final String STATE_MOD1 = "state_mod1";
    private static final String STATE_MOD2 = "state_mod2";

    private TextView mTvCapturedKeys;
    private Button mBtnSave;

    private static class PressedKey {
        final int scanCode;

        PressedKey(int sc) {
            this.scanCode = sc;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (obj instanceof PressedKey) {
                return ((PressedKey) obj).scanCode == this.scanCode;
            }
            return false;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(scanCode);
        }
    }

    private final KbdActionConfig mCurrentConfig = new KbdActionConfig();
    private final List<PressedKey> mPressedKeys = new ArrayList<>();

    public static KeyCaptureDialogFragment newInstance(String deviceName, String rotId) {
        KeyCaptureDialogFragment fragment = new KeyCaptureDialogFragment();
        Bundle args = new Bundle();
        args.putString(EXTRA_DEVICE_NAME, deviceName);
        args.putString(EXTRA_ROT_ID, rotId);
        fragment.setArguments(args);
        return fragment;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState != null) {
            mCurrentConfig.key = savedInstanceState.getInt(STATE_KEY, -1);
            mCurrentConfig.mod1 = savedInstanceState.getInt(STATE_MOD1, -1);
            mCurrentConfig.mod2 = savedInstanceState.getInt(STATE_MOD2, -1);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());
        LayoutInflater inflater = requireActivity().getLayoutInflater();
        View view = inflater.inflate(R.layout.dialog_key_capture, null);

        mTvCapturedKeys = view.findViewById(R.id.tv_captured_keys);
        Button btnClear = view.findViewById(R.id.btn_clear);
        mBtnSave = view.findViewById(R.id.btn_save);
        Button btnCancel = view.findViewById(R.id.btn_cancel);

        updatePreviewUI();

        btnClear.setOnClickListener(v -> {
            Bundle result = buildBaseResult();
            result.putBoolean(RESULT_CLEARED, true);
            getParentFragmentManager().setFragmentResult(REQUEST_KEY, result);
            dismiss();
        });

        mBtnSave.setOnClickListener(v -> {
            if (mCurrentConfig.key <= 0) return;
            Bundle result = buildBaseResult();
            result.putBoolean(RESULT_CLEARED, false);
            result.putInt(EXTRA_KEY, mCurrentConfig.key);
            result.putInt(EXTRA_MOD1, mCurrentConfig.mod1);
            result.putInt(EXTRA_MOD2, mCurrentConfig.mod2);
            getParentFragmentManager().setFragmentResult(REQUEST_KEY, result);
            dismiss();
        });

        btnCancel.setOnClickListener(v -> dismiss());

        builder.setView(view);
        builder.setTitle(R.string.kbd_sensor_config_capture_title);

        Dialog dialog = builder.create();
        dialog.setOnKeyListener((dialogInterface, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                dismiss();
                return true;
            }

            int scanCode = event.getScanCode();
            if (scanCode <= 0) {
                return true;
            }

            PressedKey pk = new PressedKey(scanCode);

            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0 && !mPressedKeys.contains(pk) && mPressedKeys.size() < 3) {
                    mPressedKeys.add(pk);
                    updateConfigFromPressedKeys();
                }
                return true;
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                mPressedKeys.remove(pk);
                return true;
            }
            return false;
        });

        return dialog;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_KEY, mCurrentConfig.key);
        outState.putInt(STATE_MOD1, mCurrentConfig.mod1);
        outState.putInt(STATE_MOD2, mCurrentConfig.mod2);
    }

    private Bundle buildBaseResult() {
        Bundle result = new Bundle();
        Bundle args = getArguments();
        if (args != null) {
            result.putString(EXTRA_DEVICE_NAME, args.getString(EXTRA_DEVICE_NAME));
            result.putString(EXTRA_ROT_ID, args.getString(EXTRA_ROT_ID));
        }
        return result;
    }

    private void updateConfigFromPressedKeys() {
        mCurrentConfig.key = -1;
        mCurrentConfig.mod1 = -1;
        mCurrentConfig.mod2 = -1;

        if (mPressedKeys.size() > 0) mCurrentConfig.key = mPressedKeys.get(mPressedKeys.size() - 1).scanCode;
        if (mPressedKeys.size() > 1) mCurrentConfig.mod1 = mPressedKeys.get(0).scanCode;
        if (mPressedKeys.size() > 2) mCurrentConfig.mod2 = mPressedKeys.get(1).scanCode;

        updatePreviewUI();
    }

    private void updatePreviewUI() {
        if (mTvCapturedKeys == null || mBtnSave == null) return;

        if (mCurrentConfig.key <= 0) {
            mTvCapturedKeys.setText(R.string.kbd_sensor_config_not_mapped);
            mBtnSave.setEnabled(false);
            return;
        }

        StringBuilder sb = new StringBuilder();
        if (mCurrentConfig.mod1 > 0) {
            sb.append(KbdConfigHelper.scanCodeToLabel(mCurrentConfig.mod1)).append(" + ");
        }
        if (mCurrentConfig.mod2 > 0) {
            sb.append(KbdConfigHelper.scanCodeToLabel(mCurrentConfig.mod2)).append(" + ");
        }
        sb.append(KbdConfigHelper.scanCodeToLabel(mCurrentConfig.key));

        mTvCapturedKeys.setText(sb.toString());
        mBtnSave.setEnabled(true);
    }
}
