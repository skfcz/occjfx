package de.cadoculus.occjfx.fx.demo;

import javafx.application.Application;

/** Entry point of the axes demo from the class path (JavaFX refuses an Application main class there). */
public final class AxesLauncher {

    private AxesLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(AxesDemoApp.class, args);
    }
}
