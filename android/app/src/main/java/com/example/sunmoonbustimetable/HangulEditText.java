package com.example.sunmoonbustimetable;

import android.content.Context;
import android.util.AttributeSet;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.appcompat.widget.AppCompatEditText;

/**
 * 앱 안 한글 자판(HangulKeypad)으로만 입력받는 입력칸.
 * 시스템 키보드(IME)를 연결하지 않으므로 기기에 한국어 키보드가 없어도 한글을 쓸 수 있고,
 * PC 키보드(에뮬레이터) 입력도 자판이 받아서 두벌식으로 조합한다.
 */
public class HangulEditText extends AppCompatEditText {

    public HangulEditText(Context context) {
        super(context);
        init();
    }

    public HangulEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public HangulEditText(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setShowSoftInputOnFocus(false);   // 눌러도 시스템 키보드를 띄우지 않음
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        return null;   // 시스템 키보드와 연결하지 않음 (PC 키 입력은 key 이벤트로 자판이 받음)
    }
}
