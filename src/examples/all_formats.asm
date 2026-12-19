. Every format, every addressing mode, in one small program
TOUR      START   0
FIRST     FIX                        format 1 (one byte)
          CLEAR   A                  format 2 (register)
          COMPR   A,S                format 2 (two registers)
          SHIFTL  A,4                format 2 (register and count)
          ADDK    X,5                format 5: F8 10 05
          SUBK    T,200              format 5
          LDA     VALUE              format 3, simple
          LDA     #3                 format 3, immediate constant
          LDA     #VALUE             format 3, immediate label (PC-relative)
          LDA     @PTR               format 3, indirect
          LDA     LIST,X             format 3, indexed
         +LDA     VALUE              format 4: 20-bit address
         +LDT     #4096              format 4, immediate constant
         &LDA     VALUE              format 6: 16-bit address, 3 bytes
         &STA     LIST               format 6 again
          LDA     =C'ABC'            literal
          J       @FIRST
VALUE     WORD    7
PTR       WORD    FIRST              label operand: never moved
LIST      RESW    3
EXIT      RSUB
          END     FIRST
