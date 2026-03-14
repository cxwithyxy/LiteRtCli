package com.example.litert;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

/**
 * Placeholder CLI entry point for the LiteRT Java runner.
 *
 * Usage idea (to be implemented):
 *   java -jar litert-java-cli.jar --model path/to/model.tflite --input input.bin --output output.bin
 */
public final class Main {

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || Arrays.asList(args).contains("--help")) {
            printUsage();
            return;
        }

        Path modelPath = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--model":
                    if (i + 1 < args.length) {
                        modelPath = Paths.get(args[++i]);
                    }
                    break;
                default:
                    // Future: handle --input / --output etc.
                    break;
            }
        }

        if (modelPath == null) {
            System.err.println("Missing --model argument.\n");
            printUsage();
            return;
        }

        if (!Files.exists(modelPath)) {
            System.err.println("Model file not found: " + modelPath);
            return;
        }

        System.out.println("[LiteRT] Placeholder CLI setup complete.");
        System.out.println("Model path: " + modelPath.toAbsolutePath());
        System.out.println("Next step: wire up TensorFlow Lite Interpreter.");
    }

    private static void printUsage() {
        System.out.println("LiteRT Java CLI (prototype)\n" +
                "Usage: java -jar litert-java-cli.jar --model path/to/model.tflite [options]\n" +
                "Options to be added: --input, --output, --threads, etc.");
    }
}
