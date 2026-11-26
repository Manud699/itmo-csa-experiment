(ns itmo-ak-lab4.translator)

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
      (if (contains? binary-ops operator)
        (vec (concat (translate x)
                     push-t0
                     (translate y)
                     pop-t1
                     [{:op (get binary-ops operator) :a :t0 :b :t1 :c :t0}]))
        (throw (ex-info (str "Unknown form: " operator) {:expr expr}))))

    :else
    (throw (ex-info (str "Cannot translate: " expr) {:expr expr}))))
