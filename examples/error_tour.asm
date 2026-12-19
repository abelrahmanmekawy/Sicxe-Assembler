. One of every R8 error
FAULTS    START   0
A1        RESW    1
A1        RESB    2                  duplicate label
          FOO     A1                 unknown instruction
          LDA     @@A1               bad operand
         +ADDR    A,X                wrong prefix
          ADDK    X,256              format 5 constant
          SUBK    F,1                format 5 register
         &LDA     A1,X               format 6 indexed
         &LDA     #1                 format 6 immediate
         &LDA     @A1                format 6 indirect
         &ADDK    A,1                wrong prefix
          BYTE    X'ABC'             odd number of hex digits
          LDA     MISSING            never defined
          LDA     FAR                out of range once FAR is known
         &LDA     FAR                format 6 address above FFFF
          RESB    70000
          RSUB    A1                 RSUB takes no operand
FAR       RSUB
          END     NOWHERE
