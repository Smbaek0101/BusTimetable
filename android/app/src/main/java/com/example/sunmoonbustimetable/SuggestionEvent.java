package com.example.sunmoonbustimetable;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

/**
 * 건의 탭: 내용을 적고 [건의 보내기] → 서버에 건의(INQUIRY) 게시글로 등록 (작성자: 익명).
 * 등록된 건의는 관리자 프로그램 [게시글 관리]에서 확인한다.
 */
final class SuggestionEvent {

    private static final int TITLE_LENGTH = 30;   // 건의 화면에는 제목 칸이 없으므로 내용 첫 줄 앞부분을 제목으로 사용
    private static final int MAX_CONTENT = 2000;

    void setup(View screen) {
        EditText content = screen.findViewById(R.id.suggestion_content);
        Button submit = screen.findViewById(R.id.suggestion_submit);
        Context context = screen.getContext();
        // 앱 안 한글 자판 (기기에 한국어 키보드가 없어도 입력 가능)
        HangulKeypad keypad = screen.findViewById(R.id.suggestion_keypad);
        keypad.attach(content);

        submit.setOnClickListener(v -> {
            String text = content.getText().toString().trim();
            if (text.isEmpty()) {
                content.setError(context.getString(R.string.suggestion_empty));
                content.requestFocus();
                return;
            }
            if (text.length() > MAX_CONTENT) {
                content.setError(context.getString(R.string.suggestion_too_long, MAX_CONTENT));
                content.requestFocus();
                return;
            }

            submit.setEnabled(false);
            submit.setText(R.string.suggestion_sending);
            PostRepository.createPost(PostRepository.SERVER_INQUIRY, makeTitle(text), text, new DataCallback<Integer>() {
                @Override
                public void onSuccess(Integer postId) {
                    submit.setEnabled(true);
                    submit.setText(R.string.suggestion_submit);
                    content.setText("");
                    keypad.hide();
                    hideKeyboard(content);
                    Toast.makeText(context, R.string.suggestion_sent, Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(Exception error) {
                    submit.setEnabled(true);
                    submit.setText(R.string.suggestion_submit);
                    Toast.makeText(context, context.getString(R.string.suggestion_failed,
                            String.valueOf(error.getMessage())), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    /** 내용 첫 줄의 앞 30자 → 제목 */
    private static String makeTitle(String text) {
        String first = text.split("\\R", 2)[0].trim();
        return first.length() > TITLE_LENGTH ? first.substring(0, TITLE_LENGTH) + "…" : first;
    }

    private static void hideKeyboard(View view) {
        InputMethodManager imm = view.getContext().getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        view.clearFocus();
    }
}
