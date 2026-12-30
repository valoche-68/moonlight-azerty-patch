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
    private final SparseArray<Stroke> characters = new SparseArray<>();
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

    private void send(Stroke stroke, byte action) {
        if (stroke.text != null) {
            if (action == KeyboardPacket.KEY_DOWN) {
                connection.sendUtf8Text(stroke.text);
            }
        }
        else {
            // Already normalized to a US position, including on hosts that honor NON_NORMALIZED.
            connection.sendKeyboardInput(stroke.position, action, stroke.modifiers, (byte) 0);
        }
    }

    public void typeCharacter(char character) {
        Stroke stroke = characters.get(character);
        if (stroke != null) {
            send(stroke, KeyboardPacket.KEY_DOWN);
            send(stroke, KeyboardPacket.KEY_UP);
        }
        else {
            // No simple key position, for example AltGr combinations and composed accents.
            connection.sendUtf8Text(String.valueOf(character));
        }
    }

    public void releasePressedKeys() {
        for (int i = 0; i < pressed.size(); i++) {
            Stroke down = pressed.valueAt(i);
            if (down != null) {
                send(down, KeyboardPacket.KEY_UP);
                // Remember the cancellation so a late release cannot reach the US mapping.
                pressed.setValueAt(i, null);
            }
        }
    }

    public boolean handleKeyEvent(KeyEvent event, byte modifiers) {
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
                    send(down, KeyboardPacket.KEY_DOWN);
                }
                return true;
            }

            // A fresh down may arrive without a prior up. Release the old position first.
            pressed.removeAt(index);
            if (down != null) {
                send(down, KeyboardPacket.KEY_UP);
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
            int base = (modifiers & KeyboardPacket.MODIFIER_SHIFT) != 0 ? 'A' : 'a';
            Stroke letter = characters.get(base + keyCode - KeyEvent.KEYCODE_A);
            stroke = letter.modifiers == modifiers ? letter : new Stroke(letter.position, modifiers);
        }
        else {
            if ((modifiers & ~KeyboardPacket.MODIFIER_SHIFT) != 0) {
                return false;
            }
            int character = event.getUnicodeChar();
            if (character <= ' ' || !Character.isValidCodePoint(character) || Character.isISOControl(character)) {
                return false;
            }
            stroke = characters.get(character);

            // A US punctuation chord may already have pressed Shift on the host. Clearing a
            // modifier bit cannot release it. Send the symbol alone and consume its key-up.
            if (stroke == null || (stroke.modifiers == 0 && (modifiers & KeyboardPacket.MODIFIER_SHIFT) != 0)) {
                stroke = new Stroke(new String(Character.toChars(character)));
            }
        }

        pressed.put(keyCode, stroke);
        send(stroke, KeyboardPacket.KEY_DOWN);
        return true;
    }
}
