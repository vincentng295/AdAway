package org.adaway.util;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/**
 * Tells whether one of the app's activities is on screen. Android blocks activity starts from the background, so
 * the Magic V2Ray model uses it to choose between an activity intent and a broadcast.
 */
public final class AppForeground {
    private static volatile int started;

    private AppForeground() {
    }

    /** Call once from {@link Application#onCreate()}. */
    public static void init(Application application) {
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity activity) {
                started++;
            }

            @Override
            public void onActivityStopped(Activity activity) {
                started--;
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    public static boolean isForeground() {
        return started > 0;
    }
}
