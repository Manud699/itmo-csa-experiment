(ns itmo-ak-lab4.translator-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.translator :as t]))

(deftest translate-number-test
  (is (= [{:op :addi :a :t0 :b :zero :imm 5}] (t/translate {} 5))))

(deftest translate-arithmetic-test
  (let [code (t/translate {} '(+ 1 2))]
    (is (= 7 (count code)))
    (is (= {:op :add :a :t0 :b :t1 :c :t0} (last code))))
  (testing "nested expressions"
    (is (= 13 (count (t/translate {} '(- (* 2 3) 1)))))))

(deftest translate-io-test
  (is (= [{:op :lb :a :t0 :b :zero :imm isa/input-port}]
         (t/translate {} '(read-char))))
  (is (= {:op :sb :a :t0 :b :zero :imm isa/output-port}
         (last (t/translate {} '(print-char 65))))))

(deftest translate-errors-test
  (is (thrown? clojure.lang.ExceptionInfo (t/translate {} '(foo 1 2))))
  (is (thrown? clojure.lang.ExceptionInfo (t/translate {} "text"))))

(deftest translate-program-test
  (let [code (t/translate-program "(print-char 72) (print-char 105)")]
    (is (= 5 (count code)))
    (is (= {:op :halt} (last code)))))

(deftest format-instruction-test
  (is (= "add t0, t1, t2" (isa/format-instruction {:op :add :a :t0 :b :t1 :c :t2})))
  (is (= "addi sp, sp, -4" (isa/format-instruction {:op :addi :a :sp :b :sp :imm -4})))
  (is (= "jr ra" (isa/format-instruction {:op :jr :a :ra})))
  (is (= "halt" (isa/format-instruction {:op :halt}))))

(deftest word->bytes-test
  (testing "little endian: lowest byte first"
    (is (= [0x00 0x30 0x12 0x02] (isa/word->bytes 0x02123000)))))

(deftest debug-lines-test
  (is (= ["0000 - 10100048 - addi t0, zero, 72  ; (print-char 72)"
          "0004 - 1610FF04 - sb t0, zero, -252  ; (print-char 72)"
          "0008 - 00000000 - halt"]
         (t/debug-lines (t/translate-program "(print-char 72)")))))

(deftest translate-file-test
  (let [dir (doto (io/file (System/getProperty "java.io.tmpdir") "translator-test") .mkdirs)
        source (io/file dir "hi.lisp")
        target (io/file dir "hi.bin")]
    (spit source "(print-char 72)")
    (t/translate-file (str source) (str target))
    (is (= 12 (.length target)))
    (is (= [0x48 0x00 0x10 0x10] (take 4 (map #(bit-and % 0xFF) (.readAllBytes (io/input-stream target))))))
    (is (str/includes? (slurp (io/file dir "hi.debug")) "0008 - 00000000 - halt"))))

(deftest translate-comparison-test
  (is (= {:op :slt :a :t0 :b :t1 :c :t0} (last (t/translate {} '(< 1 2)))))
  (is (= {:op :seq :a :t0 :b :t1 :c :t0} (last (t/translate {} '(= 1 2))))))

(deftest translate-progn-test
  (is (= (concat (t/translate {} '(print-char 72)) (t/translate {} '(print-char 105)))
         (t/translate {} '(progn (print-char 72) (print-char 105)))))
  (is (= [{:op :addi :a :t0 :b :zero :imm 0}] (t/translate {} '(progn)))))

(deftest translate-if-test
  (is (= [{:op :addi :a :t0 :b :zero :imm 1}                ; 0  condition
          {:op :beq :a :t0 :b :zero :imm 3}                 ; 1  if 0, go to 2 + 3 = 5
          {:op :addi :a :t0 :b :zero :imm 89}               ; 2  then
          {:op :sb :a :t0 :b :zero :imm isa/output-port}    ; 3
          {:op :jmp :imm 2}                                 ; 4  go to 5 + 2 = 7 (end)
          {:op :addi :a :t0 :b :zero :imm 78}               ; 5  else
          {:op :sb :a :t0 :b :zero :imm isa/output-port}]   ; 6
         (t/translate {} '(if 1 (print-char 89) (print-char 78))))))

(deftest translate-while-test
  (is (= [{:op :addi :a :t0 :b :zero :imm 1}                ; 0  condition
          {:op :beq :a :t0 :b :zero :imm 3}                 ; 1  if 0, go to 2 + 3 = 5 (end)
          {:op :lb :a :t0 :b :zero :imm isa/input-port}     ; 2  body
          {:op :sb :a :t0 :b :zero :imm isa/output-port}    ; 3
          {:op :jmp :imm -5}]                               ; 4  go to 5 - 5 = 0 (condition)
         (t/translate {} '(while 1 (print-char (read-char)))))))

(deftest variable-table-test
  (is (= {'i 0x4000 'n 0x4004}
         (t/variable-table '[(setq i 0) (while 1 (setq n (+ i 1))) (setq i 5)]))))

(deftest translate-variables-test
  (let [env {:vars {'x 0x4000}}]
    (is (= [{:op :lw :a :t0 :b :zero :imm 0x4000}] (t/translate env 'x)))
    (is (= [{:op :addi :a :t0 :b :zero :imm 7}
            {:op :sw :a :t0 :b :zero :imm 0x4000}]
           (t/translate env '(setq x 7))))
    (is (thrown? clojure.lang.ExceptionInfo (t/translate env 'y)))))

(deftest function-table-test
  (is (= {'f '(a b) 'g '()}
         (t/function-table '[(defun f (a b) (+ a b)) (print-char 1) (defun g () 0)]))))

(deftest param-offset-test
  (let [env {:params '(a b)}]
    (is (= 12 (t/param-offset env 'a)))
    (is (= 8 (t/param-offset env 'b)))
    (is (nil? (t/param-offset env 'c)))))

(deftest translate-call-test
  (let [env {:functions {'f '(a b)}}]
    (is (= [{:op :addi :a :t0 :b :zero :imm 1}
            {:op :addi :a :sp :b :sp :imm -4}
            {:op :sw :a :t0 :b :sp :imm 0}
            {:op :addi :a :t0 :b :zero :imm 2}
            {:op :addi :a :sp :b :sp :imm -4}
            {:op :sw :a :t0 :b :sp :imm 0}
            {:op :jal :label 'f}
            {:op :addi :a :sp :b :sp :imm 8}]
           (t/translate env '(f 1 2))))
    (is (thrown? clojure.lang.ExceptionInfo (t/translate env '(f 1))))))

(deftest resolve-labels-test
  (is (= [{:op :jal :imm 1}                                 ; 0  go to 1 + 1 = 2
          {:op :halt}                                       ; 1
          {:op :jr :a :ra}]                                 ; 2  f
         (t/resolve-labels [{:op :jal :label 'f}
                            {:op :halt}
                            {:label 'f}
                            {:op :jr :a :ra}]))))

(deftest translate-defun-program-test
  (let [code (t/translate-program "(defun id (x) x) (print-char (id 65))")]
    (is (= {:op :jal :imm 3} (nth code 3)))                 ; 3  go to 4 + 3 = 7 (id)
    (is (= {:op :halt} (nth code 6)))                       ; 6  end of the main code
    (is (= {:op :lw :a :t0 :b :fp :imm 8} (nth code 11)))   ; 11 x, after the prologue (7-10)
    (is (= {:op :jr :a :ra} (last code)))))

(deftest string-table-test
  (is (= {"Hi" 0x4004 "abc" 0x4007}
         (t/string-table '[(f "Hi") (g "abc" "Hi")] 0x4004))))

(deftest pstr-bytes-test
  (is (= [2 72 105] (t/pstr-bytes "Hi"))))

(deftest data-bytes-test
  (let [env (t/program-env '[(setq x "Hi")])]
    (is (= {'x 0x4000} (:vars env)))
    (is (= {"Hi" 0x4004} (:strings env)))
    (is (= [0 0 0 0 2 72 105] (t/data-bytes env)))))

(deftest translate-strings-test
  (let [env {:strings {"Hi" 0x4004}}]
    (is (= [{:op :addi :a :t0 :b :zero :imm 0x4004}] (t/translate env "Hi")))
    (is (= {:op :lb :a :t0 :b :t0 :imm 0} (last (t/translate env '(byte "Hi" 1)))))))

(deftest memory-image-test
  (let [image (t/memory-image [{:op :halt}] [2 72 105])]
    (is (= (+ isa/data-start 3) (count image)))
    (is (= [2 72 105] (drop isa/data-start image)))))
