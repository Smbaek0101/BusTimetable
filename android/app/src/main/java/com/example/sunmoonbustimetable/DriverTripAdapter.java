package com.example.sunmoonbustimetable;

import android.content.Context;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
final class DriverTripAdapter extends ArrayAdapter<String> {

    private static final int TEXT_COLOR = 0xFF202A3A;

    DriverTripAdapter(Context context, String[] trips) {
        super(context, android.R.layout.simple_spinner_item, trips);
        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = super.getView(position, convertView, parent);
        styleText(view, false);
        return view;
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        View view = super.getDropDownView(position, convertView, parent);
        styleText(view, true);
        return view;
    }

    private void styleText(View view, boolean dropDown) {
        if (!(view instanceof TextView)) return;
        TextView textView = (TextView) view;
        textView.setTextColor(TEXT_COLOR);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        if (!dropDown) {
            /** 선택된 항목은 Spinner 자체 패딩(16dp)만 사용 */
            textView.setPadding(0, 0, 0, 0);
        }
    }
}
