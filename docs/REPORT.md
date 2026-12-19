# Anvil: a one-pass SIC/XE assembler with formats 1 to 6

Project report, Team 3.
| Name | ID |
| --- | --- |
| Karim Ahmed | 241000436 |
| Mohamed Wael | 241003030 |
| Abdelrahman Mekawy | 241003018 |
| Mahmoud Eskandarany | 241002587 |

## 1. Summary
Anvil reads a SIC/XE source file, rearranges it (R1), assembles the rearranged text in **one pass** and writes the object program, a line-by-line trace and the rearranged source. It supports the four standard formats, the new format 5 (`ADDK`, `SUBK`) and format 6 (`&` prefix, 16-bit direct address), literals with pools at `LTORG` and `END`, forward references with dummy zeros and correction T records, and the half-byte relocation mask of R6.
It is written in Java 17 with no external library. A built-in web server gives a graphical **workbench** (the first bonus): the whole pass can be replayed, and every instruction is shown as its bit fields. The project is delivered before 8 December 2026 (the second bonus). The object file it produces for the course file TESTFW.txt is identical, character for character, to the reference object file supplied with the project.
| Deliverable | Where |
| --- | --- |
| Source code and README | `src/`, `tests/`, `README.md`, `build.sh`, `build.bat` |
| Object file for TESTFW.txt | `TESTFW_student_obj.txt` (made by `java -jar dist/anvil.jar TESTFW.txt`) |
| Trace file for TESTFW.txt | `TESTFW_student_trace.txt` |
| Rearranged source of TESTFW.txt | `TESTFW_student_rearranged.txt` |
| This report | `docs/Report.pdf` |

## 2. Design
The engine is a pipeline of small parts. Every part only needs the one before it, so each can be tested alone.
| Part | Job |
| --- | --- |
| `Lexer` | Splits the text into lines: label, prefix, operation, operand, comment. Handles free format, the fixed columns of TESTFW, tabs, line numbers and comment lines. |
| `Shape` | Knows everything about **one** statement without looking at others: size, format, n i x bits, what the operand points at (number, symbol, literal) and any local error. The rearranger and the assembler both use it, so they cannot disagree about a size. |
| `Rearranger` | R1. Simulates the layout to decide which variables may move. |
| `OnePass` | R2 to R5 and R8. Reads the rearranged lines once; keeps LOCCTR, SYMTAB and the literal table; creates one snapshot (`Step`) after every line. |
| `Tape` | R6. Writes T records: cutting rules, correction records and the mask. |
| `Codec` | Encodes formats 3, 4, 6 and WORD, and raises the range errors. |
| `Trace`, `Api` | Turn the snapshots into the trace file (R7) and into the JSON read by the workbench. The text trace and the interface are always consistent because they read the same data. |
| `Relocator` | A small loader that applies the masks. The tests and the Loader view use it. |

### Tables (R2)
* **LOCCTR** is one integer that starts at the START value and moves by the size of every statement, also of a statement with an error.
* **SYMTAB** keeps, for every name, its address, whether it is defined, and its forward-reference list (oldest first). An entry is created undefined by the first reference.
* **Literal table** keeps text, length, bytes, address, whether the pool was placed and its forward-reference list. The key is the normalised text, so `=X'05'` used twice is one entry.
* Each reference on a list stores the instruction address, its line, its kind (format 3, 4, 6 or WORD), the opcode and the n i x bits. That is all that is needed to rebuild the whole instruction later.

## 3. How the requirements are met

### R1: rearranging the source
Labeled `RESW`, `RESB`, `BYTE` and decimal `WORD` lines are variables. They are tried one by one in source order. For each trial Anvil lays out the program as it would be after the move, computes the PC-relative displacement of **every** format 3 instruction, and rejects the move if one that was in range before is out of range after. Checking every instruction (not only those that name the variable) matters: moving a variable also shifts the code between START and the old place, which can carry an earlier moved variable out of reach. A `WORD` with a label operand and unlabeled data never move. START stays first, END stays last with its operand as written, and instructions and `LTORG` keep their order.
The trace opens with a report that says, for every variable, MOVED (with the new line) or STAYS (with the instruction that prevented it and the displacement it would have needed).

### R4 and R5: forward references and literals
* A symbol that is not in SYMTAB, or not yet defined, gives dummy zeros: opcode, n i x bits, p = 1 (format 3) or e = 1 (format 4), and a zero address field. The reference joins the symbol's list.
* When the label is reached, **before the labeled statement is assembled**, the symbol gets its address, the open T record is flushed, and one correction T record is written per reference, in list order, each with the whole instruction.
* If a correction does not fit (format 3 displacement outside -2048..2047, format 6 address above FFFF) the error is reported with the line of the reference and no correction is written.
* At END every symbol still undefined is an error.
* A literal is a forward reference until its pool is placed. At `LTORG` or `END` the pool bytes are written in order of first use (mask 000), the record is flushed, then the corrections follow literal by literal and, for each literal, in reference order. A later reference to a placed literal is an ordinary backward reference.

### R6: T records, cutting and the mask
A T record holds at most 30 bytes. It is closed when the next item is not contiguous, when the next item would not fit, after any item whose relocation bit is 1, and before correction records. The mask has 12 bits that count from the last hex digit of the record. Only an item that holds a **final** address has a non-zero mask: format 4 `01F` (last 5 digits), format 6 `00F` (last 4) and `WORD` `03F` (last 6). This includes references to an already defined label, `#label` in format 4, and every correction of such an item. Dummy zeros, constants, formats 1, 2, 3 and 5, `BYTE` data and pool bytes have mask 000, and a correction of a format 3 instruction has mask 000.

### R8: errors
Every error carries the line number (in the rearranged source and in the original), a category and a message. It is shown in the trace, on the console, and in the interface next to the source line. A statement with an error produces no code but LOCCTR advances by the size it would have had. The categories are: duplicate label, unknown instruction, bad operand, undefined symbol at END, format 3 displacement out of range, format 5 constant or register, format 6 address above FFFF, `,X` `#` `@` in format 6, wrong prefix, and an odd number of hex digits in `X'...'`.

## 4. A worked example: TESTFW.txt
TESTFW.txt has a forward reference of each kind (format 3, format 6, `WORD`), a literal, a format 5 instruction and a format 6 instruction, so it exercises most of the rules.
```
TESTFW  START   0
MSG     BYTE    C'OK'
RESULT  RESW    1
PTR     WORD    RESULT
FIRST   LDA     #5
        +STA    RESULT
        &LDA    RESULT
        &STA    DONE
        ADD     =X'01'
        JEQ     DONE
PTR2    WORD    DONE
        FLOAT
        CLEAR   X
        ADDK    X,5
DONE    RSUB
        LTORG
        END     FIRST
```
Object program produced (records are written packed, as in the supplied reference file):
```
HTESTFW000000000028
T000000020004F4B
T0000050303F000002
T0000080701F0100050F100002
T00000F0300F000002
T000012120000C00001B2000332000000000C0B410F81005
T0000120300F0C0024
T00001803000332009
T00001B0303F000024
T000024040004F000001
T000015030001B200F
E000008
```
| Record | What it holds |
| --- | --- |
| `T000000020004F4B` | `MSG BYTE C'OK'`. Data, mask 000. |
| `T0000050303F000002` | `PTR WORD RESULT`. RESULT is already defined, so the WORD holds a final address: mask **03F**, record cut right after. |
| `T0000080701F0100050F100002` | `LDA #5` and `+STA RESULT`. The format 4 address is final: mask **01F**. |
| `T00000F0300F000002` | `&LDA RESULT`. Format 6, final address: mask **00F**. |
| `T000012120000C00001B2000332000000000C0B410F81005` | Eighteen bytes written with dummy zeros or constants: `&STA DONE` (0C0000), `ADD =X'01'` (1B2000), `JEQ DONE` (332000), `PTR2 WORD DONE` (000000), `FLOAT`, `CLEAR X`, `ADDK X,5` (F81005). Mask 000. |
| `T0000120300F0C0024` | DONE is reached at 000024: the open record is flushed, then the first correction rewrites `&STA DONE`. Format 6, mask **00F**. |
| `T00001803000332009` | Correction of `JEQ DONE`: format 3, mask 000. |
| `T00001B0303F000024` | Correction of `PTR2 WORD DONE`: all six digits are an address, mask **03F**. |
| `T000024040004F000001` | `DONE RSUB`, then the pool of `LTORG` (`=X'01'` at 000027). |
| `T000015030001B200F` | Correction of `ADD =X'01'`. The literal is at 000027, so the PC-relative displacement is 00F. Format 3, mask 000. |
| `E000008` | Entry point: the address of `FIRST`. |

## 5. The workbench (bonus)
Start it with `java -jar dist/anvil.jar`. It opens in the browser; everything runs on the local machine.
![Workbench: source with the current line, the rearranged listing with a correction patch, the decoded instruction, tables and the reference map.](img/workbench.png)

*Workbench: source with the current line, the rearranged listing with a correction patch, the decoded instruction, tables and the reference map.*
* **Decode** shows the current instruction as bit fields (opcode, n i x b p e, displacement or address) and marks the half-bytes covered by the mask.
* **Reference map** draws every forward reference as a dashed arc to an unknown (`?`) and turns it into a solid green arc when the correction is written.
* The listing shows dummy zeros in amber, and turns them green with the corrected bytes once the correction record has been written.
![Rearrange view (example program): flow lines from the original place of each variable to its new place, and the reason for every decision.](img/rearrange.png)

*Rearrange view (example program): flow lines from the original place of each variable to its new place, and the reason for every decision.*
![Object view: records as half-bytes; the mask is drawn under every record that has one.](img/object.png)

*Object view: records as half-bytes; the mask is drawn under every record that has one.*
![Loader view: the program loaded at 004000; relocated half-bytes are orange, bytes written by correction records are green.](img/loader.png)

*Loader view: the program loaded at 004000; relocated half-bytes are orange, bytes written by correction records are green.*

## 6. Testing
* **379 automatic checks** (`./run-tests.sh`), including a comparison of the TESTFW object file with the supplied reference: encodings of all six formats, masks and cutting, the four kinds of correction, literal pools, every error category, the rearranger (moved, stays, blocker named), and the relocation of the three mask sizes.
* **Consistency checks** on every example and on 60 random programs: the memory image obtained by loading the object file (corrections overwrite earlier bytes) must equal the bytes the trace says each instruction finally holds; no T record is longer than 30 bytes; masks are only 01F, 00F, 03F or 000; H length equals the final LOCCTR; loading at another address keeps the image size.
* The example programs include the relocation example of R6, a program that shows a variable that cannot move, and an error tour with one of every R8 error.

## 7. Assumptions and limits
* A format 3 immediate or absolute constant may be -2048 to 4095 (the 12 bits of the field). A PC-relative displacement must be -2048 to 2047.
* An unknown instruction is assumed to be 3 bytes (4 with `+`) so that LOCCTR still moves.
* A reserve (`RESW`, `RESB`) closes the open T record.
* An item longer than 30 bytes is split into several records with mask 000.
* A statement with an error still defines its label, so one error does not produce a chain of undefined-symbol errors.
* Not supported, as in the project text: BASE, NOBASE, EQU, ORG, USE, CSECT, expressions in operands, and SIC (n = i = 0) format 3.

## 8. How to use it
```
java -jar dist/anvil.jar                       # workbench
java -jar dist/anvil.jar TESTFW.txt                 # the three files
java -jar dist/anvil.jar pack TESTFW.txt            # the whole archive
./build.sh   ./run-tests.sh                        # rebuild and test (JDK 17+)
```
