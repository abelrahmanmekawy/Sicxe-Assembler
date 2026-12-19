package anvil.engine;

import java.util.*;

/** A small relocating loader.  The tests use it, and so does the interface's loader view. */
public final class Relocator {
    private Relocator() {}

    public record Program(String name, int start, int length, int entry, List<int[]> meta, List<String> digits) {}

    public static Program parse(String object, String sep) {
        String name = ""; int start = 0, length = 0, entry = 0;
        List<int[]> meta = new ArrayList<>();
        List<String> digits = new ArrayList<>();
        for (String raw : object.split("\n")) {
            if (raw.isEmpty()) continue;
            String flat = sep.isEmpty() ? raw : raw.replace(sep, "");
            char kind = raw.charAt(0);
            if (kind == 'H') {
                String body = raw.substring(1 + sep.length());
                name = body.substring(0, 6).strip();
                String rest = sep.isEmpty() ? body.substring(6) : body.substring(6).replace(sep, "");
                start = Integer.parseInt(rest.substring(0, 6), 16);
                length = Integer.parseInt(rest.substring(6, 12), 16);
            } else if (kind == 'T') {
                int size = Integer.parseInt(flat.substring(7, 9), 16);
                meta.add(new int[]{Integer.parseInt(flat.substring(1, 7), 16), Integer.parseInt(flat.substring(9, 12), 16)});
                digits.add(flat.substring(12, 12 + size * 2));
            } else if (kind == 'E') entry = Integer.parseInt(flat.substring(1, 7), 16);
        }
        return new Program(name, start, length, entry, meta, digits);
    }

    /** Add the offset to the half-bytes the 12-bit mask marks (bit 0 is the last hex digit). */
    public static String relocate(String digits, int mask, int offset) {
        if (mask == 0) return digits;
        List<Integer> marked = new ArrayList<>();
        for (int bit = 11; bit >= 0; bit--)
            if ((mask >> bit & 1) == 1 && bit < digits.length()) marked.add(digits.length() - 1 - bit);
        StringBuilder field = new StringBuilder();
        for (int k : marked) field.append(digits.charAt(k));
        long width = 1L << (4 * marked.size());
        long value = (Long.parseLong(field.toString(), 16) + offset) % width;
        if (value < 0) value += width;
        String text = String.format("%0" + marked.size() + "X", value);
        char[] out = digits.toCharArray();
        for (int k = 0; k < marked.size(); k++) out[marked.get(k)] = text.charAt(k);
        return new String(out);
    }

    /** Load at the given address; later records overwrite earlier ones. */
    public static TreeMap<Integer, Integer> load(Program p, int at) {
        TreeMap<Integer, Integer> memory = new TreeMap<>();
        int offset = at - p.start();
        for (int r = 0; r < p.digits().size(); r++) {
            String d = relocate(p.digits().get(r), p.meta().get(r)[1], offset);
            for (int k = 0; k < d.length() / 2; k++) memory.put(p.meta().get(r)[0] + offset + k, Integer.parseInt(d.substring(2 * k, 2 * k + 2), 16));
        }
        return memory;
    }
}
