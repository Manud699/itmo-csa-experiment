(ns itmo-ak-lab4.machine.datapath
  "DataPath of the processor (docs/schemes/datapath_risc.txt).
  Values are kept as unsigned 32-bit numbers (0..0xFFFFFFFF), like the
  bits in a real register. Use to-signed-32 when the sign matters."
  (:require [itmo-ak-lab4.isa :as isa]))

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

(comment
  (extend-imm 0x0000FFFC :sign)
  (extend-imm 0x00000002 :branch)
  (extend-imm 0x00001234 :upper)

  (alu :add 0xFE00 (extend-imm 0x0000FFFC :sign))
  (alu :slt (mask-32 -5) 2)
  (alu :sltu (mask-32 -5) 2)
  (zero? (alu :sub 7 7)))
