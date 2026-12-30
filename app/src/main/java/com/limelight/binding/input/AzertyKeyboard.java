package com.limelight.binding.input;

import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;

/** Maps Android soft keyboard characters to physical positions on a French PC keyboard. */
public final class AzertyKeyboard {
    private final NvConnection connection;
    private final SparseArray<Stroke> characters = new SparseArray<>(96);
    private final SparseArray<Stroke> pressed = new SparseArray<>();

    private record Stroke(short position, byte modifiers, String text) {
        Stroke(short position, byte modifiers) {
            this(position, modifiers, null);
        }

        Stroke(String text) {
            this((short) 0, (byte) 0, text);
        }
    }

    public AzertyKeyboard(KeyboardTranslator translator, NvConnection connection) {
        this.connection = connection;

        // Moonlight expresses physical positions as US virtual keys. A virtual Android keyboard
        // has no hardware layout for InputDevice.getKeyCodeForKeyLocation() to query.
        for (char letter = 'a'; letter <= 'z'; letter++) {
            int position = switch (letter) {
                case 'a' -> KeyEvent.KEYCODE_Q;
                case 'q' -> KeyEvent.KEYCODE_A;
                case 'z' -> KeyEvent.KEYCODE_W;
                case 'w' -> KeyEvent.KEYCODE_Z;
                case 'm' -> KeyEvent.KEYCODE_SEMICOLON;
                default -> KeyEvent.KEYCODE_A + (letter - 'a');
            };
            add(translator, position, letter, Character.toUpperCase(letter));
        }
        add(translator, KeyEvent.KEYCODE_M, ',', '?');
        add(translator, KeyEvent.KEYCODE_COMMA, ';', '.');
        add(translator, KeyEvent.KEYCODE_PERIOD, ':', '/');
        add(translator, KeyEvent.KEYCODE_SLASH, '!', '§');
        add(translator, KeyEvent.KEYCODE_APOSTROPHE, 'ù', '%');
        add(translator, KeyEvent.KEYCODE_MINUS, ')', '°');
        add(translator, KeyEvent.KEYCODE_EQUALS, '=', '+');
        add(translator, KeyEvent.KEYCODE_RIGHT_BRACKET, '$', '£');
        add(translator, KeyEvent.KEYCODE_BACKSLASH, '*', 'µ');
        characters.put('²', new Stroke(translator.translate(KeyEvent.KEYCODE_GRAVE,
                KeyCharacterMap.VIRTUAL_KEYBOARD), (byte) 0));
        // A committed space needs a position. Direct space key events use the normal path.
        characters.put(' ', new Stroke(translator.translate(KeyEvent.KEYCODE_SPACE,
                KeyCharacterMap.VIRTUAL_KEYBOARD), (byte) 0));

        // Unshifted characters at positions 0 through 9.
        String numbers = "à&é\"'(-è_ç";
        for (int i = 0; i < numbers.length(); i++) {
            add(translator, KeyEvent.KEYCODE_0 + i, numbers.charAt(i), (char) ('0' + i));
        }
    }

    private void add(KeyboardTranslator translator, int keyCode, char base, char shifted) {
        short position = translator.translate(keyCode, KeyCharacterMap.VIRTUAL_KEYBOARD);
        characters.put(base, new Stroke(position, (byte) 0));
        characters.put(shifted, new Stroke(position, KeyboardPacket.MODIFIER_SHIFT));
    }

    private void send(Stroke stroke, byte action, byte modifiers) {
        if (stroke.text != null) {
            if (action == KeyboardPacket.KEY_DOWN) {
                connection.sendUtf8Text(stroke.text);
            }
        }
        else {
            // Already normalized to a US position, including on hosts that honor NON_NORMALIZED.
            connection.sendKeyboardInput(stroke.position, action, modifiers, (byte) 0);
        }
    }

    public void typeCharacter(char character, byte heldModifiers) {
        Stroke stroke = characters.get(character);
        if (stroke != null && !needsUnshiftedSymbol(character, stroke, heldModifiers)) {
            byte modifiers = (byte) (heldModifiers | stroke.modifiers);
            send(stroke, KeyboardPacket.KEY_DOWN, modifiers);
            send(stroke, KeyboardPacket.KEY_UP, modifiers);
        }
        else {
            // No simple key position, for example AltGr combinations and composed accents.
            connection.sendUtf8Text(String.valueOf(character));
        }
    }

    // Clearing a packet flag cannot release Shift if the host received a separate Shift-down.
    private static boolean needsUnshiftedSymbol(int character, Stroke stroke, byte heldModifiers) {
        return (heldModifiers & KeyboardPacket.MODIFIER_SHIFT) != 0 && stroke.modifiers == 0 &&
                !(character >= 'a' && character <= 'z') && character != ' ';
    }

    public void releasePressedKeys() {
        for (int i = 0; i < pressed.size(); i++) {
            Stroke down = pressed.valueAt(i);
            if (down != null) {
                send(down, KeyboardPacket.KEY_UP, (byte) 0);
                // Remember the cancellation so a late release cannot reach the US mapping.
                pressed.setValueAt(i, null);
            }
        }
    }

    public boolean handleKeyEvent(KeyEvent event, byte modifiers, byte heldModifiers) {
        int action = event.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) {
            return false;
        }

        // The short KeyEvent constructors used by some IMEs leave the source unspecified.
        boolean virtualKeyboard = event.getDeviceId() == KeyCharacterMap.VIRTUAL_KEYBOARD &&
                (event.getSource() == InputDevice.SOURCE_UNKNOWN || event.isFromSource(InputDevice.SOURCE_KEYBOARD));
        if (!virtualKeyboard && (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) == 0) {
            return false;
        }

        // Some IMEs send KeyEvents directly, including shortcuts. Pair the release with the
        // original position even if Shift or another modifier was released first.
        int keyCode = event.getKeyCode();
        int index = pressed.indexOfKey(keyCode);
        if (index >= 0) {
            Stroke down = pressed.valueAt(index);
            if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0) {
                // Raw keys auto-repeat on the host. Text does not.
                if (down != null && down.text != null) {
                    send(down, KeyboardPacket.KEY_DOWN, (byte) 0);
                }
                return true;
            }

            // A fresh down may arrive without a prior up. Release the old position first.
            pressed.removeAt(index);
            if (down != null) {
                // Retain the French position, but never replay a released Ctrl, Alt or Shift.
                send(down, KeyboardPacket.KEY_UP, (byte) (heldModifiers | down.modifiers));
            }
            if (action == KeyEvent.ACTION_UP) {
                return true;
            }
        }
        else if (action == KeyEvent.ACTION_UP || event.getRepeatCount() > 0) {
            return false;
        }

        Stroke stroke;
        if (keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            // Shift for a letter belongs to the event, not to the layout.
            stroke = characters.get('a' + keyCode - KeyEvent.KEYCODE_A);
        }
        else {
            // An IME may set META_SHIFT_ON without sending a separate Shift key, or vice versa.
            // Ignore shortcut modifiers when looking up the printed symbol on the Android key.
            boolean shortcut = (modifiers & ~KeyboardPacket.MODIFIER_SHIFT) != 0;
            int meta = event.getMetaState();
            if (shortcut) {
                meta &= KeyEvent.META_SHIFT_MASK;
            }
            if ((heldModifiers & KeyboardPacket.MODIFIER_SHIFT) != 0) {
                meta |= KeyEvent.META_SHIFT_ON;
            }
            int character = event.getUnicodeChar(meta);
            if (character <= ' ' || !Character.isValidCodePoint(character) || Character.isISOControl(character)) {
                return false;
            }
            stroke = characters.get(character);
            if (shortcut) {
                // Preserve shortcuts using the number row or a key with no direct French equivalent.
                if (stroke == null || (character >= '0' && character <= '9')) {
                    return false;
                }
            }
            else if (stroke == null || needsUnshiftedSymbol(character, stroke, heldModifiers)) {
                stroke = new Stroke(new String(Character.toChars(character)));
            }

            // Replace the US symbol's implicit Shift with the French one. A separately held
            // modifier is already active on the host and must not be released here.
            modifiers = (byte) ((modifiers & ~KeyboardPacket.MODIFIER_SHIFT) | heldModifiers | stroke.modifiers);
        }

        pressed.put(keyCode, stroke);
        send(stroke, KeyboardPacket.KEY_DOWN, modifiers);
        return true;
    }
}
