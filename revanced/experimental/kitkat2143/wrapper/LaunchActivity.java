package me.hegelty.kitkatwrapper;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.Log;

import java.util.Locale;

public final class LaunchActivity extends Activity {
    private static String tag(Locale locale) {
        return locale.getLanguage() + "-" + locale.getCountry();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Locale locale = Locale.KOREA;
        Locale.setDefault(locale);
        Configuration config = new Configuration(getResources().getConfiguration());
        config.setLocale(locale);
        Locale resourceLocale = createConfigurationContext(config).getResources().getConfiguration().locale;
        Log.i("KitKatWrapper", "onCreate default=" + tag(Locale.getDefault()) + " resource=" + tag(resourceLocale));
        Intent splash = new Intent(Intent.ACTION_MAIN);
        splash.addCategory(Intent.CATEGORY_LAUNCHER);
        splash.setComponent(new ComponentName(getPackageName(), "kr.co.millie.eink.SplashActivity"));
        startActivity(splash);
        finish();
    }
}
