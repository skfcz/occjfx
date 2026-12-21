package de.cadoculus.occjfx.fx.demo;

import javafx.application.Application;

/** Entry point of the curves and surfaces demo from the class path (JavaFX refuses an Application main class there). */
public final class GeometryLauncher {

    private GeometryLauncher() {
    }

    public static void main(String[] args) {
        Application.launch(GeometryDemoApp.class, args);
    }
}
