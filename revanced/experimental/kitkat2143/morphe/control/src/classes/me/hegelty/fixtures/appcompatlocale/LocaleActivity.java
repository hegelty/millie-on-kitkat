package me.hegelty.fixtures.appcompatlocale;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import androidx.appcompat.app.LocaleFixtureBridge;
import java.util.Locale;

public final class LocaleActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Log.i("AppCompatControl", "calling AppCompat Api21Impl");
        String tag = LocaleFixtureBridge.readTag(Locale.KOREA);
        TextView view = new TextView(this);
        view.setText(tag);
        setContentView(view);
        Log.i("AppCompatControl", "tag=" + tag);
    }
}
