(ns itmo-ak-lab4.machine.datapath
  "DataPath of the processor (docs/schemes/datapath_risc.txt).
  Values are kept as unsigned 32-bit numbers (0..0xFFFFFFFF), like the
  bits in a real register. Use to-signed-32 when the sign matters."
  (:require [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.machine.memory :as mem]))

(defn mask-32
  [value]
  (bit-and value 0xFFFFFFFF))

;; REGISTER BANK (16 x 32)

(defn init-regs
  "REGISTER BANK after reset: every register is 0, except sp = 0xFE00."
  []
  (let [regs (vec (repeat 16 0))
        sp-idx (get isa/registers :sp)]
    (assoc regs sp-idx isa/stack-top)))

(defn read-reg
  [regs idx]
  (if (= idx 0)
    0
    (get regs idx)))

(defn write-reg
  [regs index value]
  (if (= index 0)
    regs
    (assoc regs index (mask-32 value))))

(defn to-signed-32
  "two's complement"
  [n]
  (let [u (mask-32 n)]
    (if (>= u 0x80000000)
      (- u 0x100000000)
      u)))

;; EXT (immediate extender)

(defn extend-imm
  "EXT: take IR[15:0] and extend it to 32 bits, chosen by sel-ext:
  :sign   sign extension            (addi, lw, sw, lb, sb)
  :zero   fill with zeros           (ori)
  :upper  imm << 16                 (lui)
  :branch sign extension, then << 2 (beq, bne, jmp, jal: offset in words)"
  [ir sel-ext]
  (let [imm16 (bit-and ir 0xFFFF)]
    (mask-32
     (case sel-ext
       :sign   (isa/to-signed-16 imm16)
       :zero   imm16
       :upper  (bit-shift-left imm16 16)
       :branch (bit-shift-left (isa/to-signed-16 imm16) 2)))))

;; ALU

(defn alu
  "ALU: apply alu-op to a and b, return the result as 32 bits.
  mul, div, mod and slt read the inputs as signed numbers;
  sltu reads them as unsigned. div and mod round toward zero."
  [alu-op a b]
  (mask-32
   (case alu-op
     :add  (+ a b)
     :sub  (- a b)
     :mul  (* (to-signed-32 a) (to-signed-32 b))
     :div  (quot (to-signed-32 a) (to-signed-32 b))
     :mod  (rem (to-signed-32 a) (to-signed-32 b))
     :or   (bit-or a b)
     :slt  (if (< (to-signed-32 a) (to-signed-32 b)) 1 0)
     :sltu (if (< (mask-32 a) (mask-32 b)) 1 0)
     :seq  (if (= (mask-32 a) (mask-32 b)) 1 0))))

(defn init-datapath
  [memory input-bytes]
  {:pc isa/code-start
   :ir 0
   :regs (init-regs)
   :mem memory
   :in (vec input-bytes)
   :out []})

(defn ir-opcode [ir] (bit-and (bit-shift-right ir 24) 0xFF))
(defn ir-a      [ir] (bit-and (bit-shift-right ir 20) 0xF))
(defn ir-b      [ir] (bit-and (bit-shift-right ir 16) 0xF))
(defn ir-c      [ir] (bit-and (bit-shift-right ir 12) 0xF))

(defn read-mem
  "MEMORY (read). oe chooses the size: :word reads 4 bytes, :byte reads
  1 byte, nil reads nothing (0)."
  [memory addr oe]
  (case oe
    :word (mem/read-word memory addr)
    :byte (mem/read-byte memory addr)
    0))

(defn write-mem
  "MEMORY (write). wr chooses the size: :word writes 4 bytes, :byte writes
  1 byte, nil leaves the memory as it is."
  [memory addr value wr]
  (case wr
    :word (mem/write-word memory addr value)
    :byte (mem/write-byte memory addr value)
    memory))

(defn step
  "One tick of the DataPath, in two phases like the hardware:
  1. Combinational blocks: compute every wire from the OLD state.
  2. Clock edge: registers and memory with their signal on load the wires,
     all at the same time.
  Returns the new DataPath and the wires the ControlUnit needs:
  z, eq-in, eq-out and dout (dout[31:24] goes to the MAP ROM)."
  [dp signals]
  (let [pc (:pc dp)
        ir (:ir dp)
        regs (:regs dp)
        mem (:mem dp)
        in (:in dp)
        out (:out dp)

        ;; REGISTER BANK: two reads in the same tick
        br1 (read-reg regs (ir-b ir))
        br2 (read-reg regs (case (:sel-ra signals)
                             :a (ir-a ir)
                             :c (ir-c ir)
                             0))

        ;; EXT, MUX_A, MUX_B and ALU
        ext     (if (:sel-ext signals)
                  (extend-imm ir (:sel-ext signals))
                  0)
        alu-a   (case (:sel-a signals)
                  :pc pc
                  :br1 br1
                  0)
        alu-b   (case (:sel-b signals)
                  :br2 br2
                  :ext ext
                  0)
        alu-res (if (:alu-op signals)
                  (alu (:alu-op signals) alu-a alu-b)
                  0)

        ;; MUX_ADDR and the address decoder (eq-in, eq-out go to the ControlUnit)
        addr    (case (:sel-addr signals)
                  :pc pc
                  :alu alu-res
                  0)
        addr16  (mem/mask-addr addr)
        eq-in   (= addr16 isa/input-port)
        eq-out  (= addr16 isa/output-port)

        ;; MEMORY, IN 0xFF00 and MUX_DOUT
        mem-out (read-mem mem addr (:oe signals))
        in-val  (if (empty? in) 0 (first in))
        dout    (case (:sel-dout signals)
                  :mem mem-out
                  :in in-val
                  0)

        ;; MUX_BR and MUX_PC
        br-in   (case (:sel-br signals)
                  :alu  alu-res
                  :dout dout
                  :pc   pc
                  0)
        next-pc (case (:sel-pc signals)
                  :pc+4 (mask-32 (+ pc 4))
                  :alu  alu-res
                  :br2  br2
                  pc)

        ;; Clock edge: only the blocks whose signal is on change
        wa-idx  (case (:sel-wa signals)
                  :a (ir-a ir)
                  :ra (get isa/registers :ra)
                  0)
        new-dp  {:pc   (if (:latch-pc signals) (mask-32 next-pc) pc)
                 :ir   (if (:latch-ir signals) dout ir)
                 :regs (if (:wr-br signals) (write-reg regs wa-idx br-in) regs)
                 :mem  (write-mem mem addr br2 (:wr signals))
                 :in   (if (and (= (:sel-dout signals) :in) (not (empty? in)))
                         (subvec in 1)
                         in)
                 :out  (if (:wr-out signals)
                         (conj out (bit-and br2 0xFF))
                         out)}]
    {:dp     new-dp
     :z      (zero? alu-res)
     :eq-in  eq-in
     :eq-out eq-out
     :dout   dout
     :in-empty (and (= (:sel-dout signals) :in) (empty? in))}))

(comment
  (def dp0 (init-datapath (mem/load-binary "examples/hi.bin") []))

  ;; Tick 1: fetch (IR <- mem[0x0000], PC <- PC + 4)
  (def r1 (step dp0 {:sel-addr :pc
                     :oe       :word
                     :sel-dout :mem
                     :latch-ir true
                     :sel-pc   :pc+4
                     :latch-pc true}))

  (isa/decode (:ir (:dp r1))) ; => {:op :addi, :a :t0, :b :zero, :imm 72}
  (:pc (:dp r1))              ; => 4

  ;; Tick 2: execute addi (reg[a] <- BR1 + EXT)
  (def r2 (step (:dp r1) {:sel-a   :br1
                          :sel-ext :sign
                          :sel-b   :ext
                          :alu-op  :add
                          :sel-br  :alu
                          :sel-wa  :a
                          :wr-br   true}))

  (read-reg (:regs (:dp r2)) 1)) ; => 72 (ASCII 'H' stored in t0)
