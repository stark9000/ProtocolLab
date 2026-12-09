/*
 * Protocol Lab - learn and design digital protocols on a virtual oscilloscope.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package protocollab;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import protocollab.model.Signature;

/**
 * Developer tool: signs the built-in definitions after you edit them by hand, so the app does not
 * report them as "changed outside Protocol Lab". Run it from the project folder:
 * <pre>java -cp build/classes:build/test/classes protocollab.SignDefinitions</pre>
 * (in NetBeans: right-click this file, Run File). Arguments: folders to sign (default
 * src/protocollab/defs and examples).
 */
public final class SignDefinitions {

    private SignDefinitions() {
    }

    public static void main(String[] args) throws Exception {
        String[] dirs = args.length > 0 ? args : new String[]{"src/protocollab/defs", "examples"};
        int n = 0;
        for (String d : dirs) {
            File[] files = new File(d).listFiles();
            if (files == null) {
                System.out.println("not a folder: " + d);
                continue;
            }
            for (File f : files) {
                if (!f.getName().endsWith(".json")) {
                    continue;
                }
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                if (Signature.check(text) == Signature.State.OK) {
                    continue;
                }
                Files.write(f.toPath(), Signature.sign(text).getBytes(StandardCharsets.UTF_8));
                System.out.println("signed " + f);
                n++;
            }
        }
        System.out.println(n + " file(s) signed");
    }
}
