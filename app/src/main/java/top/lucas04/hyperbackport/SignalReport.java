// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The state of the SIM cards for the diagnostic report: the one used for data, and what the system UI
 * knows about each. The output of dumpsys also names carriers and networks, so only known values are kept.
 * No Android imports, so the JVM unit tests cover it.
 */
final class SignalReport {
    /** Needs root. The style is 1 for stacked, 0 for side by side and null when it was never chosen. */
    static final String COMMAND = "echo \"Default data subId setting: $(settings get global multi_sim_data_call)\"; "
            + "echo \"Dual-SIM style setting: $(settings get system " + StackedSignalSettingsHooksKt.STACKED_STYLE_SETTING + ")\"; "
            + "dumpsys isub | grep -E 'Logical SIM slot|SubId='; "
            + "dumpsys activity service com.android.systemui/.SystemUIService NetworkController"
            + " | grep -E 'mActiveMobileDataSubscription|SignalController|Current State'; true";

    private static final Pattern PLAIN = Pattern.compile(
            "(?:Default data subId|Dual-SIM style) setting: -?\\w+"
                    + "|Logical SIM slot \\d+: subId=-?\\d+"
                    + "|(?:default|defaultData|activeData)SubId=-?\\d+"
                    + "|mActiveMobileDataSubscription=-?\\d+");
    private static final Pattern CONTROLLER = Pattern.compile("- NetworkController\\.(\\w+)(?:\\((-?\\d+)\\))? -+");
    private static final Pattern VALUE = Pattern.compile(
            "(?<![A-Za-z])(connected|enabled|level|iconGroup|dataSim|dataConnected|roaming|isDefault|airplaneMode|isInService)"
                    + "=(IconGroup\\([^)]*\\)|\\w+)");

    private SignalReport() {}

    /** Picks the lines for the report out of the output of {@link #COMMAND}. */
    static String format(String output) {
        StringBuilder out = new StringBuilder();
        String subscription = null;
        for (String raw : output.split("\n")) {
            String line = raw.trim();
            Matcher controller = CONTROLLER.matcher(line);
            if (controller.matches()) {
                subscription = "MobileSignalController".equals(controller.group(1)) ? controller.group(2) : null;
            } else if (PLAIN.matcher(line).matches()) {
                out.append(line).append('\n');
            } else if (subscription != null && line.startsWith("Current State: ")) {
                out.append("System UI, subId ").append(subscription).append(':');
                Matcher value = VALUE.matcher(line);
                while (value.find()) out.append(' ').append(value.group());
                out.append('\n');
                subscription = null;
            }
        }
        return out.length() == 0 ? "No data\n" : out.toString();
    }
}
