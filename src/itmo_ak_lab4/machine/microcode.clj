(ns itmo-ak-lab4.machine.microcode
  "The two ROMs of the ControlUnit (docs/schemes/cu_risc.txt):
  - microprogram-memory: one horizontal microinstruction per row; mPC is the row number.
  - map-rom: opcode -> first row of the instruction's microprogram.")

(def default-signals
  {:sel-ra false
   :sel-wa false
   :wr-br false
   :sel-ext false
   :sel-a false
   :sel-b false
   :alu-op false
   :sel-addr false
   :oe false
   :wr false
   :sel-dout false
   :latch-ir false
   :sel-br false
   :sel-pc false
   :latch-pc false
   :wr-out false})

(def default-row
  "Fields of a row: the DataPath signals plus the ControlUnit fields
  halt, next (:fetch :inc :jump :map :branch), sel-cond (:z :eq-in :eq-out),
  inv and next-addr."
  {:signals default-signals
   :halt false
   :next :fetch
   :sel-cond false
   :inv false
   :next-addr 0})

(defn make-row
  "A row with the given signals on; everything else keeps its default."
  [signals cu-fields]
  (merge default-row
         cu-fields
         {:signals (merge default-signals signals)}))

(defn r-alu-row
  "Row for an R-type instruction (1 tick): reg[a] <- reg[b] op reg[c]."
  [alu-op]
  (make-row {:sel-ra :c
             :sel-a  :br1
             :sel-b  :br2
             :alu-op alu-op
             :sel-br :alu
             :sel-wa :a
             :wr-br  true}
            {:next :fetch}))

(def microprogram-memory
  [;; 0: FETCH (1 tick): IR <- mem[PC], PC <- PC+4, MAP ROM reads DOUT[31:24]
   (make-row {:sel-addr :pc
              :oe       :word
              :sel-dout :mem
              :latch-ir true
              :sel-pc   :pc+4
              :latch-pc true}
             {:next :map})

   ;; 1: HALT
   (make-row {} {:halt true :next :fetch})

   ;; 2: NOP
   (make-row {} {:next :fetch})

   ;; 3..10: R type (add, sub, mul, div, mod, slt, sltu, seq)
   (r-alu-row :add)   ; 3: add
   (r-alu-row :sub)   ; 4: sub
   (r-alu-row :mul)   ; 5: mul
   (r-alu-row :div)   ; 6: div
   (r-alu-row :mod)   ; 7: mod
   (r-alu-row :slt)   ; 8: slt
   (r-alu-row :sltu)  ; 9: sltu
   (r-alu-row :seq)   ; 10: seq

   ;; 11: ADDI  reg[a] <- reg[b] + sign-ext(imm)
   (make-row {:sel-a   :br1
              :sel-ext :sign
              :sel-b   :ext
              :alu-op  :add
              :sel-br  :alu
              :sel-wa  :a
              :wr-br   true}
             {:next :fetch})

   ;; 12: LUI  reg[a] <- 0 + (imm << 16)
   (make-row {:sel-a   :br1
              :sel-ext :upper
              :sel-b   :ext
              :alu-op  :add
              :sel-br  :alu
              :sel-wa  :a
              :wr-br   true}
             {:next :fetch})

   ;; 13: ORI  reg[a] <- reg[b] | zero-ext(imm)
   (make-row {:sel-a   :br1
              :sel-ext :zero
              :sel-b   :ext
              :alu-op  :or
              :sel-br  :alu
              :sel-wa  :a
              :wr-br   true}
             {:next :fetch})

   ;; 14: LW step 1: compute the address; if IN 0xFF00: mPC <- 17, else mPC <- 15
   (make-row {:sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu}
             {:next :branch :sel-cond :eq-in :inv false :next-addr 17})

   ;; 15: LW-MEM  reg[a] <- word from RAM
   (make-row {:sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu
              :oe       :word
              :sel-dout :mem
              :sel-br   :dout
              :sel-wa   :a
              :wr-br    true}
             {:next :fetch})

   ;; 16: LB  read a byte from RAM "blindly" into reg[a].
   ;;     if not IN 0xFF00: mPC <- 0 (fetch); else mPC <- 17 (overwrites reg[a]).
   (make-row {:sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu
              :oe       :byte
              :sel-dout :mem
              :sel-br   :dout
              :sel-wa   :a
              :wr-br    true}
             {:next :branch :sel-cond :eq-in :inv true :next-addr 0})

   ;; 17: READ-IN (shared by lw/lb)  reg[a] <- IN 0xFF00
   (make-row {:sel-dout :in
              :sel-br   :dout
              :sel-wa   :a
              :wr-br    true}
             {:next :fetch})

   ;; 18: SW step 1: check the address before writing; if OUT 0xFF04: mPC <- 22, else mPC <- 19
   (make-row {:sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu}
             {:next :branch :sel-cond :eq-out :inv false :next-addr 22})

   ;; 19: SW-MEM  RAM <- word BR2
   (make-row {:sel-ra   :a
              :sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu
              :wr       :word}
             {:next :fetch})

   ;; 20: SB step 1: check the address before writing; if OUT 0xFF04: mPC <- 22, else mPC <- 21.
   ;;     Writing RAM "blindly" (like lb) is not possible: it would change memory.
   (make-row {:sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu}
             {:next :branch :sel-cond :eq-out :inv false :next-addr 22})

   ;; 21: SB-MEM  RAM <- low byte of BR2
   (make-row {:sel-ra   :a
              :sel-a    :br1
              :sel-ext  :sign
              :sel-b    :ext
              :alu-op   :add
              :sel-addr :alu
              :wr       :byte}
             {:next :fetch})

   ;; 22: WRITE-OUT (shared by sw/sb)  OUT 0xFF04 <- low byte of BR2
   (make-row {:sel-ra :a
              :wr-out true}
             {:next :fetch})

   ;; 23: BEQ  ALU = reg[b] - reg[a]. if z = 0 (not equal): mPC <- 0 (fetch); else mPC <- 24 (jump)
   (make-row {:sel-ra :a
              :sel-a  :br1
              :sel-b  :br2
              :alu-op :sub}
             {:next :branch :sel-cond :z :inv true :next-addr 0})

   ;; 24: JMP (also the taken branch of BEQ)  PC <- PC + imm*4
   (make-row {:sel-a    :pc
              :sel-ext  :branch
              :sel-b    :ext
              :alu-op   :add
              :sel-pc   :alu
              :latch-pc true}
             {:next :fetch})

   ;; 25: BNE  same compare as BEQ with inv off. if z = 1 (equal): mPC <- 0 (fetch); else mPC <- 26
   (make-row {:sel-ra :a
              :sel-a  :br1
              :sel-b  :br2
              :alu-op :sub}
             {:next :branch :sel-cond :z :inv false :next-addr 0})

   ;; 26: BNE taken  PC <- PC + imm*4
   (make-row {:sel-a    :pc
              :sel-ext  :branch
              :sel-b    :ext
              :alu-op   :add
              :sel-pc   :alu
              :latch-pc true}
             {:next :fetch})

   ;; 27: JAL  ra <- PC and PC <- PC + imm*4 in the same tick.
   ;;     ra gets the OLD PC (already PC+4 from the fetch): both load on the same edge.
   (make-row {:sel-br   :pc
              :sel-wa   :ra
              :wr-br    true
              :sel-a    :pc
              :sel-ext  :branch
              :sel-b    :ext
              :alu-op   :add
              :sel-pc   :alu
              :latch-pc true}
             {:next :fetch})

   ;; 28: JR  PC <- reg[a]
   (make-row {:sel-ra   :a
              :sel-pc   :br2
              :latch-pc true}
             {:next :fetch})])

(def map-rom
  "MAP ROM: opcode -> row number in microprogram-memory."
  {0x00 1   ; halt
   0x01 2   ; nop
   0x02 3   ; add
   0x03 4   ; sub
   0x04 5   ; mul
   0x05 6   ; div
   0x06 7   ; mod
   0x07 8   ; slt
   0x08 9   ; sltu
   0x09 10  ; seq
   0x10 11  ; addi
   0x11 12  ; lui
   0x12 13  ; ori
   0x13 14  ; lw
   0x14 18  ; sw
   0x15 16  ; lb
   0x16 20  ; sb
   0x20 23  ; beq
   0x21 25  ; bne
   0x22 24  ; jmp
   0x23 27  ; jal
   0x24 28}) ; jr
