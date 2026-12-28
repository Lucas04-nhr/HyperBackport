// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr
// Adapted from Onboarding.java of Hyper eSIM.

package top.lucas04.hyperbackport;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.util.List;
import java.util.Set;
import top.lucas04.hyperbackport.InfoPageActivity.Section;

/**
 * The first-run pages: what they say and whether the user agreed to the legal and privacy
 * statement. {@link MainActivity} opens {@link OnboardingActivity} until then, so the app makes no
 * network request before. The hooks do not check the agreement; withdrawing it turns their
 * switches off.
 */
final class Onboarding {
    /** The wizard's start page. */
    static final int STEP_START = 0;
    static final int STEP_WELCOME = 1;
    static final int STEP_LEGAL = 2;
    static final int STEP_SETUP = 3;
    /** The wizard's finish page. */
    static final int STEP_DONE = 4;

    /** Raise it when the statement changes in a way users have to agree to again. */
    private static final int STATEMENT_VERSION = 1;
    private static final String PREFS = "onboarding";
    private static final String KEY_ACCEPTED_VERSION = "accepted_statement_version";
    /** The features that were on when the agreement was withdrawn; absent otherwise. */
    private static final String KEY_FEATURES = "features_before_withdrawal";

    private Onboarding() {}

    static boolean isAccepted(Context context) {
        return prefs(context).getInt(KEY_ACCEPTED_VERSION, 0) >= STATEMENT_VERSION;
    }

    static void accept(Context context) {
        prefs(context).edit().putInt(KEY_ACCEPTED_VERSION, STATEMENT_VERSION).apply();
    }

    /**
     * Withdraws the agreement, turns all features off and closes the app; the next start shows the
     * first-run pages again. The hooks read the switches while they run, so this needs neither root
     * nor a restart. A message says when the features could not be turned off.
     */
    static void withdraw(Activity activity) {
        App app = (App) activity.getApplication();
        UpdateChecker.cancelDownload(activity);
        new Thread(() -> {
            prefs(app).edit().remove(KEY_ACCEPTED_VERSION).commit();
            // Still there when the app could not restore the features since the last withdrawal
            if (!prefs(app).contains(KEY_FEATURES)) {
                prefs(app).edit().putStringSet(KEY_FEATURES, app.enabledFeatures()).commit();
            }
            boolean off = app.turnOffFeatures();
            new Handler(Looper.getMainLooper()).post(() -> {
                Toast.makeText(app, off ? R.string.consent_withdrawn : R.string.consent_withdrawn_hooks_on,
                        Toast.LENGTH_LONG).show();
                for (ActivityManager.AppTask task : app.getSystemService(ActivityManager.class).getAppTasks()) {
                    task.finishAndRemoveTask();
                }
            });
        }, "HyperBackport-Withdraw").start();
    }

    /** Turns the features on again that were on before, once the user has agreed again. */
    static void restoreFeatures(App app) {
        SharedPreferences prefs = prefs(app);
        if (!prefs.contains(KEY_FEATURES) || !isAccepted(app)) return;
        app.turnOnFeatures(prefs.getStringSet(KEY_FEATURES, Set.of()));
        prefs.edit().remove(KEY_FEATURES).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String title(Context context, int step) {
        return context.getString(step == STEP_LEGAL ? R.string.legal_title
                : step == STEP_SETUP ? R.string.onboarding_setup_title : R.string.onboarding_welcome_title);
    }

    /** The cards of the welcome and setup steps. */
    static List<Section> sections(Context context, int step) {
        if (step == STEP_SETUP) {
            return List.of(
                    section(context, R.string.onboarding_scope_title, R.string.onboarding_scope_text),
                    section(context, R.string.onboarding_restart_title, R.string.onboarding_restart_text),
                    section(context, R.string.onboarding_versions_title, R.string.onboarding_versions_text));
        }
        return List.of(
                section(context, R.string.onboarding_about_title, R.string.onboarding_about_text),
                section(context, R.string.onboarding_need_title, R.string.onboarding_need_text),
                section(context, R.string.onboarding_original_title, R.string.onboarding_original_text));
    }

    /** The legal and privacy statement; the About page shows it too ({@link LegalActivity}). */
    static List<Section> legal(Context context) {
        return List.of(
                section(context, R.string.legal_independent_title, R.string.legal_independent_text),
                section(context, R.string.legal_risk_title, R.string.legal_risk_text),
                section(context, R.string.legal_services_title, R.string.legal_services_text),
                section(context, R.string.legal_license_title, R.string.legal_license_text),
                section(context, R.string.privacy_device_title, R.string.privacy_device_text),
                section(context, R.string.privacy_network_title, R.string.privacy_network_text),
                section(context, R.string.privacy_permissions_title, R.string.privacy_permissions_text),
                section(context, R.string.privacy_contact_title, R.string.privacy_contact_text));
    }

    private static Section section(Context context, int title, int text) {
        return new Section(context.getString(title)).note(context.getString(text));
    }
}
