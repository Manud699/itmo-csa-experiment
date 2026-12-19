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
   '< :slt
   '<u :sltu})

(def push-t0
  "Save t0 on the stack."
  [{:op :addi :a :sp :b :sp :imm -4}
   {:op :sw :a :t0 :b :sp :imm 0}])

(def pop-t1
  "Take the top of the stack into t1."
  [{:op :lw :a :t1 :b :sp :imm 0}
   {:op :addi :a :sp :b :sp :imm 4}])

(declare translate)

(defn tag-source
  "Attach a :source metadata note to each instruction (does not affect =)."
  [src instrs]
  (mapv (fn [instr] (vary-meta instr assoc :source src)) instrs))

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

(defn string-literals
  "Every string that appears inside expr."
  [expr]
  (cond
    (string? expr) [expr]
    (seq? expr) (mapcat string-literals expr)
    :else []))

(defn string-table
  "String -> its address in the data section, starting at start.
  Each string takes 1 byte for the length plus 1 byte per character."
  [forms start]
  (loop [texts (distinct (mapcat string-literals forms))
         address start
         table {}]
    (if (empty? texts)
      table
      (let [text (first texts)]
        (when (> (count text) 255)
          (throw (ex-info "String longer than 255 characters" {:text text})))
        (recur (rest texts)
               (+ address 1 (count text))
               (assoc table text address))))))

(defn pstr-bytes
  "\"Hi\" -> [2 72 105]: the length, then the character codes."
  [text]
  (vec (cons (count text) (map int text))))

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

(defn translate-binary
  "(op x y): x waits on the stack while y is computed, the result goes to t0."
  [env op x y]
  (vec (concat (translate env x)
               push-t0
               (translate env y)
               pop-t1
               [{:op op :a :t0 :b :t1 :c :t0}])))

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
               (tag-source (str "(defun " name " " (pr-str params) ")") prologue)
               (translate (assoc env :params params) body)
               (tag-source (str "(return " name ")") epilogue))))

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
        else-code (translate env b)
        tag       (str "(if " (pr-str c) " ...)")]
    (vec (concat cond-code
                 (tag-source tag [{:op :beq :a :t0 :b :zero :imm (inc (count then-code))}])
                 then-code
                 (tag-source tag [{:op :jmp :imm (count else-code)}])
                 else-code))))

(defn translate-while
  "(while c body): repeat body while c is not 0. Always returns 0."
  [env c body]
  (let [cond-code (translate env c)
        body-code (translate env body)
        tag       (str "(while " (pr-str c) " ...)")]
    (vec (concat cond-code
                 (tag-source tag [{:op :beq :a :t0 :b :zero :imm (inc (count body-code))}])
                 body-code
                 (tag-source tag [{:op :jmp :imm (- (+ (count cond-code) (count body-code) 2))}])))))

(defn translate
  "Expression -> vector of instructions. The result is left in t0.
  env holds the tables of the program: :vars, :functions and the
  :params of the function being translated."
  [env expr]
  (let [src (pr-str expr)]
    (cond
      (number? expr)
      (tag-source src [{:op :addi :a :t0 :b :zero :imm expr}])

      (symbol? expr)
      (tag-source src (translate-symbol env expr))

      (string? expr)
      (if (contains? (:strings env) expr)
        (tag-source src [{:op :addi :a :t0 :b :zero :imm (get (:strings env) expr)}])
        (throw (ex-info (str "Unknown string: " expr) {:expr expr})))

      (seq? expr)
      (let [[operator x y z] expr]
        (cond
          (contains? binary-ops operator)
          (tag-source src (translate-binary env (get binary-ops operator) x y))

          (= operator 'byte)
          (tag-source src (conj (translate-binary env :add x y)
                                {:op :lb :a :t0 :b :t0 :imm 0}))

          (= operator 'set-byte)
          (tag-source src (vec (concat (translate-binary env :add x y)
                                       push-t0
                                       (translate env z)
                                       pop-t1
                                       [{:op :sb :a :t0 :b :t1 :imm 0}])))

          (= operator 'print-char)
          (tag-source src (conj (translate env x)
                                {:op :sb :a :t0 :b :zero :imm isa/output-port}))

          (= operator 'read-char)
          (tag-source src [{:op :lb :a :t0 :b :zero :imm isa/input-port}])

          (= operator 'progn)
          (translate-progn env (rest expr))

          (= operator 'if)
          (translate-if env x y z)

          (= operator 'while)
          (translate-while env x y)

          (= operator 'setq)
          (tag-source src (translate-setq env x y))

          (contains? (:functions env) operator)
          (tag-source src (translate-call env operator (rest expr)))

          :else
          (throw (ex-info (str "Unknown form: " operator) {:expr expr}))))

      :else
      (throw (ex-info (str "Cannot translate: " expr) {:expr expr})))))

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
                          (with-meta {:op :jal :imm (- (get labels (:label instr)) (inc index))}
                            (meta instr))
                          instr))
                      instructions))))

(defn program-env
  "All the tables of a program: variables, functions and strings.
  The data section holds the variables first, then the strings."
  [forms]
  (let [vars (variable-table forms)]
    {:vars vars
     :functions (function-table forms)
     :strings (string-table forms (+ isa/data-start (* 4 (count vars))))}))

(defn data-bytes
  "The data section: one zero word per variable, then every string as a pstr."
  [env]
  (vec (concat (repeat (* 4 (count (:vars env))) 0)
               (mapcat pstr-bytes (keys (sort-by val (:strings env)))))))

(defn translate-program
  "Program text -> vector of instructions.
  Layout: the main code, halt, then the functions."
  [text]
  (let [forms (parser/parse text)
        env (program-env forms)
        main-code (mapcat #(translate env %) (remove defun? forms))
        functions-code (mapcat #(translate-defun env %) (filter defun? forms))]
    (resolve-labels (concat main-code [{:op :halt}] functions-code))))

(defn debug-lines
  "Instructions -> lines \"address - HEX - mnemonic  ; source\"."
  [instructions]
  (map-indexed (fn [index instr]
                 (let [base   (format "%04X - %08X - %s"
                                      (+ isa/code-start (* 4 index))
                                      (isa/encode instr)
                                      (isa/format-instruction instr))
                       source (:source (meta instr))]
                   (if source
                     (str base "  ; " source)
                     base)))
               instructions))

(defn data-debug-lines
  "Data section -> lines \"address - var name\" and \"address - pstr text\"."
  [env]
  (concat (for [[name address] (sort-by val (:vars env))]
            (format "%04X - var %s" address name))
          (for [[text address] (sort-by val (:strings env))]
            (format "%04X - pstr \"%s\" (%d bytes)" address text (inc (count text))))))

(defn memory-image
  "Bytes of the .bin file: the code from 0x0000 and, if there is data,
  zeros up to data-start and then the data section."
  [instructions data]
  (let [code (mapcat (comp isa/word->bytes isa/encode) instructions)]
    (when (> (count code) isa/data-start)
      (throw (ex-info "Code does not fit before the data section" {:bytes (count code)})))
    (if (empty? data)
      code
      (concat code (repeat (- isa/data-start (count code)) 0) data))))

(defn write-binary
  "Write the memory image to a file (32-bit words are little endian)."
  [path instructions data]
  (with-open [out (io/output-stream path)]
    (.write out (byte-array (map unchecked-byte (memory-image instructions data))))))

(defn debug-path
  "programa.bin -> programa.debug"
  [target-path]
  (str (str/replace target-path #"\.bin$" "") ".debug"))

(defn translate-file
  "Translate a source file into a binary file and a debug file."
  [source-path target-path]
  (let [text (slurp source-path)
        env (program-env (parser/parse text))
        instructions (translate-program text)]
    (write-binary target-path instructions (data-bytes env))
    (spit (debug-path target-path)
          (str (str/join "\n" (concat (debug-lines instructions) (data-debug-lines env))) "\n"))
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
  (program-env (parser/parse (slurp "examples/hello.lisp")))
  (data-bytes (program-env (parser/parse "(setq x \"Hi\")")))
  (run! prn (translate-program "(print-char 72) (print-char 105)"))
  (run! println (debug-lines (translate-program "(if (< 1 2) (print-char 89) (print-char 78))")))
  (run! println (debug-lines (translate-program "(while 1 (print-char (read-char)))"))))
