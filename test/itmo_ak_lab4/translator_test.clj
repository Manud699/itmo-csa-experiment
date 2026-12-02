(ns itmo-ak-lab4.translator-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.translator :as t]))

(deftest translate-number-test
  (is (= [{:op :addi :a :t0 :b :zero :imm 5}] (t/translate 5))))

(deftest translate-arithmetic-test
  (let [code (t/translate '(+ 1 2))]
    (is (= 7 (count code)))
    (is (= {:op :add :a :t0 :b :t1 :c :t0} (last code))))
  (testing "nested expressions"
    (is (= 13 (count (t/translate '(- (* 2 3) 1)))))))

(deftest translate-io-test
  (is (= [{:op :lb :a :t0 :b :zero :imm isa/input-port}]
         (t/translate '(read-char))))
  (is (= {:op :sb :a :t0 :b :zero :imm isa/output-port}
         (last (t/translate '(print-char 65))))))

(deftest translate-errors-test
  (is (thrown? clojure.lang.ExceptionInfo (t/translate '(foo 1 2))))
  (is (thrown? clojure.lang.ExceptionInfo (t/translate "text"))))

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
  (is (= ["0000 - 10100048 - addi t0, zero, 72"
          "0004 - 1610FF04 - sb t0, zero, 65284"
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
