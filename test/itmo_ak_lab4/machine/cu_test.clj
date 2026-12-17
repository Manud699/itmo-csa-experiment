(ns itmo-ak-lab4.machine.cu-test
  (:require [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.machine.cu :as cu]
            [itmo-ak-lab4.machine.memory :as mem]
            [itmo-ak-lab4.parser :as parser]
            [itmo-ak-lab4.translator :as translator]))

(defn compile-example
  "examples/<name>.lisp -> memory with the program loaded.
  Compiling here (not reading .bin) keeps the test in sync with the translator."
  [name]
  (let [text (slurp (str "examples/" name ".lisp"))
        env (translator/program-env (parser/parse text))
        image (translator/memory-image (translator/translate-program text)
                                       (translator/data-bytes env))]
    (mem/write-bytes (mem/init-memory) 0 image)))

(defn run-example [name input]
  (cu/run (compile-example name) input))

(defn output [state]
  (apply str (map char (:out (:dp state)))))

(deftest programs-test
  (testing "hi"
    (let [state (run-example "hi" "")]
      (is (= "Hi" (output state)))
      (is (= :halt (:stop-reason state)))))
  (testing "if: every form is an expression"
    (is (= "Y" (output (run-example "if" "")))))
  (testing "count: while and setq"
    (is (= "0123456789" (output (run-example "count" "")))))
  (testing "hello: pstr in the data section"
    (is (= "Hello, world!" (output (run-example "hello" "")))))
  (testing "collatz: recursion"
    (is (= "111" (output (run-example "collatz" "27\n")))))
  (testing "cat stops when the input is empty"
    (let [state (run-example "cat" "abc")]
      (is (= "abc" (output state)))
      (is (= :input-empty (:stop-reason state))))))
