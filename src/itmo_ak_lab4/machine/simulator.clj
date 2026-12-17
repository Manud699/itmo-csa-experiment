(ns itmo-ak-lab4.machine.simulator
  "Runs the processor tick by tick and builds the execution journal."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.machine.cu :as cu]
            [itmo-ak-lab4.machine.datapath :as dp]
            [itmo-ak-lab4.machine.memory :as mem]
            [itmo-ak-lab4.machine.microcode :as mc]))

(def micro-names
  "Human-readable name for each row of microprogram-memory (0..28)."
  ["fetch" "halt" "nop"
   "add" "sub" "mul" "div" "mod" "slt" "sltu" "seq"
   "addi" "lui" "ori"
   "lw check" "lw mem" "lb" "read-in"
   "sw check" "sw mem" "sb check" "sb mem" "write-out"
   "beq" "jmp" "bne" "bne taken" "jal" "jr"])

(defn reg-a-name
  "Name of the register in IR[23:20], e.g. \"t0\"."
  [dp]
  (name (get isa/number->reg (dp/ir-a (:ir dp)))))

(defn format-byte
  "Printable ASCII -> 'H', newline -> '\\n', anything else -> 0xNN."
  [b]
  (cond
    (= b 10) "'\\n'"
    (<= 32 b 126) (str "'" (char b) "'")
    :else (format "0x%02X" b)))

(defn io-event
  "RTL text for an I/O event on IN 0xFF00 or OUT 0xFF04, or nil."
  [before after]
  (let [in-before  (:in (:dp before))
        in-after   (:in (:dp after))
        out-before (:out (:dp before))
        out-after  (:out (:dp after))]
    (cond
      (= :input-empty (:stop-reason after))
      "IN EOF"

      (< (count in-after) (count in-before))
      (str (reg-a-name (:dp before)) " <- IN " (format-byte (first in-before)))

      (> (count out-after) (count out-before))
      (str "OUT <- " (format-byte (peek out-after)))

      :else nil)))

(defn data-addr
  "Effective 16-bit memory address (reg[b] + sign-ext(imm)) for load/store."
  [dp]
  (let [ir   (:ir dp)
        base (dp/read-reg (:regs dp) (dp/ir-b ir))
        off  (dp/extend-imm ir :sign)]
    (mem/mask-addr (+ base off))))

(defn mem-event
  "RTL text for a RAM read or write during this tick, or nil.
  Driven by the microinstruction's :wr / :oe signals (no hardcoded row numbers)."
  [before after]
  (let [mpc     (:mpc before)
        signals (:signals (get mc/microprogram-memory mpc))
        wr      (:wr signals)
        oe      (:oe signals)]
    (cond
      wr
      (let [addr (data-addr (:dp before))
            ram  (:mem (:dp after))]
        (if (= wr :word)
          (format "MEM[%04X] <- %08X" addr (mem/read-word ram addr))
          (format "MEM[%04X] <- %02X" addr (mem/read-byte ram addr))))

      (and oe (pos? mpc))
      (let [dp-b (:dp before)
            addr (data-addr dp-b)
            ram  (:mem (:dp after))]
        (when (not= addr isa/input-port)
          (if (= oe :word)
            (format "%s <- MEM[%04X] %08X" (reg-a-name dp-b) addr (mem/read-word ram addr))
            (format "%s <- MEM[%04X] %02X" (reg-a-name dp-b) addr (mem/read-byte ram addr)))))

      :else nil)))

(defn format-header
  "Header line for one fetched instruction: \"0004: sw t0, zero, 16384  ; (setq i 0)\"."
  [before after sources]
  (let [addr   (:pc (:dp before))
        instr  (isa/format-instruction (isa/decode (:ir (:dp after))))
        source (get sources addr)
        line   (format "%04X: %s" addr instr)]
    (if source
      (str line "  ; " source)
      line)))

(defn format-regs
  "Format the 5 registers used by the translator in fixed-width hex."
  [regs]
  (format "t0:%08X t1:%08X fp:%08X sp:%08X ra:%08X"
          (dp/read-reg regs (:t0 isa/registers))
          (dp/read-reg regs (:t1 isa/registers))
          (dp/read-reg regs (:fp isa/registers))
          (dp/read-reg regs (:sp isa/registers))
          (dp/read-reg regs (:ra isa/registers))))

(defn format-tick
  "One indented microcode tick with post-tick registers and any MEM/IO event."
  [before after]
  (let [mpc    (:mpc before)
        dp     (:dp after)
        effect (or (io-event before after) (mem-event before after))
        base   (format "  PC:%04X TICK:%5d mPC:%2d %-9s %s"
                       (:pc dp)
                       (:ticks after)
                       mpc
                       (get micro-names mpc)
                       (format-regs (:regs dp)))]
    (if effect
      (str base "  " effect)
      base)))

(defn output-text
  "The output buffer (OUT 0xFF04) as a string."
  [state]
  (apply str (map char (:out (:dp state)))))

(defn format-summary
  "Final line of the journal: output, ticks, instructions and stop reason."
  [state]
  (format "output: %s  ticks: %d  instructions: %d  stop: %s"
          (pr-str (output-text state))
          (:ticks state)
          (:instructions state)
          (name (:stop-reason state))))

(defn run-with-journal
  "Run the processor like cu/run, collecting the journal lines.
  sources is an optional map {addr -> lisp-source-string}."
  ([memory input]
   (run-with-journal memory input {} cu/default-tick-limit))
  ([memory input sources]
   (run-with-journal memory input sources cu/default-tick-limit))
  ([memory input sources tick-limit]
   (loop [state   (cu/init-cu memory (map int input))
          journal []]
     (cond
       (:halted? state)
       (assoc state :journal (conj journal "" (format-summary state)))

       (>= (:ticks state) tick-limit)
       (let [stopped (assoc state :halted? true :stop-reason :tick-limit)]
         (assoc stopped :journal (conj journal "" (format-summary stopped))))

       :else
       (let [next-state (cu/tick state)
             fetch?     (zero? (:mpc state))
             journal1   (if (and fetch? (pos? (:ticks state)))
                          (conj journal "")
                          journal)
             journal2   (if fetch?
                          (conj journal1 (format-header state next-state sources))
                          journal1)
             journal3   (conj journal2 (format-tick state next-state))]
         (recur next-state journal3))))))

(defn debug-path
  "examples/hi.bin -> examples/hi.debug"
  [bin-path]
  (str (str/replace bin-path #"\.bin$" "") ".debug"))

(defn parse-sources
  "Extract {addr -> lisp-source} from a .debug file, keeping each source
  only on the first instruction of a consecutive run."
  [text]
  (loop [lines (str/split-lines text)
         prev  nil
         res   {}]
    (if (empty? lines)
      res
      (let [m (re-matches #"([0-9A-Fa-f]{4}) - [0-9A-Fa-f]{8} - .*?; (.*)" (first lines))]
        (if m
          (let [addr (Integer/parseInt (nth m 1) 16)
                src  (nth m 2)]
            (recur (rest lines)
                   src
                   (if (= src prev) res (assoc res addr src))))
          (recur (rest lines) nil res))))))

(defn load-sources
  "Load {addr -> lisp-source} from a .debug file, or {} if it does not exist."
  [path]
  (let [f (io/file path)]
    (if (.exists f)
      (parse-sources (slurp f))
      {})))

(defn journal-text
  "Join the journal lines into one string."
  [state]
  (str/join "\n" (:journal state)))

(defn run-file
  "Load a .bin file (plus its .debug sources if present) and run it with
  input read from input-path (or empty string when input-path is nil)."
  [bin-path input-path]
  (let [memory  (mem/load-binary bin-path)
        input   (if input-path (slurp input-path) "")
        sources (load-sources (debug-path bin-path))]
    (run-with-journal memory input sources)))

(defn -main
  "Usage: lein run -m itmo-ak-lab4.machine.simulator <program.bin> [input.txt] [journal.txt]"
  [& args]
  (if (<= 1 (count args) 3)
    (let [[bin-path input-path journal-path] args
          state (run-file bin-path input-path)]
      (if journal-path
        (do (spit journal-path (str (journal-text state) "\n"))
            (println (format-summary state)))
        (println (journal-text state))))
    (println "Usage: lein run -m itmo-ak-lab4.machine.simulator <program.bin> [input.txt] [journal.txt]")))

(comment
  (let [bin "examples/hi.bin"]
    (println (journal-text (run-with-journal (mem/load-binary bin) "" (load-sources (debug-path bin))))))
  (let [bin "examples/count.bin"]
    (println (journal-text (run-with-journal (mem/load-binary bin) "" (load-sources (debug-path bin))))))
  (let [bin "examples/cat.bin"]
    (println (journal-text (run-with-journal (mem/load-binary bin) "ab" (load-sources (debug-path bin)))))))
