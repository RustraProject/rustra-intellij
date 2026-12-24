package org.rustraproject.intellij;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CommandFixture {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "block" -> {
                Files.writeString(Path.of("started"), Long.toString(ProcessHandle.current().pid()));
                Thread.sleep(120_000);
            }
            case "flood" -> {
                System.out.write(new byte[150_000]);
                System.out.flush();
            }
            case "echo" -> {
                if (System.in.read() != -1) System.exit(3);
                System.err.write(new byte[200_000]);
                System.out.write(("فروشگاه " + args[1]).getBytes(StandardCharsets.UTF_8));
                System.exit(1);
            }
            default -> throw new IllegalArgumentException();
        }
    }
}
