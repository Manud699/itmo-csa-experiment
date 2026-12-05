(ns itmo-ak-lab4.translator
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.parser :as parser]))
(def binary-ops
  "Lisp operator -> ISA instruction."
  {'+ :add
   '- :sub
   '* :mul
   '/ :div
   'mod :mod
   '= :seq
   '< :slt})

(def push-t0
  "Save t0 on the stack."
  [{:op :addi :a :sp :b :sp :imm -4}
   {:op :sw :a :t0 :b :sp :imm 0}])

(def pop-t1
  "Take the top of the stack into t1."
  [{:op :lw :a :t1 :b :sp :imm 0}
   {:op :addi :a :sp :b :sp :imm 4}])

(declare translate)

(defn translate-progn
  "(progn e1 e2 ...): run each expression in order. The last value stays in t0."
  [exprs]
  (if (empty? exprs)
    [{:op :addi :a :t0 :b :zero :imm 0}]
    (vec (mapcat translate exprs))))

(defn translate-if
  "(if c a b): the value of a when c is not 0, otherwise the value of b.
  A jump of n skips the next n instructions (it counts from PC+4)."
  [c a b]
  (let [cond-code (translate c)
        then-code (translate a)
        else-code (translate b)]
    (vec (concat cond-code
                 [{:op :beq :a :t0 :b :zero :imm (inc (count then-code))}]
                 then-code
                 [{:op :jmp :imm (count else-code)}]
                 else-code))))

(defn translate-while
  "(while c body): repeat body while c is not 0. Always returns 0."
  [c body]
  (let [cond-code (translate c)
        body-code (translate body)]
    (vec (concat cond-code
                 [{:op :beq :a :t0 :b :zero :imm (inc (count body-code))}]
                 body-code
                 [{:op :jmp :imm (- (+ (count cond-code) (count body-code) 2))}]))))

(defn translate
  "Expression -> vector of instructions. The result is left in t0."
  [expr]
  (cond
    (number? expr)
    [{:op :addi :a :t0 :b :zero :imm expr}]

    (seq? expr)
    (let [[operator x y z] expr]
      (cond
        (contains? binary-ops operator)
        (vec (concat (translate x)
                     push-t0
                     (translate y)
                     pop-t1
                     [{:op (get binary-ops operator) :a :t0 :b :t1 :c :t0}]))

        (= operator 'print-char)
        (conj (translate x)
              {:op :sb :a :t0 :b :zero :imm isa/output-port})

        (= operator 'read-char)
        [{:op :lb :a :t0 :b :zero :imm isa/input-port}]

        (= operator 'progn)
        (translate-progn (rest expr))

        (= operator 'if)
        (translate-if x y z)

        (= operator 'while)
        (translate-while x y)

        :else
        (throw (ex-info (str "Unknown form: " operator) {:expr expr}))))

    :else
    (throw (ex-info (str "Cannot translate: " expr) {:expr expr}))))

(defn translate-program
  "Program text -> vector of instructions, ending with halt."
  [text]
  (conj (vec (mapcat translate (parser/parse text)))
        {:op :halt}))

(defn debug-lines
  "Instructions -> lines \"address - HEX - mnemonic\"."
  [instructions]
  (map-indexed (fn [index instr]
                 (format "%04X - %08X - %s"
                         (+ isa/code-start (* 4 index))
                         (isa/encode instr)
                         (isa/format-instruction instr)))
               instructions))

(defn write-binary
  "Write the instructions as 32-bit little endian words."
  [path instructions]
  (let [bytes (mapcat (comp isa/word->bytes isa/encode) instructions)]
    (with-open [out (io/output-stream path)]
      (.write out (byte-array (map unchecked-byte bytes))))))

(defn debug-path
  "programa.bin -> programa.debug"
  [target-path]
  (str (str/replace target-path #"\.bin$" "") ".debug"))

(defn translate-file
  "Translate a source file into a binary file and a debug file."
  [source-path target-path]
  (let [instructions (translate-program (slurp source-path))]
    (write-binary target-path instructions)
    (spit (debug-path target-path) (str (str/join "\n" (debug-lines instructions)) "\n"))
    instructions))

(defn -main
  "Usage: lein run -m itmo-ak-lab4.translator <source.lisp> <target.bin>"
  [& args]
  (if (= 2 (count args))
    (let [[source target] args
          instructions (translate-file source target)]
      (println "source LoC:" (count (str/split-lines (slurp source)))
               "code instr:" (count instructions)))
    (println "Usage: lein run -m itmo-ak-lab4.translator <source.lisp> <target.bin>")))

(comment
  (translate 5)
  (run! prn (translate '(+ 1 2)))
  (map #(format "0x%08X" (isa/encode %)) (translate '(print-char (read-char))))
  (run! prn (translate-program "(print-char 72) (print-char 105)"))
  (run! println (debug-lines (translate-program "(if (< 1 2) (print-char 89) (print-char 78))")))
  (run! println (debug-lines (translate-program "(while 1 (print-char (read-char)))"))))
