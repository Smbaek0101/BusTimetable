package com.example.sunmoonbustimetable;

import android.content.Context;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

/**
 * 서버 주소 변경 (시연 때 서버 PC 주소가 바뀌어도 다시 빌드하지 않도록).
 * 홈 화면 "선문대 셔틀" 제목, 로그인 화면 로고를 길게 누르면 열림.
 */
final class ServerAddressDialog {

    /** 주소를 바꾼 뒤 화면이 할 일 (예: 시간표 다시 불러오기) */
    interface OnChanged {
        void onChanged();
    }

    private ServerAddressDialog() {
    }

    static void show(Context context, OnChanged onChanged) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint(R.string.server_address_hint);
        input.setText(ServerConfig.getHost());
        input.setSelection(input.getText().length());

        FrameLayout box = new FrameLayout(context);
        int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.server_address_title)
                .setMessage(context.getString(R.string.server_address_message, ServerConfig.PORT))
                .setView(box)
                .setPositiveButton(R.string.server_address_save, null)
                .setNeutralButton(context.getString(R.string.server_address_default, ServerConfig.DEFAULT_HOST), null)
                .setNegativeButton(R.string.server_address_cancel, null)
                .create();

        dialog.setOnShowListener(d -> {
            // 저장: 형식이 틀리면 창을 닫지 않고 안내
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String host = input.getText().toString().trim();
                if (!ServerConfig.isValidHost(host)) {
                    input.setError(context.getString(R.string.server_address_invalid));
                    return;
                }
                apply(context, host, onChanged);
                dialog.dismiss();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                apply(context, ServerConfig.DEFAULT_HOST, onChanged);
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static void apply(Context context, String host, OnChanged onChanged) {
        boolean changed = !host.equals(ServerConfig.getHost());
        ServerConfig.setHost(context, host);
        if (changed) ShuttleClient.getInstance().changeServer();   // 기존 연결·기사 로그인 정리
        Toast.makeText(context, context.getString(R.string.server_address_saved, host, ServerConfig.PORT),
                Toast.LENGTH_SHORT).show();
        if (onChanged != null) onChanged.onChanged();
    }
}
