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
   'mod :mod})

(def push-t0
  "Save t0 on the stack."
  [{:op :addi :a :sp :b :sp :imm -4}
   {:op :sw :a :t0 :b :sp :imm 0}])

(def pop-t1
  "Take the top of the stack into t1."
  [{:op :lw :a :t1 :b :sp :imm 0}
   {:op :addi :a :sp :b :sp :imm 4}])

(defn translate
  "Expression -> vector of instructions. The result is left in t0."
  [expr]
  (cond
    (number? expr)
    [{:op :addi :a :t0 :b :zero :imm expr}]

    (seq? expr)
    (let [[operator x y] expr]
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
  (run! prn (translate-program "(print-char 72) (print-char 105)")))
