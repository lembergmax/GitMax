package de.lembergmax.gitmax;

import android.app.Application;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;

import de.lembergmax.gitmax.crash.CrashEnvironment;
import de.lembergmax.gitmax.crash.CrashRecorder;
import de.lembergmax.gitmax.git.JgitEnvironment;
import de.lembergmax.gitmax.ui.common.Appearance;

import java.io.File;
import java.time.ZoneId;

/**
 * Einstiegspunkt der App. Richtet vor jeder Git-Nutzung die JGit-Umgebung ein und baut die
 * gemeinsam genutzten Bausteine.
 */
public final class GitMaxApplication extends Application {

    private static final String CRASH_DIRECTORY = "crash";

    private ServiceLocator services;

    @Override
    public void onCreate() {
        super.onCreate();
        // Zuerst, damit auch ein Absturz beim Start im Protokoll steht.
        final CrashRecorder crashes = new CrashRecorder(new File(getFilesDir(), CRASH_DIRECTORY),
                new CrashEnvironment(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, Build.VERSION.RELEASE,
                        Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.MODEL),
                ZoneId.systemDefault(), System::currentTimeMillis);
        crashes.install();
        JgitEnvironment.install(this);
        services = new ServiceLocator(this, crashes);
        // Vor der ersten Activity: Die Sperre muss mitzählen, wann die App zu sehen ist.
        registerActivityLifecycleCallbacks(services.appLock());
        Appearance.applyNightMode(services.settings().themeMode());
        // Vor dem ersten neuen Vorgang aufräumen, damit kein halber Klon einem neuen im Weg steht.
        services.io().execute(services::cleanUpInterruptedClones);
        // Was in der App passiert ist (auch ohne Vorgang, etwa ein Commit), zeigt das Widget beim Verlassen.
        ProcessLifecycleOwner.get().getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onStop(
                    @NonNull final LifecycleOwner owner
            ) {
                services.widgets().requestRefresh(() -> {
                });
            }
        });
    }

    ServiceLocator services() {
        return services;
    }
}
