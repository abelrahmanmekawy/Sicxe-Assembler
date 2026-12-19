. R1 in action: FAR cannot move to the top because LATE would then be out of range
LIMIT     START   0
BEGIN     LDA     NEAR               NEAR moves to the top without trouble
          STA     NEAR
NEAR      RESW    1
         +J       LATE
          RESB    3000               unlabeled filler: it never moves
LATE      LDA     FAR                3000 bytes below the top, FAR must stay close
          RSUB
FAR       RESW    1
          END     BEGIN
