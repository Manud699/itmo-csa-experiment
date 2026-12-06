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

(defn setq-names
  "Every name that appears as (setq name ...) inside expr."
  [expr]
  (if (seq? expr)
    (let [own (if (= 'setq (first expr)) [(second expr)] [])]
      (concat own (mapcat setq-names (rest expr))))
    []))

(defn variable-table
  "Variable name -> address in the data section (one word each)."
  [forms]
  (let [names (distinct (mapcat setq-names forms))]
    (zipmap names (range isa/data-start 0x10000 4))))

(defn defun?
  "Is this form a function definition (defun ...)?"
  [form]
  (and (seq? form) (= 'defun (first form))))

(defn function-table
  "Function name -> list of its parameter names."
  [forms]
  (into {} (for [form forms :when (defun? form)]
             [(second form) (nth form 2)])))

(defn param-offset
  "Where a parameter lives, counted from fp. nil if name is not a parameter.
  The caller pushes the arguments in order, so the last one is closest to fp."
  [env name]
  (let [params (vec (:params env))
        index (.indexOf params name)]
    (when (>= index 0)
      (+ 8 (* 4 (- (count params) 1 index))))))

(defn translate-symbol
  "A name: a parameter of the current function, or a global variable."
  [env name]
  (let [offset (param-offset env name)]
    (cond
      offset
      [{:op :lw :a :t0 :b :fp :imm offset}]

      (contains? (:vars env) name)
      [{:op :lw :a :t0 :b :zero :imm (get (:vars env) name)}]

      :else
      (throw (ex-info (str "Unknown variable: " name) {:name name})))))

(defn translate-setq
  "(setq x v): store v in x (a parameter or a global). Returns v (it stays in t0)."
  [env name value]
  (let [offset (param-offset env name)]
    (conj (translate env value)
          (if offset
            {:op :sw :a :t0 :b :fp :imm offset}
            {:op :sw :a :t0 :b :zero :imm (get (:vars env) name)}))))

(defn translate-call
  "(f a b): push the arguments, jump to f with jal, then drop the arguments.
  The jump target is still a label: resolve-labels turns it into a number."
  [env name args]
  (when (not= (count args) (count (get (:functions env) name)))
    (throw (ex-info (str "Wrong number of arguments for " name) {:name name})))
  (vec (concat (mapcat #(concat (translate env %) push-t0) args)
               [{:op :jal :label name}]
               (if (empty? args)
                 []
                 [{:op :addi :a :sp :b :sp :imm (* 4 (count args))}]))))

(def prologue
  "Start of every function: save ra and the old fp, then fp = sp."
  [{:op :addi :a :sp :b :sp :imm -8}
   {:op :sw :a :ra :b :sp :imm 4}
   {:op :sw :a :fp :b :sp :imm 0}
   {:op :addi :a :fp :b :sp :imm 0}])

(def epilogue
  "End of every function: restore fp and ra, free the frame, return."
  [{:op :lw :a :fp :b :sp :imm 0}
   {:op :lw :a :ra :b :sp :imm 4}
   {:op :addi :a :sp :b :sp :imm 8}
   {:op :jr :a :ra}])

(defn translate-defun
  "(defun f (a b) body): a label, the prologue, the body and the epilogue."
  [env [_ name params body]]
  (vec (concat [{:label name}]
               prologue
               (translate (assoc env :params params) body)
               epilogue)))

(defn translate-progn
  "(progn e1 e2 ...): run each expression in order. The last value stays in t0."
  [env exprs]
  (if (empty? exprs)
    [{:op :addi :a :t0 :b :zero :imm 0}]
    (vec (mapcat #(translate env %) exprs))))

(defn translate-if
  "(if c a b): the value of a when c is not 0, otherwise the value of b.
  A jump of n skips the next n instructions (it counts from PC+4)."
  [env c a b]
  (let [cond-code (translate env c)
        then-code (translate env a)
        else-code (translate env b)]
    (vec (concat cond-code
                 [{:op :beq :a :t0 :b :zero :imm (inc (count then-code))}]
                 then-code
                 [{:op :jmp :imm (count else-code)}]
                 else-code))))

(defn translate-while
  "(while c body): repeat body while c is not 0. Always returns 0."
  [env c body]
  (let [cond-code (translate env c)
        body-code (translate env body)]
    (vec (concat cond-code
                 [{:op :beq :a :t0 :b :zero :imm (inc (count body-code))}]
                 body-code
                 [{:op :jmp :imm (- (+ (count cond-code) (count body-code) 2))}]))))

(defn translate
  "Expression -> vector of instructions. The result is left in t0.
  env holds the tables of the program: :vars, :functions and the
  :params of the function being translated."
  [env expr]
  (cond
    (number? expr)
    [{:op :addi :a :t0 :b :zero :imm expr}]

    (symbol? expr)
    (translate-symbol env expr)

    (seq? expr)
    (let [[operator x y z] expr]
      (cond
        (contains? binary-ops operator)
        (vec (concat (translate env x)
                     push-t0
                     (translate env y)
                     pop-t1
                     [{:op (get binary-ops operator) :a :t0 :b :t1 :c :t0}]))

        (= operator 'print-char)
        (conj (translate env x)
              {:op :sb :a :t0 :b :zero :imm isa/output-port})

        (= operator 'read-char)
        [{:op :lb :a :t0 :b :zero :imm isa/input-port}]

        (= operator 'progn)
        (translate-progn env (rest expr))

        (= operator 'if)
        (translate-if env x y z)

        (= operator 'while)
        (translate-while env x y)

        (= operator 'setq)
        (translate-setq env x y)

        (contains? (:functions env) operator)
        (translate-call env operator (rest expr))

        :else
        (throw (ex-info (str "Unknown form: " operator) {:expr expr}))))

    :else
    (throw (ex-info (str "Cannot translate: " expr) {:expr expr}))))

(defn label-positions
  "First pass: label -> index of the instruction that follows it."
  [code]
  (loop [items code
         index 0
         labels {}]
    (cond
      (empty? items) labels
      (nil? (:op (first items))) (recur (rest items) index (assoc labels (:label (first items)) index))
      :else (recur (rest items) (inc index) labels))))

(defn resolve-labels
  "Second pass: drop the label markers and give each jal its relative jump."
  [code]
  (let [labels (label-positions code)
        instructions (filter :op code)]
    (vec (map-indexed (fn [index instr]
                        (if (:label instr)
                          {:op :jal :imm (- (get labels (:label instr)) (inc index))}
                          instr))
                      instructions))))

(defn translate-program
  "Program text -> vector of instructions.
  Layout: the main code, halt, then the functions."
  [text]
  (let [forms (parser/parse text)
        env {:vars (variable-table forms)
             :functions (function-table forms)}
        main-code (mapcat #(translate env %) (remove defun? forms))
        functions-code (mapcat #(translate-defun env %) (filter defun? forms))]
    (resolve-labels (concat main-code [{:op :halt}] functions-code))))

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
  (translate {} 5)
  (run! prn (translate {} '(+ 1 2)))
  (map #(format "0x%08X" (isa/encode %)) (translate {} '(print-char (read-char))))
  (variable-table (parser/parse "(setq i 0) (setq n (+ i 1)) (setq i 5)"))
  (run! println (debug-lines (translate-program (slurp "examples/count.lisp"))))
  (run! prn (translate-program "(print-char 72) (print-char 105)"))
  (run! println (debug-lines (translate-program "(if (< 1 2) (print-char 89) (print-char 78))")))
  (run! println (debug-lines (translate-program "(while 1 (print-char (read-char)))"))))
