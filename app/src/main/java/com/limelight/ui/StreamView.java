package com.limelight.ui;

import android.annotation.TargetApi;
import android.content.Context;
import android.text.Editable;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

public class StreamView extends SurfaceView {
    private double desiredAspectRatio;
    private InputCallbacks inputCallbacks;
    private TextListener textListener;

    public void setDesiredAspectRatio(double aspectRatio) {
        this.desiredAspectRatio = aspectRatio;
    }

    public void setInputCallbacks(InputCallbacks callbacks) {
        this.inputCallbacks = callbacks;
    }

    public StreamView(Context context) {
        super(context);
    }

    public StreamView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public StreamView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public StreamView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // If no fixed aspect ratio has been provided, simply use the default onMeasure() behavior
        if (desiredAspectRatio == 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }

        // Based on code from: https://www.buzzingandroid.com/2012/11/easy-measuring-of-custom-views-with-specific-aspect-ratio/
        int widthSize = MeasureSpec.getSize(widthMeasureSpec);
        int heightSize = MeasureSpec.getSize(heightMeasureSpec);

        int measuredHeight, measuredWidth;
        if (widthSize > heightSize * desiredAspectRatio) {
            measuredHeight = heightSize;
            measuredWidth = (int)(measuredHeight * desiredAspectRatio);
        } else {
            measuredWidth = widthSize;
            measuredHeight = (int)(measuredWidth / desiredAspectRatio);
        }

        setMeasuredDimension(measuredWidth, measuredHeight);
    }

    public interface TextListener {
        void onText(CharSequence text);
    }

    public void setTextListener(TextListener listener) {
        textListener = listener;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        if (textListener == null) {
            return super.onCreateInputConnection(outAttrs);
        }

        // Keep Android's non-editor behavior, but capture committed text
        // before the fallback connection turns it into US key chords (e.g. ç into Alt+C).
        outAttrs.inputType = EditorInfo.TYPE_NULL;
        return new BaseInputConnection(this, false) {
            private boolean sendCommittedText(CharSequence text) {
                if (text.length() == 0 || (text.length() == 1 &&
                        (Character.isISOControl(text.charAt(0)) || Character.isSurrogate(text.charAt(0))))) {
                    return false;
                }
                textListener.onText(text);
                return true;
            }

            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                if (text == null) {
                    return false;
                }
                Editable buffer = getEditable();
                // Only bypass the normal replacement if the commit replaces the entire buffer.
                boolean replacesAll = buffer.length() == 0 || (getComposingSpanStart(buffer) == 0 &&
                        getComposingSpanEnd(buffer) == buffer.length());
                if (replacesAll && sendCommittedText(text)) {
                    if (buffer.length() != 0) {
                        super.commitText("", newCursorPosition);
                    }
                    return true;
                }
                return super.commitText(text, newCursorPosition);
            }

            @Override
            public boolean finishComposingText() {
                Editable buffer = getEditable();
                if (sendCommittedText(buffer)) {
                    buffer.clear();
                }
                return super.finishComposingText();
            }
        };
    }

    @Override
    public boolean onKeyPreIme(int keyCode, KeyEvent event) {
        // This callbacks allows us to override dumb IME behavior like when
        // Samsung's default keyboard consumes Shift+Space.
        if (inputCallbacks != null) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (inputCallbacks.handleKeyDown(event)) {
                    return true;
                }
            }
            else if (event.getAction() == KeyEvent.ACTION_UP) {
                if (inputCallbacks.handleKeyUp(event)) {
                    return true;
                }
            }
        }

        return super.onKeyPreIme(keyCode, event);
    }

    public interface InputCallbacks {
        boolean handleKeyUp(KeyEvent event);
        boolean handleKeyDown(KeyEvent event);
    }
}
