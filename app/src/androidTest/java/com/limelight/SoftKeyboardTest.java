package com.limelight;

import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.test.platform.app.InstrumentationRegistry;

import com.limelight.binding.input.AzertyKeyboard;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.ui.StreamView;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class SoftKeyboardTest {
    private record Packet(int key, byte action, byte modifiers, byte flags) {}

    private static class FrenchHost extends NvConnection {
        final StringBuilder output = new StringBuilder();
        final List<Packet> packets = new ArrayList<>();
        boolean shiftDown;

        FrenchHost() {
            super(InstrumentationRegistry.getInstrumentation().getTargetContext(),
                    null, 0, null, null, null, null);
        }

        @Override
        public void sendUtf8Text(String text) {
            output.append(text);
        }

        @Override
        public void sendKeyboardInput(short key, byte action, byte modifiers, byte flags) {
            assertEquals(0x8000, key & 0xff00);
            int vk = key & 0xff;
            packets.add(new Packet(vk, action, modifiers, flags));
            if (vk == 0xa0 || vk == 0xa1) {
                shiftDown = action == KeyboardPacket.KEY_DOWN;
            }
            else if (action == KeyboardPacket.KEY_DOWN) {
                // Interpret the wire positions by keyboard row, independently of Android's map.
                boolean shift = shiftDown || (modifiers & KeyboardPacket.MODIFIER_SHIFT) != 0;
                int index = ("1234567890\u00bd\u00bb" + "QWERTYUIOP\u00dd" +
                        "ASDFGHJKL\u00ba\u00de\u00dc" + "ZXCVBNM\u00bc\u00be\u00bf ").indexOf(vk);
                if (index >= 0) {
                    String row = shift ? "1234567890°+AZERTYUIOP£QSDFGHJKLM%µWXCVBN?./§ " :
                            "&é\"'(-è_çà)=azertyuiop$qsdfghjklmù*wxcvbn,;:! ";
                    output.append(row.charAt(index));
                }
            }
        }
    }

    private Game game;
    private FrenchHost host;
    private AzertyKeyboard keyboard;

    private void set(String name, Object value) throws Exception {
        Field field = Game.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(game, value);
    }

    @Before
    public void setUp() throws Exception {
        // Exercise the real key handlers without starting a stream or contacting a PC.
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> game = new Game());
        host = new FrenchHost();
        KeyboardTranslator translator = new KeyboardTranslator();
        keyboard = new AzertyKeyboard(translator, host);
        set("conn", host);
        set("keyboardTranslator", translator);
        set("azertyKeyboard", keyboard);
    }

    private InputConnection createInputConnection() {
        StreamView view = new StreamView(InstrumentationRegistry.getInstrumentation().getTargetContext());
        view.setCharacterListener(game::handleSoftKeyboardCharacter);
        return view.onCreateInputConnection(new EditorInfo());
    }

    private void typeVirtualKeys(String input) {
        KeyCharacterMap map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        for (KeyEvent event : map.getEvents(input.toCharArray())) {
            assertTrue(game.onKey(null, event.getKeyCode(), event));
        }
    }

    @Test
    public void virtualKeysOnFrenchHost() {
        String input = "azertyAZERTYqQwWmMabcdefghijklmnopqrstuvwxyz";
        typeVirtualKeys(input);
        assertEquals(input, host.output.toString());
        assertFalse(host.shiftDown);
        for (Packet packet : host.packets) {
            if (packet.key != 0xa0 && packet.key != 0xa1) {
                assertEquals(0, packet.flags);
            }
        }
    }

    @Test
    public void virtualSymbolsAndDigits() {
        String input = "0123456789,;:!?.@%";
        typeVirtualKeys(input);
        assertEquals(input, host.output.toString());
    }

    @Test
    public void committedCharactersDoNotBecomeUsKeyChords() {
        String input = "azerty AZERTY qQwWmM éèçàù 0123456789,;:!?.@%€ê$£*µ";
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            InputConnection ime = createInputConnection();
            for (char c : input.toCharArray()) {
                ime.commitText(String.valueOf(c), 1);
            }
        });
        assertEquals(input, host.output.toString());
        assertEquals(0, host.packets.size() % 2);
        for (int i = 0; i < host.packets.size(); i += 2) {
            Packet down = host.packets.get(i);
            assertEquals(KeyboardPacket.KEY_DOWN, down.action);
            assertEquals(0, down.flags);
            assertEquals(new Packet(down.key, KeyboardPacket.KEY_UP, down.modifiers, down.flags),
                    host.packets.get(i + 1));
        }
    }

    @Test
    public void shortcutKeepsItsPositionOnRepeatAndRelease() {
        KeyEvent down = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A, 0,
                KeyEvent.META_CTRL_ON, 0, 0, KeyEvent.FLAG_SOFT_KEYBOARD);
        assertTrue(game.handleKeyDown(down));
        assertTrue(game.handleKeyDown(KeyEvent.changeTimeRepeat(down, 2, 1)));
        assertTrue(game.handleKeyUp(new KeyEvent(1, 3, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A,
                0, 0, 0, 0, KeyEvent.FLAG_SOFT_KEYBOARD)));
        assertEquals(2, host.packets.size());
        assertEquals(new Packet('Q', KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, (byte) 0),
                host.packets.get(0));
        assertEquals('Q', host.packets.get(1).key);
        assertEquals(KeyboardPacket.KEY_UP, host.packets.get(1).action);
    }

    @Test
    public void physicalKeyboardAndNavigationUseExistingPath() {
        KeyEvent physical = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A,
                0, 0, 12345, 16, 0, InputDevice.SOURCE_KEYBOARD);
        assertFalse(keyboard.handleKeyEvent(physical, (byte) 0));
        KeyEvent gamepad = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A,
                0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_GAMEPAD);
        assertFalse(keyboard.handleKeyEvent(gamepad, (byte) 0));
        for (int code : new int[]{KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL,
                KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_SPACE}) {
            KeyEvent down = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, code, 0,
                    0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD);
            assertFalse(keyboard.handleKeyEvent(down, (byte) 0));
        }
        assertTrue(host.packets.isEmpty());
    }

    @Test
    public void disabledModeKeepsOriginalKeyCodes() throws Exception {
        set("azertyKeyboard", null);
        typeVirtualKeys("az");
        assertEquals('A', host.packets.get(0).key);
        assertEquals('Z', host.packets.get(2).key);
    }

    @Test
    public void multipleCharactersSentOnce() {
        String text = "à chaque fois";
        KeyEvent event = new KeyEvent(1, text, KeyCharacterMap.VIRTUAL_KEYBOARD, 0);
        assertFalse(keyboard.handleKeyEvent(KeyEvent.changeAction(
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A), KeyEvent.ACTION_MULTIPLE), (byte) 0));
        assertTrue(game.onKey(null, event.getKeyCode(), event));
        assertEquals(text, host.output.toString());
        assertTrue(host.packets.isEmpty());
    }

    @Test
    public void compositionForCedillaUsesFrenchKeyAndClearsBuffer() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            InputConnection ime = createInputConnection();
            ime.setComposingText("c", 1);
            ime.commitText("ç", 1);
            ime.setComposingText("ç", 1);
            ime.finishComposingText();
            ime.finishComposingText();
            ime.commitText("a", 1);
        });
        assertEquals("çça", host.output.toString());
        assertEquals(6, host.packets.size());
        assertEquals('9', host.packets.get(0).key);
    }

    @Test
    public void doNotSendMultipleCharactersWhenInputIsNotGrabbed() throws Exception {
        set("grabbedInput", false);
        assertFalse(game.handleSoftKeyboardCharacter('a'));
        KeyEvent event = new KeyEvent(1, "texte local", KeyCharacterMap.VIRTUAL_KEYBOARD, 0);
        assertFalse(game.onKey(null, event.getKeyCode(), event));
        assertEquals("", host.output.toString());
        assertTrue(host.packets.isEmpty());
    }

    @Test
    public void controlShortcutUsesOriginalPunctuationKey() {
        KeyEvent control = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT);
        KeyEvent period = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PERIOD);
        assertTrue(game.handleKeyDown(control));
        assertFalse(game.handleSoftKeyboardCharacter('.'));
        assertTrue(game.handleKeyDown(period));
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(period, KeyEvent.ACTION_UP)));
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(control, KeyEvent.ACTION_UP)));
        assertEquals(4, host.packets.size());
        assertEquals(new Packet(0xbe, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL,
                MoonBridge.SS_KBE_FLAG_NON_NORMALIZED), host.packets.get(1));
        assertEquals(new Packet(0xbe, KeyboardPacket.KEY_UP, KeyboardPacket.MODIFIER_CTRL,
                MoonBridge.SS_KBE_FLAG_NON_NORMALIZED), host.packets.get(2));
        assertTrue(game.handleSoftKeyboardCharacter('a'));
    }

    @Test
    public void newPressAfterMissingReleaseDoesNotLeaveDigitHeld() {
        KeyEvent digit = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2);
        KeyEvent at = new KeyEvent(2, 2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0,
                KeyEvent.META_SHIFT_ON, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD);
        assertTrue(game.handleKeyDown(digit));
        assertTrue(game.handleKeyDown(at));
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(at, KeyEvent.ACTION_UP)));
        assertEquals("2@", host.output.toString());
        assertEquals(2, host.packets.size());
        assertEquals(new Packet('2', KeyboardPacket.KEY_UP, KeyboardPacket.MODIFIER_SHIFT, (byte) 0),
                host.packets.get(1));
    }

    @Test
    public void repeatedTextDoesNotGenerateOrphanedKeyUp() {
        KeyEvent down = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0,
                KeyEvent.META_SHIFT_ON, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD);
        assertTrue(game.handleKeyDown(down));
        assertTrue(game.handleKeyDown(KeyEvent.changeTimeRepeat(down, 2, 1)));
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(down, KeyEvent.ACTION_UP)));
        assertEquals("@@", host.output.toString());
        assertTrue(host.packets.isEmpty());
    }

    @Test
    public void losingFocusReleasesHeldKeyOnlyOnce() throws Exception {
        set("inputCaptureProvider", new InputCaptureProvider() {});
        KeyEvent down = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(new char[]{'a'})[0];
        assertTrue(game.handleKeyDown(down));
        game.onWindowFocusChanged(false);
        assertEquals(2, host.packets.size());
        assertEquals(new Packet('Q', KeyboardPacket.KEY_UP, (byte) 0, (byte) 0), host.packets.get(1));
        game.onWindowFocusChanged(true);
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(down, KeyEvent.ACTION_UP)));
        assertEquals(2, host.packets.size());
        typeVirtualKeys("a");
        assertEquals("aa", host.output.toString());
    }

    @Test
    public void virtualKeyWithoutSourceUsesFrenchPosition() {
        KeyEvent down = new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A);
        assertTrue(game.handleKeyDown(down));
        assertTrue(game.handleKeyUp(KeyEvent.changeAction(down, KeyEvent.ACTION_UP)));
        assertEquals("a", host.output.toString());
    }
}
