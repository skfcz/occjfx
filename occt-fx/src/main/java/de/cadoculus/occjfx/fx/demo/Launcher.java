package de.cadoculus.occjfx.fx.demo;

import javafx.application.Application;

/** Entry point for running the demo from the class path (JavaFX refuses an Application main class there). */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(OcctDemoApp.class, args);
    }
}
