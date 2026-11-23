package com.example.sunmoonbustimetable;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.Selection;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;

/**
 * 앱 안 두벌식 한글 자판 (기기에 한국어 키보드가 없어도 한글 입력).
 * 한글 / 영어 / 숫자·기호 세 가지 배열, ⇧(쌍자음·대문자), ⌫(길게 누르면 계속 지움), ↵(줄바꿈), ⌄(자판 닫기).
 * PC 키보드도 받음: 한글 모드에서 영문 자판 위치 그대로 두벌식 입력, 오른쪽 Alt(한/영) 또는 Shift+Space 로 한/영 전환.
 */
public class HangulKeypad extends LinearLayout {

    private enum Mode { KOREAN, ENGLISH, SYMBOL }

    private static final String[] KO = {"ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final String[] KO_SHIFT = {"ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"};
    private static final String[] EN = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[] SYM = {"1234567890", "@#₩%&*-+()", "!?'\":;/~"};
    // PC 키보드 영문 위치 → 두벌식 자모
    private static final String QWERTY = "qwertyuiopasdfghjklzxcvbnm";
    private static final String QWERTY_JAMO = "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔㅁㄴㅇㄹㅎㅗㅓㅏㅣㅋㅌㅊㅍㅠㅜㅡ";

    private final HangulAutomaton automaton = new HangulAutomaton();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText target;
    private Mode mode = Mode.KOREAN;
    private boolean shift;
    // 입력칸에서 지금 조합 중인 글자 위치 (길이 0 = 없음)
    private int composeStart;
    private int composeLength;
    private OnBackPressedCallback backCallback;

    public HangulKeypad(Context context) {
        super(context);
        init();
    }

    public HangulKeypad(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setOrientation(VERTICAL);
        setBackgroundColor(Color.parseColor("#D9DFE8"));
        int pad = dp(4);
        setPadding(pad, pad, pad, pad);
        build();
    }

    private EditText[] fields = new EditText[0];

    /** 입력칸(여러 개 가능)에 연결: 입력칸을 누르면 자판이 뜨고, PC 키보드 입력도 자판이 처리 */
    @SuppressLint("ClickableViewAccessibility")
    void attach(EditText... editTexts) {
        fields = editTexts;
        if (target == null && editTexts.length > 0) target = editTexts[0];
        for (EditText editText : editTexts) {
            editText.setShowSoftInputOnFocus(false);
            editText.setOnFocusChangeListener((v, hasFocus) -> {
                if (hasFocus) {
                    if (target != editText) finishComposing();   // 다른 칸으로 옮기면 조합 끝
                    target = editText;
                    show();
                } else {
                    finishComposing();
                    // 다른 연결된 칸으로 옮긴 것이 아니면 자판 닫기
                    post(() -> {
                        for (EditText f : fields) if (f.hasFocus()) return;
                        hide();
                    });
                }
            });
            editText.setOnClickListener(v -> {
                target = editText;
                show();
            });
            editText.setOnKeyListener((v, keyCode, event) -> onHardwareKey(keyCode, event));
        }

        // 뒤로 가기: 자판이 떠 있으면 자판만 닫음
        if (getContext() instanceof ComponentActivity) {
            backCallback = new OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    hide();
                }
            };
            ((ComponentActivity) getContext()).getOnBackPressedDispatcher().addCallback(backCallback);
        }
    }

    void show() {
        setVisibility(VISIBLE);
        if (backCallback != null) backCallback.setEnabled(true);
    }

    void hide() {
        finishComposing();
        setVisibility(GONE);
        if (backCallback != null) backCallback.setEnabled(false);
        if (target != null && target.hasFocus()) target.clearFocus();
    }

    @Override
    protected void onDetachedFromWindow() {
        // 다른 탭으로 바뀌면 이 화면이 사라짐 → 뒤로 가기 처리도 해제
        if (backCallback != null) backCallback.remove();
        handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    // ------------------------------------------------------------------
    // 자판 그리기
    // ------------------------------------------------------------------

    private void build() {
        removeAllViews();
        String[] rows = mode == Mode.KOREAN ? (shift ? KO_SHIFT : KO) : mode == Mode.ENGLISH ? EN : SYM;
        addView(row(rows[0], null, null));
        addView(row(rows[1], null, null));
        String shiftLabel = mode == Mode.SYMBOL ? "" : (shift ? "⬆" : "⇧");
        addView(row(rows[2], shiftLabel, "⌫"));

        LinearLayout bottom = newRow();
        bottom.addView(key(mode == Mode.SYMBOL ? (lastLetterMode == Mode.ENGLISH ? "ABC" : "가나다") : "?123", 1.4f, true,
                v -> setMode(mode == Mode.SYMBOL ? lastLetterMode : Mode.SYMBOL)));
        bottom.addView(key(mode == Mode.ENGLISH ? "한글" : "영어", 1.2f, true,
                v -> setMode(mode == Mode.ENGLISH ? Mode.KOREAN : Mode.ENGLISH)));
        bottom.addView(key(",", 0.9f, false, v -> insertOther(",")));
        bottom.addView(key("띄어쓰기", 3.6f, false, v -> insertOther(" ")));
        bottom.addView(key(".", 0.9f, false, v -> insertOther(".")));
        bottom.addView(key("↵", 1.2f, true, v -> insertOther("\n")));
        bottom.addView(key("⌄", 1.0f, true, v -> hide()));
        addView(bottom);
    }

    private Mode lastLetterMode = Mode.KOREAN;

    private void setMode(Mode next) {
        finishComposing();
        if (next != Mode.SYMBOL) lastLetterMode = next;
        mode = next;
        shift = false;
        build();
    }

    private LinearLayout row(String keys, String left, String right) {
        LinearLayout row = newRow();
        if (left != null && !left.isEmpty()) {
            row.addView(key(left, 1.5f, true, v -> {
                shift = !shift;
                build();
            }));
        }
        for (int i = 0; i < keys.length(); i++) {
            final char c = keys.charAt(i);
            row.addView(key(String.valueOf(c), 1f, false, v -> onKey(c)));
        }
        if (right != null) row.addView(backspaceKey());
        return row;
    }

    private LinearLayout newRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, dp(48)));
        return row;
    }

    private TextView key(String label, float weight, boolean special, OnClickListener click) {
        TextView key = new TextView(getContext());
        key.setText(label);
        key.setGravity(Gravity.CENTER);
        key.setTextColor(Color.parseColor("#202A3A"));
        key.setTextSize(TypedValue.COMPLEX_UNIT_SP, label.length() > 1 ? 14 : 20);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(special ? "#B9C3D3" : "#FFFFFF"));
        bg.setCornerRadius(dp(6));
        key.setBackground(bg);
        LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, weight);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        key.setLayoutParams(lp);
        key.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            click.onClick(v);
        });
        return key;
    }

    /** ⌫: 한 번 누르면 한 글자(조합 중이면 자모 하나), 길게 누르면 계속 지움 */
    @SuppressLint("ClickableViewAccessibility")
    private TextView backspaceKey() {
        TextView key = key("⌫", 1.5f, true, v -> { });
        key.setOnClickListener(null);
        Runnable repeat = new Runnable() {
            @Override
            public void run() {
                backspace();
                handler.postDelayed(this, 70);
            }
        };
        key.setOnTouchListener((v, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                backspace();
                handler.postDelayed(repeat, 450);
            } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                handler.removeCallbacks(repeat);
            }
            return true;
        });
        return key;
    }

    // ------------------------------------------------------------------
    // 입력 처리
    // ------------------------------------------------------------------

    private void onKey(char c) {
        if (mode == Mode.KOREAN) {
            typeJamo(c);
        } else {
            insertOther(String.valueOf(mode == Mode.ENGLISH && shift ? Character.toUpperCase(c) : c));
        }
        if (shift) {   // ⇧ 는 한 글자만
            shift = false;
            build();
        }
    }

    /** 입력칸의 조합 중 글자가 그대로 있는지 (사용자가 커서를 옮겼거나 글이 바뀌면 조합을 끝냄) */
    private boolean compositionIntact(Editable text) {
        if (composeLength == 0 || !automaton.isComposing()) return false;
        int sel = Selection.getSelectionStart(text);
        int end = composeStart + composeLength;
        return sel == end && Selection.getSelectionEnd(text) == end && end <= text.length()
                && text.subSequence(composeStart, end).toString().equals(automaton.current());
    }

    private void typeJamo(char c) {
        if (target == null) return;
        Editable text = target.getText();
        if (text == null) return;
        int start;
        int end;
        if (compositionIntact(text)) {
            start = composeStart;
            end = composeStart + composeLength;
        } else {
            automaton.reset();
            start = Math.max(0, Selection.getSelectionStart(text));
            end = Math.max(start, Selection.getSelectionEnd(text));
        }
        HangulAutomaton.Result r = automaton.type(c);
        text.replace(start, end, r.commit + r.composing);
        composeStart = start + r.commit.length();
        composeLength = r.composing.length();
        Selection.setSelection(text, composeStart + composeLength);
    }

    /** 한글이 아닌 글자(띄어쓰기, 문장부호, 영어, 숫자, 줄바꿈): 조합을 끝내고 커서 자리에 넣음 */
    private void insertOther(String s) {
        if (target == null) return;
        finishComposing();
        if ("\n".equals(s) && (target.getInputType() & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) == 0) {
            // 한 줄 입력칸: 줄바꿈 대신 다음 칸으로 (마지막 칸이면 자판 닫기)
            View next = target.focusSearch(View.FOCUS_DOWN);
            if (next instanceof EditText && java.util.Arrays.asList(fields).contains(next)) next.requestFocus();
            else hide();
            return;
        }
        Editable text = target.getText();
        if (text == null) return;
        int start = Math.max(0, Selection.getSelectionStart(text));
        int end = Math.max(start, Selection.getSelectionEnd(text));
        text.replace(start, end, s);
        Selection.setSelection(text, start + s.length());
    }

    private void backspace() {
        if (target == null) return;
        Editable text = target.getText();
        if (text == null) return;
        if (compositionIntact(text)) {
            HangulAutomaton.Result r = automaton.backspace();
            text.replace(composeStart, composeStart + composeLength, r.composing);
            composeLength = r.composing.length();
            if (composeLength == 0) automaton.reset();
            Selection.setSelection(text, composeStart + composeLength);
            return;
        }
        finishComposing();
        int start = Math.max(0, Selection.getSelectionStart(text));
        int end = Math.max(start, Selection.getSelectionEnd(text));
        if (start != end) {
            text.delete(start, end);
        } else if (start > 0) {
            text.delete(start - 1, start);
        }
    }

    private void finishComposing() {
        automaton.reset();
        composeLength = 0;
    }

    /** PC 키보드 (에뮬레이터): 한글 모드면 영문 위치 그대로 두벌식으로 조합 */
    private boolean onHardwareKey(int keyCode, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            // 한/영 키 등은 떼는 이벤트도 먹어서 다른 동작이 일어나지 않게 함
            return isLanguageKey(keyCode);
        }
        show();
        if (isLanguageKey(keyCode) || (keyCode == KeyEvent.KEYCODE_SPACE && event.isShiftPressed())) {
            setMode(mode == Mode.KOREAN ? Mode.ENGLISH : Mode.KOREAN);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            backspace();
            return true;
        }
        if (event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed()) return false;
        int unicode = event.getUnicodeChar();
        if (mode == Mode.KOREAN && keyCode >= KeyEvent.KEYCODE_A && keyCode <= KeyEvent.KEYCODE_Z) {
            char letter = (char) ('a' + (keyCode - KeyEvent.KEYCODE_A));
            char jamo = QWERTY_JAMO.charAt(QWERTY.indexOf(letter));
            if (event.isShiftPressed()) {
                int shifted = "ㅂㅈㄷㄱㅅㅐㅔ".indexOf(jamo);
                if (shifted >= 0) jamo = "ㅃㅉㄸㄲㅆㅒㅖ".charAt(shifted);
            }
            typeJamo(jamo);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_ENTER) {
            insertOther("\n");
            return true;
        }
        if (unicode != 0 && !Character.isISOControl(unicode)) {
            insertOther(String.valueOf((char) unicode));
            return true;
        }
        finishComposing();   // 방향키 등: 조합을 끝내고 기본 동작(커서 이동)
        return false;
    }

    private static boolean isLanguageKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_ALT_RIGHT || keyCode == KeyEvent.KEYCODE_LANGUAGE_SWITCH
                || keyCode == KeyEvent.KEYCODE_KANA || keyCode == KeyEvent.KEYCODE_EISU
                || keyCode == KeyEvent.KEYCODE_HENKAN || keyCode == KeyEvent.KEYCODE_MUHENKAN;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
