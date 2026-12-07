package me.crema.releaseprobe;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Observe a real form submission from the foreground e-ink app on a disposable emulator. */
public final class LoginProbe extends Instrumentation {
    private static final String MILLIE = "kr.co.millie.eink";
    private String version;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        version = arguments.getString("version");
        start();
    }

    private static AccessibilityNodeInfo find(UiAutomation automation, String id) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) return null;
        List<AccessibilityNodeInfo> matches = root.findAccessibilityNodeInfosByViewId(id);
        if (matches.size() != 1) return null;
        return matches.get(0);
    }

    private String submit(UiAutomation automation) {
        AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        AtomicBoolean rejectedToast = new AtomicBoolean();
        AtomicBoolean networkError = new AtomicBoolean();
        automation.setOnAccessibilityEventListener(event -> {
            if (event.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
                    || !MILLIE.contentEquals(String.valueOf(event.getPackageName()))) return;
            String message = event.getText().toString();
            if (message.contains("비밀번호를 확인해주세요")) rejectedToast.set(true);
            if (message.contains("통신 오류") || message.contains("네트워크")) networkError.set(true);
        });
        try {
            AccessibilityNodeInfo button = find(automation, MILLIE + ":id/button_login");
            if (button == null || !MILLIE.contentEquals(String.valueOf(button.getPackageName()))
                    || !"로그인".contentEquals(String.valueOf(button.getText())) || !button.isEnabled()
                    || !button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                throw new IllegalStateException("enabled login button unavailable");
            }
            // Registration precedes the single click. No request is retried.
            long deadline = SystemClock.elapsedRealtime() + 45000;
            while (SystemClock.elapsedRealtime() < deadline) {
                if (networkError.get()) throw new IllegalStateException("app reported a network error");
                if ("2.4.0.0".equals(version) && rejectedToast.get()) return "invalid-credentials-toast";
                if ("2.1.0.0".equals(version)) {
                    AccessibilityNodeInfo message = find(automation, "android:id/message");
                    if (message != null && MILLIE.contentEquals(String.valueOf(message.getPackageName()))
                            && String.valueOf(message.getText()).contains("계정 정보가 없습니다")) {
                        return "unknown-account-dialog";
                    }
                }
                SystemClock.sleep(250);
            }
            throw new IllegalStateException("expected account rejection was not observed");
        } finally {
            automation.setOnAccessibilityEventListener(null);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            result.putString("observed", submit(getUiAutomation()));
            finish(Activity.RESULT_OK, result);
        } catch (RuntimeException failure) {
            result.putString("failure", failure.getMessage());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
