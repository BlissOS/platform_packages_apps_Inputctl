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

import android.system.Os;
import android.util.AtomicFile;
import android.util.Log;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class KbdConfigHelper {
    private static final String TAG = "KbdConfigHelper";
    private static final String CONFIG_FILE_PATH = "/data/system/kbd_config.xml";

    private static final String TAG_ROOT = "kbd_config";
    private static final String TAG_DEVICE = "device";
    private static final String TAG_ROT0 = "rot0";
    private static final String TAG_ROT90 = "rot90";
    private static final String TAG_ROT180 = "rot180";
    private static final String TAG_ROT270 = "rot270";

    private static final String ATTR_NAME = "name";
    private static final String ATTR_KEY = "key";
    private static final String ATTR_MOD1 = "mod1";
    private static final String ATTR_MOD2 = "mod2";

    public static class KbdActionConfig {
        public int key = -1;
        public int mod1 = -1;
        public int mod2 = -1;
    }

    public static class KbdDeviceConfig {
        public String name;
        public KbdActionConfig rot0 = new KbdActionConfig();
        public KbdActionConfig rot90 = new KbdActionConfig();
        public KbdActionConfig rot180 = new KbdActionConfig();
        public KbdActionConfig rot270 = new KbdActionConfig();
    }

    public static List<KbdDeviceConfig> loadConfig() {
        List<KbdDeviceConfig> configs = new ArrayList<>();
        AtomicFile atomicFile = new AtomicFile(new File(CONFIG_FILE_PATH));

        try (FileInputStream fis = atomicFile.openRead()) {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(fis, null);

            KbdDeviceConfig currentDevice = null;
            int eventType = parser.getEventType();
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    String tag = parser.getName();
                    if (TAG_DEVICE.equals(tag)) {
                        String name = parser.getAttributeValue(null, ATTR_NAME);
                        if (name != null && !name.isEmpty()) {
                            currentDevice = new KbdDeviceConfig();
                            currentDevice.name = name;
                            configs.add(currentDevice);
                        } else {
                            currentDevice = null;
                        }
                    } else if (currentDevice != null) {
                        if (TAG_ROT0.equals(tag)) {
                            parseAction(parser, currentDevice.rot0);
                        } else if (TAG_ROT90.equals(tag)) {
                            parseAction(parser, currentDevice.rot90);
                        } else if (TAG_ROT180.equals(tag)) {
                            parseAction(parser, currentDevice.rot180);
                        } else if (TAG_ROT270.equals(tag)) {
                            parseAction(parser, currentDevice.rot270);
                        }
                    }
                } else if (eventType == XmlPullParser.END_TAG && TAG_DEVICE.equals(parser.getName())) {
                    currentDevice = null;
                }
                eventType = parser.next();
            }
        } catch (FileNotFoundException e) {
            return configs;
        } catch (Exception e) {
            Log.e(TAG, "Failed to load kbd_config.xml", e);
        }
        return configs;
    }

    public static boolean saveConfig(List<KbdDeviceConfig> configs) {
        AtomicFile atomicFile = new AtomicFile(new File(CONFIG_FILE_PATH));
        FileOutputStream fos = null;

        try {
            fos = atomicFile.startWrite();
            XmlSerializer serializer = Xml.newSerializer();
            serializer.setOutput(fos, "utf-8");
            serializer.startDocument("utf-8", true);
            serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true);

            serializer.startTag(null, TAG_ROOT);

            for (KbdDeviceConfig config : configs) {
                serializer.startTag(null, TAG_DEVICE);
                serializer.attribute(null, ATTR_NAME, config.name);

                appendAction(serializer, TAG_ROT0, config.rot0);
                appendAction(serializer, TAG_ROT90, config.rot90);
                appendAction(serializer, TAG_ROT180, config.rot180);
                appendAction(serializer, TAG_ROT270, config.rot270);

                serializer.endTag(null, TAG_DEVICE);
            }

            serializer.endTag(null, TAG_ROOT);
            serializer.endDocument();
            serializer.flush();

            // Set rw-r--r-- before atomic rename so sensors.kbd reads the complete file cleanly.
            Os.fchmod(fos.getFD(), 0644);
            atomicFile.finishWrite(fos);
            return true;
        } catch (Exception e) {
            if (fos != null) {
                atomicFile.failWrite(fos);
            }
            Log.e(TAG, "Failed to save kbd_config.xml", e);
            return false;
        }
    }

    private static void parseAction(XmlPullParser parser, KbdActionConfig action) {
        action.key = parseScanCodeAttr(parser, ATTR_KEY);
        action.mod1 = parseScanCodeAttr(parser, ATTR_MOD1);
        action.mod2 = parseScanCodeAttr(parser, ATTR_MOD2);
    }

    private static int parseScanCodeAttr(XmlPullParser parser, String attr) {
        String val = parser.getAttributeValue(null, attr);
        if (val == null || val.isEmpty()) return -1;
        try {
            int parsed = Integer.parseInt(val);
            return parsed > 0 ? parsed : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void appendAction(XmlSerializer serializer, String tagName, KbdActionConfig action)
            throws IOException {
        if (action.key > 0) {
            serializer.startTag(null, tagName);
            serializer.attribute(null, ATTR_KEY, String.valueOf(action.key));
            if (action.mod1 > 0) {
                serializer.attribute(null, ATTR_MOD1, String.valueOf(action.mod1));
            }
            if (action.mod2 > 0) {
                serializer.attribute(null, ATTR_MOD2, String.valueOf(action.mod2));
            }
            serializer.endTag(null, tagName);
        }
    }

    /**
     * Convert a Linux evdev key/scancode (input-event-codes.h) to a human-readable label.
     */
    public static String scanCodeToLabel(int scanCode) {
        switch (scanCode) {
            case 1: return "Esc";
            case 2: return "1";
            case 3: return "2";
            case 4: return "3";
            case 5: return "4";
            case 6: return "5";
            case 7: return "6";
            case 8: return "7";
            case 9: return "8";
            case 10: return "9";
            case 11: return "0";
            case 12: return "-";
            case 13: return "=";
            case 14: return "Backspace";
            case 15: return "Tab";
            case 16: return "Q";
            case 17: return "W";
            case 18: return "E";
            case 19: return "R";
            case 20: return "T";
            case 21: return "Y";
            case 22: return "U";
            case 23: return "I";
            case 24: return "O";
            case 25: return "P";
            case 26: return "[";
            case 27: return "]";
            case 28: return "Enter";
            case 29: return "LCtrl";
            case 30: return "A";
            case 31: return "S";
            case 32: return "D";
            case 33: return "F";
            case 34: return "G";
            case 35: return "H";
            case 36: return "J";
            case 37: return "K";
            case 38: return "L";
            case 39: return ";";
            case 40: return "'";
            case 41: return "`";
            case 42: return "LShift";
            case 43: return "\\";
            case 44: return "Z";
            case 45: return "X";
            case 46: return "C";
            case 47: return "V";
            case 48: return "B";
            case 49: return "N";
            case 50: return "M";
            case 51: return ",";
            case 52: return ".";
            case 53: return "/";
            case 54: return "RShift";
            case 55: return "KP*";
            case 56: return "LAlt";
            case 57: return "Space";
            case 58: return "CapsLock";
            case 59: return "F1";
            case 60: return "F2";
            case 61: return "F3";
            case 62: return "F4";
            case 63: return "F5";
            case 64: return "F6";
            case 65: return "F7";
            case 66: return "F8";
            case 67: return "F9";
            case 68: return "F10";
            case 69: return "NumLock";
            case 70: return "ScrollLock";
            case 71: return "KP7";
            case 72: return "KP8";
            case 73: return "KP9";
            case 74: return "KP-";
            case 75: return "KP4";
            case 76: return "KP5";
            case 77: return "KP6";
            case 78: return "KP+";
            case 79: return "KP1";
            case 80: return "KP2";
            case 81: return "KP3";
            case 82: return "KP0";
            case 83: return "KP.";
            case 87: return "F11";
            case 88: return "F12";
            case 96: return "KPEnter";
            case 97: return "RCtrl";
            case 98: return "KP/";
            case 99: return "SysRq";
            case 100: return "RAlt";
            case 102: return "Home";
            case 103: return "Up";
            case 104: return "PgUp";
            case 105: return "Left";
            case 106: return "Right";
            case 107: return "End";
            case 108: return "Down";
            case 109: return "PgDn";
            case 110: return "Insert";
            case 111: return "Delete";
            case 113: return "Mute";
            case 114: return "VolDown";
            case 115: return "VolUp";
            case 116: return "Power";
            case 119: return "Pause";
            case 125: return "LSuper";
            case 126: return "RSuper";
            case 127: return "Menu";
            case 153: return "RotateDisplay";
            case 163: return "NextTrack";
            case 164: return "PlayPause";
            case 165: return "PrevTrack";
            case 166: return "StopMedia";
            case 183: return "F13";
            case 184: return "F14";
            case 185: return "F15";
            case 186: return "F16";
            case 187: return "F17";
            case 188: return "F18";
            case 189: return "F19";
            case 190: return "F20";
            case 191: return "F21";
            case 192: return "F22";
            case 193: return "F23";
            case 194: return "F24";
            case 224: return "BrightnessDown";
            case 225: return "BrightnessUp";
            default: return "SC" + scanCode;
        }
    }
}
