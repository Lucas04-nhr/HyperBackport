// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import io.github.libxposed.service.HookedTarget;
import io.github.libxposed.service.XposedService;
import java.util.Map;

/** The text file in a log export. It is in English, whatever the language of the app. */
final class DiagnosticReport {
    private DiagnosticReport() {}

    /** Blocks: asks the framework. */
    static String create(App app) {
        StringBuilder out = new StringBuilder();
        AboutInfo about = AboutInfo.load(app);
        line(out, "App", about.versionText());
        line(out, "Commit", about.commit);
        line(out, "Device", Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")");
        line(out, "Android", Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
        line(out, "HyperOS", HookSupportKt.systemProperty("ro.mi.os.version.name"));
        line(out, "Build", Build.DISPLAY);

        ModuleStatus status = ModuleStatus.read(app);
        line(out, "Module", status.state);
        line(out, "Framework", status.framework);
        XposedService service = app.service();
        if (service != null) {
            try {
                line(out, "Framework API", service.getApiVersion());
                line(out, "Scope", service.getScope());
                for (HookedTarget target : service.getRunningTargets()) {
                    line(out, "Hooked process", target.getProcessName() + " " + target.getState()
                            + " (" + target.getLoadedVersionCode() + ")");
                }
            } catch (RuntimeException e) {
                line(out, "Framework query", e);
            }
        }

        out.append("\nApps\n");
        for (ScopeApplication target : ScopeApplication.values()) {
            line(out, target.getPackageName(), version(app, target.getPackageName()));
        }
        line(out, HyperLightClient.PACKAGE, version(app, HyperLightClient.PACKAGE));

        out.append("\nSettings\n");
        line(out, "Enabled features", app.enabledFeatures());
        line(out, "Shared with the hooks", app.getConnected());
        line(out, "All", app.getSettings());

        out.append("\nChecks\n");
        for (Map.Entry<Troubleshooting.Step, Troubleshooting.State> check
                : Troubleshooting.evaluate(TroubleshootActivity.facts(app)).entrySet()) {
            line(out, check.getKey().name(), check.getValue());
        }
        return out.toString();
    }

    private static String version(App app, String packageName) {
        try {
            PackageInfo info = app.getPackageManager().getPackageInfo(packageName, 0);
            return info.versionName + " (" + info.getLongVersionCode() + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "not installed";
        }
    }

    private static void line(StringBuilder out, String label, Object value) {
        out.append(label).append(": ").append(value).append('\n');
    }
}
