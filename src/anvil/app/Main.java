package anvil.app;

import anvil.engine.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Command line:  java -jar anvil.jar [gui] | assemble FILE | FILE. */
public final class Main {
    public static final String VERSION = "1.0";

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static String usage() {
        return """
            Anvil %s - one-pass SIC/XE assembler (formats 1-6)

            usage:
              java -jar anvil.jar                    open the workbench in your browser
              java -jar anvil.jar gui [FILE]         the same, with FILE loaded
              java -jar anvil.jar FILE [options]     assemble FILE and write the three files
              java -jar anvil.jar pack FILE --student NAME
                                                   build the submission archive (outputs + source + report)

            options:
              -o, --out DIR        output folder (default: outputs)
              --student NAME       text used in the file names (default: student)
              --archive NAME       name of the zip and of its top folder for the pack command
              --sep none|space|caret   field separator inside records (default: none, packed like TESTFW_obj.txt)
              --no-rearrange       skip R1, assemble the source as written
              --quiet              print only errors
              --port N             port of the workbench (default 8470)
              --no-browser         do not open a browser window
              --window             open the workbench in an app-style window when Edge or Chrome is found
              -h, --help           this text
            """.formatted(VERSION);
    }

    public static String readText(Path path) throws IOException {
        byte[] raw = Files.readAllBytes(path);
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException e) {
            return new String(raw, Charset.forName("windows-1252"));
        }
    }

    static int run(String[] args) {
        String file = null, out = "outputs", student = "student", sep = "none", archive = null;
        boolean gui = false, rearrange = true, quiet = false, browser = true, window = false, pack = false;
        int port = 8470;
        try {
            for (int k = 0; k < args.length; k++) {
                String a = args[k];
                switch (a) {
                    case "gui" -> gui = true;
                    case "pack" -> pack = true;
                    case "-o", "--out" -> out = args[++k];
                    case "--student" -> student = args[++k];
                    case "--sep" -> sep = args[++k];
                    case "--archive" -> archive = args[++k];
                    case "--port" -> port = Integer.parseInt(args[++k]);
                    case "--no-rearrange" -> rearrange = false;
                    case "--quiet" -> quiet = true;
                    case "--no-browser" -> browser = false;
                    case "--window" -> window = true;
                    case "-h", "--help" -> { System.out.print(usage()); return 0; }
                    default -> {
                        if (a.startsWith("-")) { System.err.println("unknown option " + a + "\n" + usage()); return 2; }
                        file = a;
                    }
                }
            }
        } catch (RuntimeException e) {
            System.err.println("bad command line: " + e.getMessage() + "\n" + usage());
            return 2;
        }
        if (file == null && pack) { System.err.println("pack needs a source file\n" + usage()); return 2; }
        if (file == null) gui = true;
        if (pack) {
            try { String arc = archive == null ? student + "_submission" : archive; return Pack.run(file, student, sep, Pack.projectRoot(), arc); }
            catch (IOException e) { System.err.println("cannot build the archive: " + e.getMessage()); return 2; }
        }

        if (gui) {
            try {
                String preload = file == null ? null : readText(Path.of(file));
                Server.serve(port, file == null ? null : Path.of(file).getFileName().toString(), preload, browser, window);
                return 0;
            } catch (IOException e) {
                System.err.println("cannot start the workbench: " + e.getMessage());
                return 2;
            }
        }

        String source;
        try { source = readText(Path.of(file)); }
        catch (IOException e) { System.err.println("cannot read " + file + ": " + e.getMessage()); return 2; }

        Assembly asm = Assembly.of(source, sep, rearrange);
        String base = Path.of(file).getFileName().toString();
        String stem = base.contains(".") ? base.substring(0, base.lastIndexOf('.')) : base;
        try {
            Path dir = Path.of(out);
            Files.createDirectories(dir);
            Map<String, String> files = outputs(asm, stem, student);
            for (Map.Entry<String, String> e : files.entrySet()) {
                Files.writeString(dir.resolve(e.getKey()), e.getValue(), StandardCharsets.UTF_8);
                if (!quiet) System.out.println("wrote " + dir.resolve(e.getKey()));
            }
        } catch (IOException e) {
            System.err.println("cannot write the output files: " + e.getMessage());
            return 2;
        }
        for (OnePass.Problem p : asm.problems())
            System.out.printf("ERROR line %d (source line %d): %s%n", p.line(), p.orig(), p.text());
        System.out.println(asm.problems().size() + " error(s)");
        return asm.problems().isEmpty() ? 0 : 1;
    }

    /** The three required files, in the order of the specification. */
    public static LinkedHashMap<String, String> outputs(Assembly asm, String stem, String student) {
        LinkedHashMap<String, String> m = new LinkedHashMap<>();
        m.put(stem + "_" + student + "_obj.txt", asm.objectText());
        m.put(stem + "_" + student + "_trace.txt", asm.traceText());
        m.put(stem + "_" + student + "_rearranged.txt", asm.rearrangedText());
        return m;
    }
}
