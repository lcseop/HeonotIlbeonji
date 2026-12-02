package com.heonotilbeonji.admin;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

final class SmsTemplateSettings {
    static void open(Activity activity) {
        String[] drafts = {PickupSms.template(activity, false), PickupSms.template(activity, true)};
        int[] selected = {0};
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int gap = AdminPlanner.dp(activity, 16);
        body.setPadding(gap, gap / 2, gap, gap);
        Spinner method = new Spinner(activity);
        method.setContentDescription("문자 수거 방식");
        method.setAdapter(new ArrayAdapter<>(activity, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"대면 수거 문자", "비대면 수거 문자"}));
        body.addView(method);
        TextView info = new TextView(activity);
        info.setText("수거 방식별 문구를 저장할 수 있습니다. 날짜·요일·성함은 신청서 내용으로 자동 입력됩니다.");
        info.setTextSize(13);
        info.setPadding(0, gap / 2, 0, gap / 2);
        body.addView(info);
        EditText editor = new EditText(activity);
        editor.setContentDescription("접수 확인 문자 내용");
        editor.setGravity(android.view.Gravity.TOP);
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setMinLines(5);
        editor.setMaxLines(8);
        editor.setTextSize(16);
        editor.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PickupSms.TEMPLATE_LIMIT)});
        editor.setText(drafts[0]);
        body.addView(editor, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout inserts = new LinearLayout(activity);
        for (String marker : new String[]{"{날짜}", "{요일}", "{성함}"}) {
            Button button = new Button(activity);
            button.setText(marker);
            button.setAllCaps(false);
            button.setOnClickListener(v -> {
                int start = Math.max(0, editor.getSelectionStart());
                int end = Math.max(0, editor.getSelectionEnd());
                editor.getText().replace(Math.min(start, end), Math.max(start, end), marker);
                editor.requestFocus();
            });
            inserts.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        }
        body.addView(inserts);
        TextView previewLabel = new TextView(activity);
        previewLabel.setText("미리보기 · 예시 신청서 기준");
        previewLabel.setTextColor(Color.rgb(100, 122, 140));
        previewLabel.setPadding(0, gap, 0, gap / 2);
        body.addView(previewLabel);
        TextView preview = new TextView(activity);
        preview.setTextSize(15);
        preview.setTextColor(Color.rgb(24, 51, 78));
        body.addView(preview);
        Runnable updatePreview = () -> {
            drafts[selected[0]] = editor.getText().toString();
            try {
                JSONObject example = new JSONObject().put("name", "홍길동").put("phone", "01000000000")
                        .put("date", "2026-12-03")
                        .put("pickupMethod", selected[0] == 0 ? "대면 수거" : "비대면 수거");
                preview.setText(PickupSms.draft(example, drafts[selected[0]]).getStringExtra("sms_body"));
            } catch (Exception error) { preview.setText(""); }
        };
        editor.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { updatePreview.run(); }
            public void afterTextChanged(Editable s) {}
        });
        method.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selected[0] = position;
                editor.setText(drafts[position]);
                editor.setSelection(editor.length());
                updatePreview.run();
            }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        updatePreview.run();
        TextView error = new TextView(activity);
        error.setTextColor(Color.rgb(179, 38, 30));
        body.addView(error);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("접수 확인 문자 설정")
                .setView(scroll).setNegativeButton("취소", null)
                .setNeutralButton("기본 문구", null).setPositiveButton("저장", null).create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(activity).setTitle("기본 문구로 되돌릴까요?")
                    .setMessage("현재 선택한 수거 방식의 문구만 되돌립니다. 저장을 눌러야 적용됩니다.")
                    .setNegativeButton("취소", null).setPositiveButton("되돌리기", (confirm, which) ->
                        editor.setText(PickupSms.defaultTemplate(selected[0] == 1))).show());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                try {
                    if (!PickupSms.saveTemplates(activity, drafts[0], drafts[1])) {
                        error.setText("저장하지 못했습니다. 다시 시도해 주세요.");
                        return;
                    }
                    dialog.dismiss();
                    Toast.makeText(activity, "접수 확인 문자 문구를 저장했습니다.", Toast.LENGTH_SHORT).show();
                } catch (IllegalArgumentException invalid) { error.setText(invalid.getMessage()); }
            });
            if (dialog.getWindow() != null) {
                dialog.getWindow().setLayout(Math.min(AdminPlanner.dp(activity, 600),
                                activity.getResources().getDisplayMetrics().widthPixels - AdminPlanner.dp(activity, 24)),
                        Math.min(AdminPlanner.dp(activity, 720),
                                (int) (activity.getResources().getDisplayMetrics().heightPixels * .9f)));
                dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        });
        dialog.show();
    }
}
