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

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    private static AccessibilityNodeInfo awaitLoginButton(UiAutomation automation) {
        long deadline = SystemClock.elapsedRealtime() + 25000;
        String state = "no active window";
        while (SystemClock.elapsedRealtime() < deadline) {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null) {
                state = "active window: " + root.getPackageName();
                List<AccessibilityNodeInfo> matches =
                        root.findAccessibilityNodeInfosByViewId(MILLIE + ":id/button_login");
                if (matches.size() == 1) {
                    AccessibilityNodeInfo button = matches.get(0);
                    boolean expected = MILLIE.contentEquals(String.valueOf(button.getPackageName()))
                            && "로그인".contentEquals(String.valueOf(button.getText()));
                    if (expected && button.isEnabled() && button.isClickable()) return button;
                    state += ", identified=" + expected + ", enabled=" + button.isEnabled()
                            + ", clickable=" + button.isClickable();
                } else {
                    state += ", matching buttons=" + matches.size();
                }
            }
            SystemClock.sleep(250);
        }
        throw new IllegalStateException("Login control did not become ready: " + state);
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
            // Reporting view IDs is asynchronous. Wait for the actual enabled
            // form control before delivering the single submit action.
            AccessibilityNodeInfo button = awaitLoginButton(automation);
            if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                throw new IllegalStateException("The login control declined the click action");
            }
            // Registration precedes the single click. No request is retried.
            long deadline = SystemClock.elapsedRealtime() + 45000;
            while (SystemClock.elapsedRealtime() < deadline) {
                if (networkError.get()) throw new IllegalStateException("app reported a network error");
                if (rejectedToast.get()) return "invalid-credentials-toast";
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
