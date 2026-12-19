. One label and two literals referenced early, then corrected record by record
CHAIN     START   1000
BEGIN     JSUB    TARGET             format 3 forward reference
         +JSUB    TARGET             format 4 forward reference
         &JSUB    TARGET             format 6 forward reference
          LDA     =C'ONE'            literal, first use
         +LDS     =C'ONE'            same literal, second use
         &LDT     =X'0F'             another literal
          WORD    TARGET             WORD with a label operand
          J       TARGET
          LTORG                      pool 1 is placed here
          LDA     =C'ONE'            backward reference to a placed literal
          LDA     =C'TWO'            a new literal, waits for pool 2
TARGET    RSUB
          END     BEGIN
