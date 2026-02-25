package com.agency.mtacontrol;

/**
 * Launcher class for the MTA Control Center application.
 * This class is required for jpackage to work properly with JavaFX applications.
 * It serves as a non-JavaFX entry point that delegates to the main application.
 */
public class Launcher {

    public static void main(String[] args) {
        MtaControlApp.main(args);
    }
}
