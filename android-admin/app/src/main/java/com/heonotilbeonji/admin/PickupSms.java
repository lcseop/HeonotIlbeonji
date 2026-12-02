package com.heonotilbeonji.admin;
import android.content.Intent;
import android.content.Context;
import android.net.Uri;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;

final class PickupSms {
    private PickupSms() {}
    static final int TEMPLATE_LIMIT = 1000;
    private static final String PREFS = "pickup_sms_templates";
    static String defaultTemplate(boolean contactless) {
        return "{날짜} ({요일}) " + (contactless ? "비대면 " : "")
            + "수거 확인 및 접수 완료되었습니다. 희망일 전에 코스 시간이 정해지면 문자 드리겠습니다. 궁금한 점이 있으시면 이 번호로 문자나 전화 부탁 드리겠습니다. 감사합니다~~";
    }
    static String template(Context context, boolean contactless) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(contactless ? "contactless" : "face", defaultTemplate(contactless));
    }
    static boolean saveTemplates(Context context, String face, String contactless) {
        if (face.trim().isEmpty() || contactless.trim().isEmpty()
                || face.length() > TEMPLATE_LIMIT || contactless.length() > TEMPLATE_LIMIT)
            throw new IllegalArgumentException("대면·비대면 문구를 각각 1~1,000자 이내로 입력해 주세요.");
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("face", face).putString("contactless", contactless).commit();
    }
    static Intent draft(Context context, JSONObject item) {
        return draft(item, template(context, "비대면 수거".equals(item.optString("pickupMethod"))));
    }
    static Intent draft(JSONObject item) {
        return draft(item, defaultTemplate("비대면 수거".equals(item.optString("pickupMethod"))));
    }
    static Intent draft(JSONObject item, String template) {
        String day=item.optString("date"), method=item.optString("pickupMethod");
        if(!day.matches("\\d{4}-\\d{2}-\\d{2}") || !("대면 수거".equals(method)||"비대면 수거".equals(method)))
            throw new IllegalArgumentException("희망 날짜와 대면·비대면 수거 방식을 먼저 입력해 주세요.");
        String phone=item.optString("phone").replaceAll("[^0-9+]", "");
        if(phone.isEmpty()) throw new IllegalArgumentException("연락처를 먼저 입력해 주세요.");
        try {
            SimpleDateFormat parser=new SimpleDateFormat("yyyy-MM-dd",Locale.KOREA);parser.setLenient(false);parser.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            SimpleDateFormat format=new SimpleDateFormat("M월 d일",Locale.KOREA);format.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            SimpleDateFormat weekday=new SimpleDateFormat("EEEE",Locale.KOREA);weekday.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
            java.util.Date date=parser.parse(day);
            // Replace template markers in one pass so customer names cannot expand other markers.
            java.util.regex.Matcher markers=java.util.regex.Pattern.compile("\\{(날짜|요일|성함)\\}").matcher(template);
            StringBuffer rendered=new StringBuffer();
            while(markers.find()) {
                String value="날짜".equals(markers.group(1)) ? format.format(date) :
                    "요일".equals(markers.group(1)) ? weekday.format(date) : item.optString("name");
                markers.appendReplacement(rendered, java.util.regex.Matcher.quoteReplacement(value));
            }
            markers.appendTail(rendered);
            String body=rendered.toString();
            return new Intent(Intent.ACTION_SENDTO,Uri.fromParts("smsto",phone,null)).putExtra("sms_body",body);
        }catch(java.text.ParseException error){throw new IllegalArgumentException("희망 날짜를 확인해 주세요.");}
    }
}
