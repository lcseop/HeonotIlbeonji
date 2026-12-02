package com.heonotilbeonji.admin;
import android.app.Dialog;
import android.content.Intent;
import android.view.View;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;
import android.app.AlertDialog;
import android.os.Looper;
import android.widget.EditText;
import android.widget.Spinner;
import android.view.ViewGroup;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,35})
public class PickupSmsTest {
    @Test public void savedTemplatesRenderPerMethodAndSurviveActivityRecreation() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            assertTrue(PickupSms.saveTemplates(activity, "{날짜} ({요일}) {성함} 대면 접수",
                    "{날짜} ({요일}) 비대면 접수\n차량번호 805저3054 등록 부탁드립니다."));
            String body = PickupSms.draft(activity, request("2026-01-05", "비대면 수거")).getStringExtra("sms_body");
            assertEquals("1월 5일 (월요일) 비대면 접수\n차량번호 805저3054 등록 부탁드립니다.", body);
            controller.recreate();
            assertEquals("1월 5일 (월요일) 홍길동 대면 접수",
                    PickupSms.draft(controller.get(), request("2026-01-05", "대면 수거")).getStringExtra("sms_body"));
        }
    }
    @Test public void editingCancelAndSwitchKeepSavedTemplatesUntilSave() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            SmsTemplateSettings.open(activity);
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            EditText editor = find(dialog.getWindow().getDecorView(), EditText.class);
            Spinner method = find(dialog.getWindow().getDecorView(), Spinner.class);
            editor.setText("{성함}님 {날짜} 접수 완료");
            method.setSelection(1); shadowOf(Looper.getMainLooper()).idle();
            editor.setText("비대면 문자 {요일}");
            method.setSelection(0); shadowOf(Looper.getMainLooper()).idle();
            assertEquals("{성함}님 {날짜} 접수 완료", editor.getText().toString());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(PickupSms.defaultTemplate(false), PickupSms.template(activity, false));
            SmsTemplateSettings.open(activity);
            dialog = ShadowAlertDialog.getLatestAlertDialog();
            editor = find(dialog.getWindow().getDecorView(), EditText.class);
            shadowOf(Looper.getMainLooper()).idle();
            editor.setText("저장한 문구 {날짜}");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("저장한 문구 {날짜}", PickupSms.template(activity, false));
        }
    }
    @Test public void blankTemplateCannotOverwriteSavedMessageAndNamesAreNotRecursivelyExpanded() throws Exception {
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            try { PickupSms.saveTemplates(activity, " ", "비대면"); fail("Empty template saved"); }
            catch (IllegalArgumentException expected) {}
            assertEquals(PickupSms.defaultTemplate(false), PickupSms.template(activity, false));
            JSONObject item = request("2026-01-05", "대면 수거").put("name", "{요일}$고객");
            assertEquals("{요일}$고객 월요일", PickupSms.draft(item, "{성함} {요일}").getStringExtra("sms_body"));
        }
    }
    private static <T extends View> T find(View view, Class<T> type) {
        if (type.isInstance(view)) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) {
                T result = find(group.getChildAt(i), type);
                if (result != null) return result;
            }
        }
        return null;
    }
    private JSONObject request(String date,String method)throws Exception {
        return new JSONObject().put("id","sms-test").put("name","홍길동").put("phone","010-1234-5678")
            .put("date",date).put("pickupMethod",method).put("status","new");
    }
    @Test public void preparesBothMethodsAndRecipientWithoutSending()throws Exception {
        for(String method:new String[]{"대면 수거","비대면 수거"}) {
            Intent intent=PickupSms.draft(request("2026-01-05",method));
            assertEquals(Intent.ACTION_SENDTO,intent.getAction());
            assertEquals("smsto:01012345678",intent.getData().toString());
            String prefix="대면 수거".equals(method)?"1월 5일 (월요일) 수거":"1월 5일 (월요일) 비대면 수거";
            assertEquals(prefix+" 확인 및 접수 완료되었습니다. 희망일 전에 코스 시간이 정해지면 문자 드리겠습니다. 궁금한 점이 있으시면 이 번호로 문자나 전화 부탁 드리겠습니다. 감사합니다~~",intent.getStringExtra("sms_body"));
        }
    }
    @Test public void missingAndInvalidDatesOrMethodsAreNotUsedInConfirmation()throws Exception {
        for(JSONObject item:new JSONObject[]{request("","대면 수거"),request("2026-02-30","대면 수거"),request("2026-10-15","")}) {
            try {PickupSms.draft(item);fail("Invalid confirmation should not open a draft");}catch(IllegalArgumentException expected){}
        }
    }
    @Test public void tappingSmsInDetailsOpensTheMatchingDraftAndPreservesStatus()throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();JSONObject item=request("2026-10-15","비대면 수거");
            var show=MainActivity.class.getDeclaredMethod("showDetail",JSONObject.class);show.setAccessible(true);show.invoke(activity,item);
            Dialog dialog=ShadowDialog.getLatestDialog();View root=dialog.getWindow().getDecorView();
            View sms=PlannerInteractionTest.description(root,"문자 보내기");assertNotNull(sms);sms.performClick();
            Intent intent=shadowOf(activity).getNextStartedActivity();
            assertEquals(Intent.ACTION_SENDTO,intent.getAction());
            assertEquals("smsto:01012345678",intent.getData().toString());
            assertEquals("10월 15일 (목요일) 비대면 수거 확인 및 접수 완료되었습니다. 희망일 전에 코스 시간이 정해지면 문자 드리겠습니다. 궁금한 점이 있으시면 이 번호로 문자나 전화 부탁 드리겠습니다. 감사합니다~~",intent.getStringExtra("sms_body"));
            assertEquals("new",item.getString("status"));
            dialog.dismiss();
        }
    }
    @Test public void settingsIncludeLockStarInstructionsAndInstallationLink()throws Exception {
        try(var controller=Robolectric.buildActivity(MainActivity.class).setup()) {
            var activity=controller.get();var help=MainActivity.class.getDeclaredMethod("showLockWidgetHelp");help.setAccessible(true);help.invoke(activity);
            android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            android.widget.TextView message=dialog.findViewById(android.R.id.message);
            assertTrue(message.getText().toString().contains("LockStar"));
            assertTrue(message.getText().toString().contains("헌옷일번지 신청 목록"));
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(android.os.Looper.getMainLooper()).idle();
            Intent intent=shadowOf(activity).getNextStartedActivity();
            assertEquals("https://galaxystore.samsung.com/detail/com.samsung.android.goodlock",intent.getData().toString());
        }
    }
}
