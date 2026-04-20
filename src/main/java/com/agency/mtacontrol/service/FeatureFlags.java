package com.agency.mtacontrol.service;

/**
 * Runtime feature flags read from system properties. Used as a diagnostic
 * kill-switch so we can isolate background services when the UI freezes or
 * hangs on startup.
 *
 * <p>Launch with {@code -Dmtacontrol.disableTeamFeatures=true} to skip all
 * cross-machine sync, audit tip recording, alert evaluation, scheduled
 * exports, and session heartbeats. The UI still works — only the shared
 * admin/team visibility layer is turned off.
 */
public final class FeatureFlags {

    private FeatureFlags() {}

    /** All background services that push/pull S3 or run periodic FX work. */
    public static boolean teamFeaturesDisabled() {
        return Boolean.getBoolean("mtacontrol.disableTeamFeatures");
    }
}
