# Anvil: a one-pass SIC/XE assembler

**Team 3**: Karim Ahmed (241000436), Mohamed Wael (241003030), Abdelrahman Mekawy (241003018), Mahmoud Eskandarany (241002587)

Anvil is a one-pass assembler for the modified SIC/XE machine of the course project (formats 1 to 6,
literals, forward references with correction records, and a half-byte relocation mask). It comes with a
**workbench**, a graphical interface that lets you scrub through the pass line by line.

Written in Java 17 with no libraries. The engine, the web server and the interface are all in this folder.

![workbench](docs/img/workbench.png)

## Verified on TESTFW.txt

The object file produced for the course file `TESTFW.txt` is identical to the supplied reference `TESTFW_obj.txt` (the test suite checks it on every run: `tests/golden`).

## Requirements

* **To run:** Java 17 or newer (`java -version`). The prebuilt `dist/anvil.jar` is included.
* **To rebuild or test:** a JDK 17 or newer (`javac`, `jar`).
* A modern browser for the workbench (Chrome, Edge, Firefox, Safari). Nothing is downloaded: fonts and scripts are inside the jar.

## Run it

```
java -jar dist/anvil.jar                      # opens the workbench in your browser
java -jar dist/anvil.jar TESTFW.txt           # assembles TESTFW.txt, writes the 3 files into ./outputs
java -jar dist/anvil.jar TESTFW.txt --student Team3 -o out
```

Shortcuts: `./anvil.sh [FILE]` on Linux and macOS, `anvil.bat [FILE]` on Windows.

The three files are named as the project asks: `TESTFW_<student>_obj.txt`, `TESTFW_<student>_trace.txt`
and `TESTFW_<student>_rearranged.txt` (`--student` sets the middle word, default `student`).
Errors are printed on the console with their line number, and the exit code is 1 if there were any.

### Build the submission archive in one command

```
java -jar dist/anvil.jar pack TESTFW.txt --archive Team3_Submission
```

This writes `Team3_Submission.zip` holding the three generated files, the source code, the README, the build
scripts, the tests and `Report.pdf`.

### All options

| option | meaning |
| --- | --- |
| `-o`, `--out DIR` | output folder (default `outputs`) |
| `--student NAME` | name used inside the file names (default `student`) |
| `--sep none\|space\|caret` | separator between the fields of an H, T or E record (default `none`: packed, exactly like the supplied `TESTFW_obj.txt`; `space` gives the spaced form of the R6 examples) |
| `--no-rearrange` | skip R1 and assemble the source exactly as written |
| `--quiet` | print only the errors |
| `--port N`, `--no-browser`, `--window` | workbench port; do not open a browser; open an app-style window (Edge or Chrome) |

## Build and test

```
./build.sh          # Windows: build.bat      -> dist/anvil.jar
./run-tests.sh      # Windows: run-tests.bat  -> 379 checks, prints "379 passed, 0 failed"
```

## The workbench

| view | what it shows |
| --- | --- |
| **Workbench** | the source with live error marks, the rearranged listing you can step through, the decoded instruction as bit fields, the symbol and literal tables, the T records (the open one is marked) and a reference map |
| **Rearrange** | original and rearranged source side by side, flow lines for every variable that moved, and the reason every other variable stayed |
| **Object** | the final H, T, E records as half-bytes, with the mask drawn under each record |
| **Loader** | loads the program at any address and applies the masks, so you can see which half-bytes change |
| **Files** | the three required files, with copy, download and a zip of all three |

Keys: `Left` and `Right` step, `Space` plays, `Home` and `End` jump, `1` to `5` switch view, `T` light or dark, `?` help.
In the editor, `Tab` jumps to the next field column (10, 19, 36). Drop a file anywhere on the page to open it.

## Source layout accepted

Free format or the fixed columns of TESTFW: label from column 1, operation from column 10, operand from column 19 and
comment from column 36. A line starting with `.` is a comment. A token that starts at column 36 or later is a comment, so
`RSUB` or `END` followed by a remark work. A leading line number is ignored. Prefixes: `+` format 4, `&` format 6.

## Decisions taken where the project text leaves room

* A format 3 immediate or absolute constant may be written as -2048 to 4095, the 12 bits of the field. A PC-relative displacement must be -2048 to 2047 (R8).
* An unknown instruction with no error-free size is assumed to be 3 bytes (4 with `+`) so that LOCCTR still advances.
* A reserve (`RESW`, `RESB`) closes the open T record, because the next item cannot be contiguous with it.
* An item longer than a T record (a long `BYTE` or literal) is split into records of 30 bytes, all with mask 000.
* A statement with an error still defines its label, so one mistake does not cascade into undefined-symbol errors.
* `END` with an operand that is not a defined label is reported as an undefined symbol, and the entry point falls back to the first instruction.

## Folder map

```
src/anvil/engine   the assembler (lexer, decoder, rearranger, one-pass core, T-record writer, trace, loader)
src/anvil/app      command line, local web server, JSON for the interface, packer
src/web            the workbench (HTML, CSS, JavaScript, fonts)
src/examples       the example programs that the Examples menu offers
tests              the test suite
docs               Report.pdf, REPORT.md and screenshots
dist/anvil.jar     the prebuilt program
outputs            the three files for every example program
```

Fonts: Instrument Sans and JetBrains Mono, both under the SIL Open Font License (see `src/web/fonts`).
