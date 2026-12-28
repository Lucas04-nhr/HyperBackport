// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lucas04-nhr

package top.lucas04.hyperbackport;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SignalReportTest {
    @Test
    public void keepsOnlyTheKnownValues() {
        String output = "Default data subId setting: 2\n"
                + "Dual-SIM style setting: null\n"
                + "  Logical SIM slot 0: subId=1\n"
                + "activeDataSubId=2\n"
                + "  2026-12-28T20:53:42.937180 - updateDefaultSubId: iccId=123 defaultSubId=1\n"
                + "      mActiveMobileDataSubscription=2\n"
                + "      - NetworkController.MobileSignalController(2) -----\n"
                + "      Current State: connected=true,level=4,iconGroup=IconGroup(4G),dataSim=true,"
                + "carrierId=1networkName=Carrier,networkNameData=Carrier,roaming=false\n"
                + "    SystemUI TableSection START: NetworkController.MobileSignalController(2)\n"
                + "      - NetworkController.WifiSignalController -----\n"
                + "      Current State: connected=true,level=3,ssid=\"Home\"\n";
        assertEquals("Default data subId setting: 2\n"
                + "Dual-SIM style setting: null\n"
                + "Logical SIM slot 0: subId=1\n"
                + "activeDataSubId=2\n"
                + "mActiveMobileDataSubscription=2\n"
                + "System UI, subId 2: connected=true level=4 iconGroup=IconGroup(4G) dataSim=true roaming=false\n",
                SignalReport.format(output));
    }

    @Test
    public void saysWhenThereIsNothing() {
        assertEquals("No data\n", SignalReport.format("Can't find service: isub\n"));
    }
}
