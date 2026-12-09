/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;

/**
 * Finds the app's own files (definitions, lessons, icons). Normally they are inside the jar or
 * next to the compiled classes. When a single class is run from the IDE (NetBeans "Run File"),
 * the build does not copy them, so this also looks in the source folder.
 */
public final class Res {

    private Res() {
    }

    /** @param path like "/protocollab/defs/can.json" */
    public static URL url(String path) {
        URL u = Res.class.getResource(path);
        if (u != null) {
            return u;
        }
        File f = sourceFile(path);
        try {
            return f == null ? null : f.toURI().toURL();
        } catch (IOException e) {
            return null;
        }
    }

    public static InputStream stream(String path) {
        InputStream in = Res.class.getResourceAsStream(path);
        if (in != null) {
            return in;
        }
        File f = sourceFile(path);
        try {
            return f == null ? null : new FileInputStream(f);
        } catch (IOException e) {
            return null;
        }
    }

    private static File sourceFile(String path) {
        String rel = path.startsWith("/") ? path.substring(1) : path;
        // the project folder: the working directory, or above the classes folder (build/classes)
        File[] starts = {new File(System.getProperty("user.dir", ".")), classesDir()};
        for (File start : starts) {
            for (File d = start; d != null; d = d.getParentFile()) {
                File f = new File(new File(d, "src"), rel);
                if (f.isFile()) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * A folder of the project (such as examples/captures), searched from the working directory and
     * from where the classes are, upwards; or next to the jar. Null if there is none.
     */
    public static File folder(String rel) {
        File[] starts = {new File(System.getProperty("user.dir", ".")), classesDir()};
        for (File start : starts) {
            for (File d = start; d != null; d = d.getParentFile()) {
                File f = new File(d, rel);
                if (f.isDirectory()) {
                    return f;
                }
            }
        }
        return null;
    }

    private static File classesDir() {
        try {
            URL u = Res.class.getProtectionDomain().getCodeSource().getLocation();
            return u == null ? null : new File(u.toURI());
        } catch (Exception e) {
            return null;
        }
    }
}
