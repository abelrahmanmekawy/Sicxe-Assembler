package anvil.engine;

import java.util.*;

/**
 * Writes T records (R6).  An item is never split across records unless it is longer than a
 * whole record.  A record is closed when the next item is not contiguous, when it would not fit,
 * after any item whose relocation bit is 1, and whenever the assembler asks for a flush.
 */
public final class Tape {
    public static final int MAX_BYTES = 30;

    /** One T record. */
    public static final class Rec {
        public final int start;
        public final List<String> items = new ArrayList<>();
        public int mask;
        public final boolean correction;
        int bytes;

        Rec(int start, boolean correction) { this.start = start; this.correction = correction; }

        public int size() { return bytes; }
        public int end() { return start + bytes; }

        public String text(String sep) {
            StringBuilder b = new StringBuilder("T").append(sep).append(Codec.hex6(start)).append(sep)
                .append(String.format("%02X", bytes)).append(sep).append(String.format("%03X", mask));
            for (String it : items) b.append(sep).append(it);
            return b.toString();
        }

        public String digits() { return String.join("", items); }
    }

    private final List<Rec> done = new ArrayList<>();
    private Rec open;

    public List<Rec> done() { return done; }
    public Rec open() { return open; }

    public void flush() {
        if (open != null && !open.items.isEmpty()) done.add(open);
        open = null;
    }

    /** Add an ordinary item.  A non-zero mask closes the record right after the item. */
    public void put(int addr, byte[] data, int mask) {
        if (open != null && (open.end() != addr || open.bytes + data.length > MAX_BYTES)) flush();
        int off = 0;
        while (data.length - off > MAX_BYTES) {          // a very long BYTE or literal
            flush();
            Rec piece = new Rec(addr + off, false);
            piece.items.add(Codec.hex(Arrays.copyOfRange(data, off, off + MAX_BYTES)));
            piece.bytes = MAX_BYTES;
            done.add(piece);
            off += MAX_BYTES;
        }
        if (off > 0) { data = Arrays.copyOfRange(data, off, data.length); addr += off; }
        if (open == null) open = new Rec(addr, false);
        open.items.add(Codec.hex(data));
        open.bytes += data.length;
        if (mask != 0) { open.mask = mask; flush(); }
    }

    /** A correction record: always a record of its own. */
    public void fix(int addr, byte[] data, int mask) {
        flush();
        Rec r = new Rec(addr, true);
        r.items.add(Codec.hex(data));
        r.bytes = data.length;
        r.mask = mask;
        done.add(r);
    }
}
