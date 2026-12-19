STOCK     START   2000               count the items of a table and report the total
BEGIN     LDX     #0                 index register starts at zero
          LDT     COUNT              number of bytes to scan
          LDS     #3                 stride: one WORD per entry
          CLEAR   A                  running total
SCAN      ADD     TABLE,X            add one entry
          ADDR    S,X                step the index
          COMPR   X,T                done yet?
          JLT     SCAN
          STA     TOTAL              keep the total
         +JSUB    SHOW               report it (format 4)
         &LDA     LIMIT              format 6: 16-bit address
          COMP    #100
          JGT     WARN
          ADDK    A,1                format 5: add a constant to a register
          J       FINISH
WARN      LDA     =C'OVER'           literal, first used before any pool
          STA     MSG
FINISH    LDL     RETADR
          RSUB
          LTORG                      literal pool goes here
SHOW      CLEAR   X                  subroutine: print the total
          LDA     TOTAL
SHOWLP    TD      =X'05'             is the printer ready?
          JEQ     SHOWLP
          WD      =X'05'
          RSUB
TOTAL     RESW    1
COUNT     WORD    12
LIMIT     WORD    100
MSG       RESB    4
RETADR    RESW    1
TABLE     WORD    10
          WORD    20
          WORD    30
          WORD    40
          END     BEGIN
