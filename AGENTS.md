# Inputctl Architecture & Developer Notes

Welcome to the **Inputctl** developer guide. This document outlines the core architectural decisions, system-level integrations, and UI/UX paradigms used in this project. Because Inputctl operates as a system-level application on BlissOS, it interacts with Android's framework and kernel layers in ways that bypass standard SDK limitations.

## 1. System Integration & Build Configuration

### 1.1. In-Tree Build (`platform_apis: true`)

Inputctl is built in-tree using `Android.bp` with the `platform_apis: true` flag.

* **Why:** This exposes `@hide` framework APIs. Instead of relying on complex AIDL/Binder IPC workarounds (like `IInputManager.Stub`) or Java reflection, we can directly use native system wrappers like `InputManager.registerOnTabletModeChangedListener()`.
* **Benefit:** Cleaner codebase, guaranteed compatibility with the underlying OS framework, and automatic thread handling (by passing a `Handler` directly to the listener).

### 1.2. Permissions & System UID

The application is built with `certificate: "platform"`, declares `android:sharedUserId="android.uid.system"` in `AndroidManifest.xml`, and includes a `privapp-permissions-inputctl.xml` configuration.

* **Platform signature (`certificate: "platform"`):** Both `android.permission.TABLET_MODE` and `android.permission.DISABLE_INPUT_DEVICE` are `signature`-level permissions. Without platform signing, `InputManagerService` throws a `SecurityException` when querying switch states, listening for tablet mode changes, or disabling input devices.
* **System UID (`android.uid.system`):** Currently provides Unix DAC write access to `/data/system/custom-excluded-input-devices.xml` and `/data/system/kbd_config.xml` (written atomically via `AtomicFile` with `0644` permissions).

### 1.3. Service Implementation

`InputctlService` is a "Started Service" (triggered via `BootReceiver` and ensured running by `InputctlActivity`).

* **Hotplug & Tablet Mode:** Registers both `InputManager.OnTabletModeChangedListener` and `InputManager.InputDeviceListener` so hotplugged or resume-reconnected USB devices are automatically re-blocked when listed in Soft Blacklist or Tablet Mode Auto-Disable.
* **Broadcast Protection:** `ACTION_TABLET_MODE_CHANGED` is scoped to the app's own package and guarded with `android.permission.TABLET_MODE` on both sender and receiver.
* **Quirk:** Due to Java's abstract class constraints for `android.app.Service`, `onBind()` must be overridden and returns `null`.

## 2. Hardware Interaction (InputManager & EventHub)

### 2.1. Global Tablet Mode vs. Per-Device Switch Detection

* **Global state:** `InputDeviceManagerHelper.getTabletModeState()` calls AOSP's `InputManager.isInTabletMode()`, which returns `SWITCH_STATE_ON` (`1`), `SWITCH_STATE_OFF` (`0`), or `SWITCH_STATE_UNKNOWN` (`-1` when no hardware switch exists).
* **Per-device detection:** `InputDeviceManagerHelper.hasTabletModeSwitch(deviceId)` calls `mInputManager.getSwitchState(deviceId, InputDevice.SOURCE_ANY, SW_TABLET_MODE)` (exposed via a `TABLET_MODE`-guarded Binder method in `InputManagerService`) and treats any result other than `-1` (`KEY_STATE_UNKNOWN`) as having a Tablet Mode switch.
* **Device Deduplication:** Multi-interface USB/HID hardware often exposes several `InputDevice` entries with identical names (`EVIOCGNAME`). `getPhysicalDeviceGroups()` groups them by name, aggregates switch/power/keyboard capabilities across all IDs, and toggles all matching IDs together.

### 2.2. Boot State Synchronization

`InputManager.OnTabletModeChangedListener` only fires on state transitions (e.g., flipping the hinge). If the device boots while already folded, the listener stays silent. `InputctlService.onCreate()` checks `mHelper.isCurrentlyInTabletMode()` and applies auto-disable silently when already folded, while skipping unnecessary re-enable work and toasts on normal laptop-mode boots.

## 3. UI/UX & Settings Dashboard Injection

### 3.1. Settings Dashboard Injection

Inputctl does not appear in the standard app drawer. It injects itself directly into the Android Settings app using `com.android.settings.action.EXTRA_SETTINGS` in the `InputctlActivity`.

* **Icon Tinting:** To ensure the app icon adapts to the system's Accent Color (Dark/Light mode), the `<meta-data android:name="com.android.settings.icon_tintable" android:value="true" />` is declared in the manifest.

### 3.2. Vector Asset Theming

When using standard Material Vector assets (e.g., `ic_tune.xml`, `ic_block.xml`, `ic_devices_fold_2.xml`), strict rules apply for system-level dynamic tinting:

1. **Base Color:** The `android:fillColor` inside the `<path>` is hardcoded to `#FF000000` (Solid Black).
2. **Tint Namespace:** The vector must include `android:tint="?android:attr/colorControlNormal"`.

* *Warning:* Ensure the `android:` prefix is present in the `tint` attribute. Otherwise, the system framework (`Theme.DeviceDefault`) will ignore the tint command and render a solid black icon in Dark Mode.

### 3.3. Preference Alignment & Margins

To align `AboutPreference` with the rest of the `androidx.preference` list without hardcoding pixel offsets:

* All functional preference categories utilize icons.
* The custom `AboutPreference` layout (`layout_about_preference.xml`) uses `?android:attr/listPreferredItemPaddingStart` and `?android:attr/listPreferredItemPaddingEnd` to match standard AOSP list item margins.



## 4. State Management & "Poka-Yoke" Safeguards

### 4.1. Race Condition Prevention (Tablet Mode vs. Soft Block)

`InputctlService` cross-references the auto-disable list with the manual Soft Block list. When a device unfolds (leaving Tablet Mode), the service verifies that the keyboard/touchpad is **not** present in the Soft Block list before calling `enableDevice()`. This prevents the system from accidentally waking a device that the user explicitly wanted dead.

### 4.2. UI Safeguard Logic

To prevent users from accidentally locking themselves out of the device, the `ManualBlacklistFragment` implements strict interception logic:

* **UI Freezing:** In `SwitchPreference.setOnPreferenceChangeListener`, if the user attempts to disable a critical device (or if the Safeguard toggle is active), the method immediately returns `false`.
* **Asynchronous Resolution:** This freezes the UI switch in its current state and displays an `AlertDialog`. Only upon positive confirmation does the code programmatically apply the block and update the UI visually (`preference.setChecked(false)`). This guarantees that the UI state strictly reflects the underlying hardware state.
