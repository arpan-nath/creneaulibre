package com.creneaulibre.backend.config;

/** Ends the JVM for real. Not a component on purpose: only BackendApplication.main registers it, never a test. */
public final class SystemExit implements ApplicationExit {

    @Override
    public void exit(int code) {
        System.exit(code);
    }

    @Override
    public void halt(int code) {
        Runtime.getRuntime().halt(code);
    }
}
