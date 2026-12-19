package anvil.app;

import anvil.engine.Assembly;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import java.util.zip.*;

/**
 * "pack": builds the archive the course asks for.  It runs the assembler on the given file and zips
 * the three generated files together with the source code, README, build scripts and report.
 */
final class Pack {
    private Pack() {}

    static Path projectRoot() {
        try {
            Path jar = Path.of(Pack.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(jar) && jar.getParent() != null && jar.getParent().getFileName() != null
                    && jar.getParent().getFileName().toString().equals("dist")) return jar.getParent().getParent();
        } catch (Exception ignored) { /* use the working directory */ }
        return Path.of("").toAbsolutePath();
    }

    static int run(String file, String student, String sep, Path root, String archive) throws IOException {
        Path outZip = Path.of(archive + ".zip");
        String source = Main.readText(Path.of(file));
        Assembly asm = Assembly.of(source, sep, true);
        String base = Path.of(file).getFileName().toString();
        String stem = base.contains(".") ? base.substring(0, base.lastIndexOf('.')) : base;
        String top = archive + "/";
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(outZip))) {
            for (Map.Entry<String, String> e : Main.outputs(asm, stem, student).entrySet()) put(z, top + e.getKey(), e.getValue().getBytes(StandardCharsets.UTF_8));
            put(z, top + base, source.getBytes(StandardCharsets.UTF_8));
            if (Files.exists(root.resolve("README.md"))) put(z, top + "README.md", Files.readAllBytes(root.resolve("README.md")));
            Path report = root.resolve("docs/Report.pdf");
            if (Files.exists(report)) put(z, top + "Report.pdf", Files.readAllBytes(report));
            for (String name : List.of("README.md", "build.sh", "build.bat", "anvil.sh", "anvil.bat", "run-tests.sh", "run-tests.bat"))
                if (Files.exists(root.resolve(name))) put(z, top + "source/" + name, Files.readAllBytes(root.resolve(name)));
            for (String dir : List.of("src", "tests", "examples", "docs", "dist", "outputs")) {
                Path d = root.resolve(dir);
                if (!Files.isDirectory(d)) continue;
                try (Stream<Path> walk = Files.walk(d)) {
                    for (Path p : walk.filter(Files::isRegularFile).sorted().collect(Collectors.toList()))
                        put(z, top + "source/" + root.relativize(p).toString().replace('\\', '/'), Files.readAllBytes(p));
                }
            }
        }
        System.out.println("wrote " + outZip + "  (" + asm.problems().size() + " error(s) reported by the assembler)");
        return 0;
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }
}
