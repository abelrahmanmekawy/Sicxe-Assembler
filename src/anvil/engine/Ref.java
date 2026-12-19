package anvil.engine;

/** A pending reference: everything needed to rebuild one item once its target address is known. */
public record Ref(int addr, int line, Kind kind, int opcode, int n, int i, int x) {
    public enum Kind { F3, F4, F6, WORD }

    /** Half-byte relocation mask of an item of this kind that holds a final address (R6). */
    public int mask() {
        return switch (kind) { case F4 -> 0x01F; case F6 -> 0x00F; case WORD -> 0x03F; case F3 -> 0x000; };
    }
}
