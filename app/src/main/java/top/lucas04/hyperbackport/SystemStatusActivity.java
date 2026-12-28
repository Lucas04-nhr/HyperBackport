// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr
// Adapted from DeviceStatusActivity.java of Hyper eSIM.

package top.lucas04.hyperbackport;

import android.os.Build;
import java.util.List;

/** The phone, the module and the versions of the apps that it changes; opened from the settings tab. */
public final class SystemStatusActivity extends InfoPageActivity {
    @Override
    String pageTitle() {
        return getString(R.string.row_status);
    }

    @Override
    List<Section> load() {
        ModuleStatus status = ModuleStatus.read((App) getApplication());
        String framework = status.framework == null ? getString(R.string.hooks_inactive) : status.framework;
        Section device = new Section(getString(R.string.section_device))
                .line(getString(R.string.info_device), Build.MANUFACTURER + " " + Build.MODEL, null, false)
                .line(getString(R.string.info_android),
                        getString(R.string.info_android_value, Build.VERSION.RELEASE, Build.VERSION.SDK_INT), null, true)
                .line(getString(R.string.info_build), Build.DISPLAY, null, true);
        Section module = new Section(getString(R.string.section_module))
                .line(getString(R.string.info_module), AboutInfo.versionName(this), null, true)
                .line(getString(R.string.info_framework), framework, null, false)
                .line(getString(R.string.info_hooks), getString(hooksText(status.state)),
                        status.state == ModuleStatus.State.ACTIVE, false);
        Section apps = new Section(getString(R.string.section_app_versions));
        for (RequiredVersion required : RequiredVersion.values()) {
            AppVersion installed = required.installed(getPackageManager());
            String version = installed == null ? getString(R.string.not_installed) : installed.toString();
            apps.line(getString(required.getApp().getTitle()),
                    getString(R.string.version_with_minimum, version, required.getMinimum().toString()),
                    required.isSupported(installed), true);
        }
        return List.of(device, module, apps.note(getString(R.string.app_versions_note)));
    }

    private static int hooksText(ModuleStatus.State state) {
        switch (state) {
            case INACTIVE:
                return R.string.hooks_inactive;
            case NOT_IN_SCOPE:
                return R.string.hooks_not_in_scope;
            case RESTART:
                return R.string.hooks_outdated;
            default:
                return R.string.hooks_current;
        }
    }
}
